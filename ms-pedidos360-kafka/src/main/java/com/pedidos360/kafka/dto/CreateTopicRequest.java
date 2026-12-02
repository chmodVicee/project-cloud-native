package com.pedidos360.kafka.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.Map;

/**
 * Datos para crear un topic.
 *
 * @param name              nombre del topic (letras, números, punto, guion y guion bajo)
 * @param partitions        cantidad inicial de particiones
 * @param replicationFactor réplicas por partición (no puede superar los brokers disponibles)
 * @param configs           configuración inicial del topic; {@code null} o vacío usa los
 *                          valores por defecto del broker
 */
public record CreateTopicRequest(
        @NotBlank(message = "es obligatorio")
        @Pattern(regexp = TopicNames.PATTERN, message = TopicNames.MESSAGE)
        String name,
        @NotNull(message = "es obligatorio")
        @Min(value = 1, message = "debe ser al menos 1")
        Integer partitions,
        @NotNull(message = "es obligatorio")
        @Min(value = 1, message = "debe ser al menos 1")
        Integer replicationFactor,
        Map<String, String> configs) {
}
