package com.pedidos360.kafka.dto;

/** Resumen de un topic para el listado. */
public record TopicSummary(
        String name,
        int partitions,
        int replicationFactor,
        boolean internal) {
}
