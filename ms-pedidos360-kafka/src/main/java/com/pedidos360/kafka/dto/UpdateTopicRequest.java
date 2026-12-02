package com.pedidos360.kafka.dto;

import jakarta.validation.constraints.Min;

import java.util.Map;

/**
 * Cambios sobre un topic existente. Ambos campos son opcionales: se puede aumentar
 * el número de particiones, modificar configuraciones o hacer las dos cosas.
 *
 * <p>En {@code configs}, un valor {@code null} o en blanco restablece esa
 * configuración al valor por defecto del broker.
 *
 * @param partitions nuevo total de particiones (solo se permite aumentar)
 * @param configs    configuraciones a crear o modificar
 */
public record UpdateTopicRequest(
        @Min(value = 1, message = "debe ser al menos 1")
        Integer partitions,
        Map<String, String> configs) {
}
