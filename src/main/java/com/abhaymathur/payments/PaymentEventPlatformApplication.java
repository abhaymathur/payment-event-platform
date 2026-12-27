package com.abhaymathur.payments;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PaymentEventPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentEventPlatformApplication.class, args);
    }
}
