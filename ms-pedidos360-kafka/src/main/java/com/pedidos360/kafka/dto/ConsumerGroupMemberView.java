package com.pedidos360.kafka.dto;

import java.util.List;

/**
 * Consumidor conectado a un grupo.
 *
 * @param partitions particiones asignadas, en formato {@code topic-particion}
 */
public record ConsumerGroupMemberView(
        String memberId,
        String clientId,
        String host,
        List<String> partitions) {
}
