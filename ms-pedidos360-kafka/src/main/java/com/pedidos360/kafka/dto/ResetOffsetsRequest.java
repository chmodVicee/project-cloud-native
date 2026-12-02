package com.pedidos360.kafka.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Reposiciona los offsets de un consumer group en todas las particiones de un topic.
 * Kafka solo lo permite con el grupo sin consumidores conectados.
 *
 * @param topic topic cuyos offsets se mueven
 * @param to    {@code EARLIEST} para reprocesar o {@code LATEST} para saltar lo pendiente
 */
public record ResetOffsetsRequest(
        @NotBlank(message = "es obligatorio")
        @Pattern(regexp = TopicNames.PATTERN, message = TopicNames.MESSAGE)
        String topic,
        @NotNull(message = "es obligatorio (EARLIEST o LATEST)")
        OffsetResetTarget to) {
}
