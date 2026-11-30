package com.pedidos360.kafka.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Topics del pipeline y de la prueba de carga. Spring ({@code KafkaAdmin}) los crea
 * al arrancar si no existen y, con {@code spring.kafka.admin.modify-topic-configs},
 * actualiza su configuración si cambió. Kafka Streams no crea el topic de entrada:
 * sin este paso el pipeline se detiene con MissingSourceTopicException.
 *
 * <p>Todos usan 3 particiones (paralelismo de hasta 3 consumidores por grupo) y
 * 3 réplicas con min.insync.replicas=2: con acks=all el cluster sigue aceptando
 * escrituras aunque caiga un broker. La retención se ajusta a cada flujo.
 */
@Configuration
public class TopicsConfig {

    private final PedidosKafkaProperties.Topics topics;

    public TopicsConfig(PedidosKafkaProperties properties) {
        this.topics = properties.topics();
    }

    /** Entrada del pipeline: pedidos crudos, se guardan 7 días para poder reprocesar. */
    @Bean
    public NewTopic pedidosEventosTopic() {
        return base(topics.eventos())
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
                .config(TopicConfig.RETENTION_MS_CONFIG, millis(Duration.ofDays(7)))
                .build();
    }

    /** Salida del pipeline: alertas de pedidos sospechosos, se auditan durante 30 días. */
    @Bean
    public NewTopic pedidosAlertasTopic() {
        return base(topics.alertas())
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
                .config(TopicConfig.RETENTION_MS_CONFIG, millis(Duration.ofDays(30)))
                .build();
    }

    /** Total por usuario: compactado, Kafka conserva solo el último valor de cada key. */
    @Bean
    public NewTopic pedidosTotalesTopic() {
        return base(topics.totales())
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT)
                .build();
    }

    /**
     * Prueba de carga (guía 3.3.2): retención agresiva solo en este topic, para no
     * afectar al resto. Borra mensajes de más de 5 minutos o cuando una partición
     * supera 50MB. Segmentos de 1MB: Kafka solo borra segmentos cerrados, así que con
     * el default (1GB) la retención no se vería en la demo.
     */
    @Bean
    public NewTopic pedidosCargaTopic() {
        return base(topics.carga())
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
                .config(TopicConfig.RETENTION_MS_CONFIG, millis(Duration.ofMinutes(5)))
                .config(TopicConfig.RETENTION_BYTES_CONFIG, bytes(DataSize.ofMegabytes(50)))
                .config(TopicConfig.SEGMENT_BYTES_CONFIG, bytes(DataSize.ofMegabytes(1)))
                .build();
    }

    private TopicBuilder base(String nombre) {
        return TopicBuilder.name(nombre)
                .partitions(topics.particiones())
                .replicas(topics.replicas())
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, String.valueOf(topics.minInsyncEfectivo()));
    }

    private static String millis(Duration duracion) {
        return String.valueOf(duracion.toMillis());
    }

    private static String bytes(DataSize tamano) {
        return String.valueOf(tamano.toBytes());
    }
}
