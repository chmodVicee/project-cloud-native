package com.pedidos360.kafka.dto;

/**
 * Avance del grupo en una partición.
 *
 * @param committedOffset último offset confirmado por el grupo
 * @param endOffset       siguiente offset que se escribirá en la partición
 * @param lag             mensajes pendientes de procesar ({@code endOffset - committedOffset})
 * @param clientId        consumidor que tiene asignada la partición, o {@code null} si nadie
 */
public record ConsumerGroupOffsetView(
        String topic,
        int partition,
        long committedOffset,
        long endOffset,
        long lag,
        String clientId) {
}
