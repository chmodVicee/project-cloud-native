package com.pedidos360.kafka.service;

import com.pedidos360.kafka.dto.ConsumerGroupDetail;
import com.pedidos360.kafka.dto.ConsumerGroupMemberView;
import com.pedidos360.kafka.dto.ConsumerGroupOffsetView;
import com.pedidos360.kafka.dto.ConsumerGroupSummary;
import com.pedidos360.kafka.dto.ResetOffsetsRequest;
import com.pedidos360.kafka.exception.KafkaAdminException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.ConsumerGroupDescription;
import org.apache.kafka.clients.admin.GroupListing;
import org.apache.kafka.clients.admin.ListGroupsOptions;
import org.apache.kafka.clients.admin.ListOffsetsResult.ListOffsetsResultInfo;
import org.apache.kafka.clients.admin.MemberDescription;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.GroupState;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.GroupAuthorizationException;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.apache.kafka.common.errors.GroupNotEmptyException;
import org.apache.kafka.common.errors.UnknownMemberIdException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Administración de consumer groups en runtime usando {@link AdminClient}.
 *
 * <p>Permite listar los grupos, inspeccionar sus consumidores y el lag por partición,
 * reposicionar sus offsets (reprocesar desde el inicio o saltar lo pendiente) y
 * eliminarlos. Las operaciones que modifican un grupo exigen que no tenga
 * consumidores conectados, igual que {@code kafka-consumer-groups}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaConsumerGroupAdminService {

    private static final long TIMEOUT_SEGUNDOS = 15;

    private final AdminClient adminClient;

    /** Lista los consumer groups (incluido el de Kafka Streams) con su estado y miembros. */
    public List<ConsumerGroupSummary> list() {
        List<String> groupIds = execute("listar", "*", () -> await(
                adminClient.listGroups(ListGroupsOptions.forConsumerGroups()).all()))
                .stream()
                .map(GroupListing::groupId)
                .toList();
        if (groupIds.isEmpty()) {
            return List.of();
        }
        Map<String, ConsumerGroupDescription> descriptions = execute("listar", "*", () -> await(
                adminClient.describeConsumerGroups(groupIds).all()));
        return descriptions.values().stream()
                .sorted(Comparator.comparing(ConsumerGroupDescription::groupId))
                .map(group -> new ConsumerGroupSummary(group.groupId(), estado(group), group.members().size()))
                .toList();
    }

    /** Detalle de un grupo: consumidores, particiones asignadas y lag por partición. */
    public ConsumerGroupDetail get(String groupId) {
        ConsumerGroupDescription group = describe(groupId);
        Map<TopicPartition, OffsetAndMetadata> committed = committedOffsets(groupId);
        if (noExiste(group, committed)) {
            throw new KafkaAdminException(HttpStatus.NOT_FOUND, "El consumer group '" + groupId + "' no existe");
        }

        Map<TopicPartition, Long> endOffsets = offsets(groupId, committed.keySet().stream().toList(),
                OffsetSpec.latest());
        Map<TopicPartition, String> asignadas = new HashMap<>();
        group.members().forEach(member -> member.assignment().topicPartitions()
                .forEach(partition -> asignadas.put(partition, member.clientId())));

        List<ConsumerGroupOffsetView> offsets = committed.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(
                        Comparator.comparing(TopicPartition::topic).thenComparingInt(TopicPartition::partition)))
                .map(entry -> {
                    TopicPartition partition = entry.getKey();
                    long actual = entry.getValue().offset();
                    long fin = endOffsets.getOrDefault(partition, actual);
                    return new ConsumerGroupOffsetView(partition.topic(), partition.partition(), actual, fin,
                            Math.max(0, fin - actual), asignadas.get(partition));
                })
                .toList();

        List<ConsumerGroupMemberView> members = group.members().stream()
                .map(this::toMember)
                .toList();
        long totalLag = offsets.stream().mapToLong(ConsumerGroupOffsetView::lag).sum();
        return new ConsumerGroupDetail(groupId, estado(group), group.partitionAssignor(),
                group.coordinator() == null ? null : group.coordinator().id(), members, offsets, totalLag);
    }

    /**
     * Mueve los offsets del grupo al inicio o al final de todas las particiones del
     * topic. Equivale a {@code kafka-consumer-groups --reset-offsets --execute}.
     */
    public ConsumerGroupDetail resetOffsets(String groupId, ResetOffsetsRequest request) {
        exigirSinConsumidores(describe(groupId), "reposicionar sus offsets");

        TopicDescription topic = execute("leer el topic de", groupId, () -> await(
                adminClient.describeTopics(List.of(request.topic())).allTopicNames())).get(request.topic());
        List<TopicPartition> partitions = topic.partitions().stream()
                .map(info -> new TopicPartition(request.topic(), info.partition()))
                .toList();
        OffsetSpec spec = switch (request.to()) {
            case EARLIEST -> OffsetSpec.earliest();
            case LATEST -> OffsetSpec.latest();
        };
        Map<TopicPartition, OffsetAndMetadata> nuevos = offsets(groupId, partitions, spec).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> new OffsetAndMetadata(entry.getValue())));

        execute("reposicionar los offsets de", groupId, () -> await(
                adminClient.alterConsumerGroupOffsets(groupId, nuevos).all()));
        log.info("Offsets del grupo '{}' en el topic '{}' movidos a {}: {}",
                groupId, request.topic(), request.to(), nuevos.values().stream().map(OffsetAndMetadata::offset).toList());
        return get(groupId);
    }

    /** Elimina el grupo y sus offsets confirmados. Rechaza grupos con consumidores activos. */
    public void delete(String groupId) {
        ConsumerGroupDescription group = describe(groupId);
        if (noExiste(group, committedOffsets(groupId))) {
            throw new KafkaAdminException(HttpStatus.NOT_FOUND, "El consumer group '" + groupId + "' no existe");
        }
        exigirSinConsumidores(group, "eliminarlo");
        execute("eliminar", groupId, () -> await(adminClient.deleteConsumerGroups(List.of(groupId)).all()));
        log.info("Consumer group '{}' eliminado", groupId);
    }

    private ConsumerGroupDescription describe(String groupId) {
        return execute("describir", groupId, () -> await(
                adminClient.describeConsumerGroups(List.of(groupId)).all())).get(groupId);
    }

    private Map<TopicPartition, OffsetAndMetadata> committedOffsets(String groupId) {
        Map<TopicPartition, OffsetAndMetadata> committed = execute("leer los offsets de", groupId, () -> await(
                adminClient.listConsumerGroupOffsets(groupId).partitionsToOffsetAndMetadata()));
        // Kafka devuelve null en las particiones asignadas que aún no tienen commit
        Map<TopicPartition, OffsetAndMetadata> conCommit = new HashMap<>();
        committed.forEach((partition, offset) -> {
            if (offset != null) {
                conCommit.put(partition, offset);
            }
        });
        return conCommit;
    }

    private Map<TopicPartition, Long> offsets(String groupId, List<TopicPartition> partitions, OffsetSpec spec) {
        if (partitions.isEmpty()) {
            return Map.of();
        }
        Map<TopicPartition, OffsetSpec> request = partitions.stream()
                .collect(Collectors.toMap(Function.identity(), partition -> spec));
        Map<TopicPartition, ListOffsetsResultInfo> result = execute("leer los offsets de", groupId, () -> await(
                adminClient.listOffsets(request).all()));
        return result.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().offset()));
    }

    /**
     * Un grupo que nunca existió (o ya se eliminó) se describe como DEAD/EMPTY, sin
     * miembros ni offsets; las versiones nuevas del broker responden GROUP_ID_NOT_FOUND.
     */
    private static boolean noExiste(ConsumerGroupDescription group, Map<TopicPartition, OffsetAndMetadata> committed) {
        return group.members().isEmpty() && committed.isEmpty()
                && (group.groupState() == GroupState.DEAD || group.groupState() == GroupState.EMPTY);
    }

    private static void exigirSinConsumidores(ConsumerGroupDescription group, String accion) {
        if (!group.members().isEmpty()) {
            throw new KafkaAdminException(HttpStatus.CONFLICT,
                    "El consumer group '" + group.groupId() + "' tiene " + group.members().size()
                            + " consumidor(es) conectado(s): detenlos antes de " + accion);
        }
    }

    private static String estado(ConsumerGroupDescription group) {
        return group.groupState() == null ? GroupState.UNKNOWN.name() : group.groupState().name();
    }

    private ConsumerGroupMemberView toMember(MemberDescription member) {
        List<String> partitions = member.assignment().topicPartitions().stream()
                .sorted(Comparator.comparing(TopicPartition::topic).thenComparingInt(TopicPartition::partition))
                .map(TopicPartition::toString)
                .toList();
        return new ConsumerGroupMemberView(member.consumerId(), member.clientId(), member.host(), partitions);
    }

    private static <T> T await(KafkaFuture<T> future)
            throws ExecutionException, InterruptedException, TimeoutException {
        return future.get(TIMEOUT_SEGUNDOS, TimeUnit.SECONDS);
    }

    private <T> T execute(String accion, String groupId, KafkaOperation<T> operation) {
        try {
            return operation.run();
        } catch (ExecutionException ex) {
            Throwable causa = ex.getCause() == null ? ex : ex.getCause();
            throw traducir(accion, groupId, causa);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new KafkaAdminException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La operación para " + accion + " el consumer group '" + groupId + "' fue interrumpida", ex);
        } catch (TimeoutException ex) {
            throw new KafkaAdminException(HttpStatus.GATEWAY_TIMEOUT,
                    "Kafka no respondió en " + TIMEOUT_SEGUNDOS + "s al intentar " + accion
                            + " el consumer group '" + groupId + "'", ex);
        }
    }

    private static RuntimeException traducir(String accion, String groupId, Throwable causa) {
        if (causa instanceof GroupIdNotFoundException) {
            return new KafkaAdminException(HttpStatus.NOT_FOUND, "El consumer group '" + groupId + "' no existe");
        }
        if (causa instanceof UnknownTopicOrPartitionException) {
            return new KafkaAdminException(HttpStatus.NOT_FOUND,
                    "El topic indicado para el consumer group '" + groupId + "' no existe");
        }
        if (causa instanceof GroupNotEmptyException || causa instanceof UnknownMemberIdException) {
            return new KafkaAdminException(HttpStatus.CONFLICT,
                    "No se puede " + accion + " el consumer group '" + groupId
                            + "': tiene consumidores conectados. Detenlos primero.", causa);
        }
        if (causa instanceof GroupAuthorizationException) {
            return new KafkaAdminException(HttpStatus.FORBIDDEN,
                    "Sin permisos para " + accion + " el consumer group '" + groupId + "'", causa);
        }
        return new KafkaAdminException(HttpStatus.SERVICE_UNAVAILABLE,
                "No se pudo " + accion + " el consumer group '" + groupId + "' en Kafka: " + causa.getMessage(), causa);
    }

    @FunctionalInterface
    private interface KafkaOperation<T> {
        T run() throws ExecutionException, InterruptedException, TimeoutException;
    }
}
