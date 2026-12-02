package com.pedidos360.kafka.dto;

import java.util.List;

/**
 * Detalle de un consumer group: sus consumidores, cómo se reparten las particiones y
 * cuánto lag acumula en cada una.
 *
 * @param partitionAssignor estrategia de asignación de particiones (range, cooperative-sticky...)
 * @param coordinator       broker que coordina el grupo
 * @param totalLag          suma del lag de todas las particiones
 */
public record ConsumerGroupDetail(
        String groupId,
        String state,
        String partitionAssignor,
        Integer coordinator,
        List<ConsumerGroupMemberView> members,
        List<ConsumerGroupOffsetView> offsets,
        long totalLag) {
}
