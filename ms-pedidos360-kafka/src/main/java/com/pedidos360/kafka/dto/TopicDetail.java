package com.pedidos360.kafka.dto;

import java.util.List;
import java.util.Map;

/**
 * Detalle de un topic.
 *
 * @param configs solo las configuraciones que no usan el valor por defecto del broker
 */
public record TopicDetail(
        String name,
        boolean internal,
        List<TopicPartitionView> partitions,
        Map<String, String> configs) {
}
