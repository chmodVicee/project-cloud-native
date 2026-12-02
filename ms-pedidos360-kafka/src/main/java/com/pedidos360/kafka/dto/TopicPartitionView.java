package com.pedidos360.kafka.dto;

import java.util.List;

/** Estado de una partición: líder, réplicas e ISR. */
public record TopicPartitionView(
        int partition,
        Integer leader,
        List<Integer> replicas,
        List<Integer> isr) {
}
