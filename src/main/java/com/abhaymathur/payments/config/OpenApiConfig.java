package com.abhaymathur.payments.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI paymentOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Payment Event Platform API")
                .version("1.0.0")
                .description("Idempotent payment lifecycle API. Every state change is "
                        + "published to Kafka through a transactional outbox."));
    }
}
