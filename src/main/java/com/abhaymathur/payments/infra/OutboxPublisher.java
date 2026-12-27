package com.abhaymathur.payments.infra;

import com.abhaymathur.payments.domain.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Polls the outbox table and publishes events to Kafka.
 *
 * <p>Delivery is at-least-once: if the process dies after Kafka acknowledges
 * but before the row is marked published, the event is sent again on restart.
 * Consumers must therefore deduplicate on the event id, which is sent as a
 * Kafka header and is also the outbox row id. The payment id is the message
 * key, so all events for one payment land on one partition in order.
 */
@Component
@ConditionalOnProperty(name = "app.outbox.publisher-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;
    private final int batchSize;

    public OutboxPublisher(OutboxEventRepository outbox,
                           KafkaTemplate<String, String> kafka,
                           @Value("${app.outbox.topic:payment.events}") String topic,
                           @Value("${app.outbox.batch-size:50}") int batchSize) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.topic = topic;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> pending = outbox.findUnpublished(PageRequest.of(0, batchSize));
        for (OutboxEvent event : pending) {
            try {
                kafka.send(topic, event.getAggregateId().toString(), event.getPayload())
                        .get(10, TimeUnit.SECONDS);
                event.markPublished();
                log.debug("Published {} for payment {}", event.getEventType(), event.getAggregateId());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                event.recordFailedAttempt();
                return;
            } catch (Exception e) {
                // Leave the row unpublished; the next poll retries it.
                // Stop the batch here to preserve per-payment ordering.
                event.recordFailedAttempt();
                log.warn("Failed to publish outbox event {} (attempt {}): {}",
                        event.getId(), event.getAttempts(), e.getMessage());
                return;
            }
        }
    }
}
