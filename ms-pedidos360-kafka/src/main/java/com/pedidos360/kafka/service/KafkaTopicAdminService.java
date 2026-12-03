package com.pedidos360.kafka.service;

import com.pedidos360.kafka.dto.CreateTopicRequest;
import com.pedidos360.kafka.dto.TopicDetail;
import com.pedidos360.kafka.dto.TopicPartitionView;
import com.pedidos360.kafka.dto.TopicSummary;
import com.pedidos360.kafka.dto.UpdateTopicRequest;
import com.pedidos360.kafka.exception.KafkaAdminException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.ListTopicsOptions;
import org.apache.kafka.clients.admin.NewPartitions;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.admin.TopicListing;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.TopicPartitionInfo;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.errors.InvalidConfigurationException;
import org.apache.kafka.common.errors.InvalidPartitionsException;
import org.apache.kafka.common.errors.InvalidReplicationFactorException;
import org.apache.kafka.common.errors.InvalidRequestException;
import org.apache.kafka.common.errors.PolicyViolationException;
import org.apache.kafka.common.errors.TopicAuthorizationException;
import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Administración de topics en runtime usando {@link AdminClient}.
 *
 * <p>Cubre el ciclo completo: listar, consultar detalle, crear, aumentar particiones,
 * modificar o restablecer configuraciones y eliminar. Los topics internos (los que
 * Kafka marca como {@code internal}, como {@code __consumer_offsets} o los changelog
 * de Kafka Streams) se pueden consultar, pero no eliminar.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaTopicAdminService {

    private static final long TIMEOUT_SEGUNDOS = 15;
    /** Kafka puede tardar en exponer un topic recién creado en la metadata. */
    private static final long ESPERA_TOPIC_MS = 5_000;

    private final AdminClient adminClient;

    /** Lista los topics con su particionado. Por defecto oculta los internos. */
    public List<TopicSummary> list(boolean includeInternal) {
        Map<String, TopicListing> listings = execute("listar topics", "*", () -> await(
                adminClient.listTopics(new ListTopicsOptions().listInternal(includeInternal)).namesToListings()));
        if (listings.isEmpty()) {
            return List.of();
        }
        Map<String, TopicDescription> descriptions = execute("listar topics", "*", () -> await(
                adminClient.describeTopics(listings.keySet()).allTopicNames()));
        return descriptions.values().stream()
                .sorted(Comparator.comparing(TopicDescription::name))
                .map(this::toSummary)
                .toList();
    }

    /** Detalle de un topic: particiones, líder, réplicas, ISR y configuraciones propias. */
    public TopicDetail get(String name) {
        return toDetail(describe(name), describeConfig(name));
    }

    /** Crea un topic con las particiones, réplicas y configuración indicadas. */
    public TopicDetail create(CreateTopicRequest request) {
        validarConfigs(request.configs());
        NewTopic newTopic = new NewTopic(
                request.name(),
                request.partitions(),
                request.replicationFactor().shortValue());
        if (request.configs() != null && !request.configs().isEmpty()) {
            newTopic.configs(request.configs());
        }
        execute("crear", request.name(), () -> await(adminClient.createTopics(List.of(newTopic)).all()));
        log.info("Topic '{}' creado con {} particiones y {} réplicas",
                request.name(), request.partitions(), request.replicationFactor());
        return esperarTopicCreado(request.name());
    }

    /**
     * Reintenta el describe hasta que el broker publique la metadata del topic.
     * En brokers lentos (CI, un solo nodo) el topic existe pero todavía responde
     * UnknownTopicOrPartition, que de otro modo se traduciría en un 404 falso.
     */
    private TopicDetail esperarTopicCreado(String name) {
        long limite = System.currentTimeMillis() + ESPERA_TOPIC_MS;
        while (true) {
            try {
                return get(name);
            } catch (KafkaAdminException ex) {
                if (ex.status() != HttpStatus.NOT_FOUND || System.currentTimeMillis() >= limite) {
                    throw ex;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw ex;
                }
            }
        }
    }

    /**
     * Aplica cambios sobre un topic existente. Las particiones solo pueden aumentar;
     * las configuraciones se alteran de forma incremental (sin borrar las demás).
     */
    public TopicDetail update(String name, UpdateTopicRequest request) {
        validarConfigs(request.configs());
        TopicDescription actual = describe(name);

        if (request.partitions() != null) {
            int actuales = actual.partitions().size();
            if (request.partitions() < actuales) {
                throw new KafkaAdminException(HttpStatus.BAD_REQUEST,
                        "No se pueden reducir las particiones del topic '" + name + "': tiene "
                                + actuales + " y se pidieron " + request.partitions());
            }
            if (request.partitions() > actuales) {
                execute("aumentar las particiones de", name, () -> await(adminClient
                        .createPartitions(Map.of(name, NewPartitions.increaseTo(request.partitions())))
                        .all()));
                log.info("Topic '{}' ampliado de {} a {} particiones", name, actuales, request.partitions());
            }
        }

        if (request.configs() != null && !request.configs().isEmpty()) {
            alterConfigs(name, request.configs());
            log.info("Configuración del topic '{}' actualizada: {}", name, request.configs().keySet());
        }

        return get(name);
    }

    /** Elimina un topic. Rechaza topics internos para no romper Kafka ni Kafka Streams. */
    public void delete(String name) {
        TopicDescription description = describe(name);
        if (description.isInternal()) {
            throw new KafkaAdminException(HttpStatus.CONFLICT,
                    "No se puede eliminar el topic interno '" + name + "'");
        }
        execute("eliminar", name, () -> await(adminClient.deleteTopics(List.of(name)).all()));
        log.info("Topic '{}' eliminado", name);
    }

    private void alterConfigs(String name, Map<String, String> configs) {
        List<AlterConfigOp> operaciones = configs.entrySet().stream()
                .map(entry -> {
                    boolean restablecer = entry.getValue() == null || entry.getValue().isBlank();
                    ConfigEntry configEntry = new ConfigEntry(entry.getKey(), restablecer ? null : entry.getValue());
                    return new AlterConfigOp(configEntry,
                            restablecer ? AlterConfigOp.OpType.DELETE : AlterConfigOp.OpType.SET);
                })
                .toList();
        ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, name);
        execute("modificar la configuración de", name, () -> await(
                adminClient.incrementalAlterConfigs(Map.of(resource, operaciones)).all()));
    }

    private TopicDescription describe(String name) {
        Map<String, TopicDescription> descriptions = execute("describir", name, () -> await(
                adminClient.describeTopics(List.of(name)).allTopicNames()));
        TopicDescription description = descriptions.get(name);
        if (description == null) {
            throw new KafkaAdminException(HttpStatus.NOT_FOUND, "El topic '" + name + "' no existe");
        }
        return description;
    }

    private Config describeConfig(String name) {
        ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, name);
        Map<ConfigResource, Config> configs = execute("leer la configuración de", name, () -> await(
                adminClient.describeConfigs(List.of(resource)).all()));
        return configs.get(resource);
    }

    private TopicSummary toSummary(TopicDescription description) {
        int replicas = description.partitions().isEmpty()
                ? 0
                : description.partitions().getFirst().replicas().size();
        return new TopicSummary(description.name(), description.partitions().size(), replicas,
                description.isInternal());
    }

    private TopicDetail toDetail(TopicDescription description, Config config) {
        List<TopicPartitionView> partitions = description.partitions().stream()
                .map(this::toPartition)
                .toList();
        Map<String, String> configs = config == null
                ? Map.of()
                : config.entries().stream()
                        .filter(entry -> !entry.isDefault() && entry.value() != null)
                        .collect(Collectors.toMap(ConfigEntry::name, ConfigEntry::value,
                                (actual, reemplazo) -> reemplazo, TreeMap::new));
        return new TopicDetail(description.name(), description.isInternal(), partitions, configs);
    }

    private TopicPartitionView toPartition(TopicPartitionInfo partition) {
        return new TopicPartitionView(
                partition.partition(),
                partition.leader() == null ? null : partition.leader().id(),
                partition.replicas().stream().map(node -> node.id()).toList(),
                partition.isr().stream().map(node -> node.id()).toList());
    }

    private static void validarConfigs(Map<String, String> configs) {
        if (configs == null) {
            return;
        }
        boolean nombreVacio = configs.keySet().stream().anyMatch(key -> key == null || key.isBlank());
        if (nombreVacio) {
            throw new KafkaAdminException(HttpStatus.BAD_REQUEST,
                    "Todas las configuraciones deben tener un nombre");
        }
    }

    private static <T> T await(KafkaFuture<T> future)
            throws ExecutionException, InterruptedException, TimeoutException {
        return future.get(TIMEOUT_SEGUNDOS, TimeUnit.SECONDS);
    }

    private <T> T execute(String accion, String topic, KafkaOperation<T> operation) {
        try {
            return operation.run();
        } catch (ExecutionException ex) {
            Throwable causa = ex.getCause() == null ? ex : ex.getCause();
            throw traducir(accion, topic, causa);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new KafkaAdminException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La operación para " + accion + " el topic '" + topic + "' fue interrumpida", ex);
        } catch (TimeoutException ex) {
            throw new KafkaAdminException(HttpStatus.GATEWAY_TIMEOUT,
                    "Kafka no respondió en " + TIMEOUT_SEGUNDOS + "s al intentar " + accion
                            + " el topic '" + topic + "'", ex);
        }
    }

    private static RuntimeException traducir(String accion, String topic, Throwable causa) {
        if (causa instanceof UnknownTopicOrPartitionException) {
            return new KafkaAdminException(HttpStatus.NOT_FOUND, "El topic '" + topic + "' no existe");
        }
        if (causa instanceof TopicExistsException) {
            return new KafkaAdminException(HttpStatus.CONFLICT, "El topic '" + topic + "' ya existe");
        }
        if (causa instanceof InvalidPartitionsException
                || causa instanceof InvalidReplicationFactorException
                || causa instanceof InvalidConfigurationException
                || causa instanceof InvalidRequestException
                || causa instanceof PolicyViolationException) {
            return new KafkaAdminException(HttpStatus.BAD_REQUEST,
                    "Kafka rechazó la operación para el topic '" + topic + "': " + causa.getMessage(), causa);
        }
        if (causa instanceof TopicAuthorizationException) {
            return new KafkaAdminException(HttpStatus.FORBIDDEN,
                    "Sin permisos para " + accion + " el topic '" + topic + "'", causa);
        }
        return new KafkaAdminException(HttpStatus.SERVICE_UNAVAILABLE,
                "No se pudo " + accion + " el topic '" + topic + "' en Kafka: " + causa.getMessage(), causa);
    }

    @FunctionalInterface
    private interface KafkaOperation<T> {
        T run() throws ExecutionException, InterruptedException, TimeoutException;
    }
}
