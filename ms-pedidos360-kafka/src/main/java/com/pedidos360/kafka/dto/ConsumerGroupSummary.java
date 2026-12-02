package com.pedidos360.kafka.dto;

/**
 * Resumen de un consumer group para el listado.
 *
 * @param state   estado del grupo según el coordinador (STABLE, EMPTY, PREPARING_REBALANCE...)
 * @param members consumidores conectados en este momento
 */
public record ConsumerGroupSummary(
        String groupId,
        String state,
        int members) {
}
