package com.abhaymathur.payments;

import com.abhaymathur.payments.infra.OutboxEventRepository;
import com.abhaymathur.payments.infra.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private OutboxEventRepository outbox;

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        payments.deleteAll();
    }

    private String createPayment(String key, long amountMinor) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"merchantId":"merchant-1","amountMinor":%d,"currency":"EUR"}
                                """.formatted(amountMinor)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("id").asText();
    }

    @Test
    void fullLifecycleWritesOneOutboxEventPerTransition() throws Exception {
        String id = createPayment("key-lifecycle", 10_000);

        mvc.perform(post("/api/v1/payments/{id}/authorize", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.authorizedMinor").value(10_000));

        mvc.perform(post("/api/v1/payments/{id}/capture", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":8000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.capturedMinor").value(8_000));

        mvc.perform(post("/api/v1/payments/{id}/refund", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":3000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIALLY_REFUNDED"))
                .andExpect(jsonPath("$.refundedMinor").value(3_000));

        mvc.perform(post("/api/v1/payments/{id}/refund", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundedMinor").value(8_000));

        assertThat(outbox.findAll())
                .extracting("eventType")
                .containsExactly("payment.created", "payment.authorized", "payment.captured",
                        "payment.partially_refunded", "payment.refunded");
    }

    @Test
    void replayingSameKeyAndPayloadReturnsOriginalPayment() throws Exception {
        String id = createPayment("key-replay", 5_000);

        mvc.perform(post("/api/v1/payments")
                        .header("Idempotency-Key", "key-replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"merchantId":"merchant-1","amountMinor":5000,"currency":"EUR"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(id));

        assertThat(payments.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void reusingKeyWithDifferentPayloadIsAConflict() throws Exception {
        createPayment("key-conflict", 5_000);

        mvc.perform(post("/api/v1/payments")
                        .header("Idempotency-Key", "key-conflict")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"merchantId":"merchant-1","amountMinor":6000,"currency":"EUR"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Conflict"));
    }

    @Test
    void illegalTransitionsAreRejected() throws Exception {
        String id = createPayment("key-illegal", 5_000);

        // Cannot capture before authorize, cannot refund before capture.
        mvc.perform(post("/api/v1/payments/{id}/capture", id))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/payments/{id}/refund", id))
                .andExpect(status().isUnprocessableEntity());

        mvc.perform(post("/api/v1/payments/{id}/authorize", id))
                .andExpect(status().isOk());
        // Cannot authorize twice, cannot capture more than authorized.
        mvc.perform(post("/api/v1/payments/{id}/authorize", id))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/payments/{id}/capture", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":5001}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void failIsTerminal() throws Exception {
        String id = createPayment("key-fail", 5_000);

        mvc.perform(post("/api/v1/payments/{id}/fail", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"insufficient_funds\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("insufficient_funds"));

        mvc.perform(post("/api/v1/payments/{id}/authorize", id))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void validationAndNotFoundUseProblemJson() throws Exception {
        mvc.perform(post("/api/v1/payments")
                        .header("Idempotency-Key", "key-invalid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"merchantId":"","amountMinor":-1,"currency":"euro"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());

        mvc.perform(get("/api/v1/payments/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"));
    }

    @Test
    void missingIdempotencyKeyIsRejected() throws Exception {
        mvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"merchantId":"merchant-1","amountMinor":5000,"currency":"EUR"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listFiltersByMerchantAndStatus() throws Exception {
        createPayment("key-list-1", 1_000);
        String second = createPayment("key-list-2", 2_000);
        mvc.perform(post("/api/v1/payments/{id}/authorize", second))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/payments")
                        .param("merchantId", "merchant-1")
                        .param("status", "AUTHORIZED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(second));
    }
}
