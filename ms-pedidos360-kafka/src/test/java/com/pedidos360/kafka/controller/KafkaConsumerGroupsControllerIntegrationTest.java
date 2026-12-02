package com.pedidos360.kafka.controller;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Administración de consumer groups contra un broker Kafka embebido: listar,
 * inspeccionar lag, reposicionar offsets, eliminar y rechazar cambios sobre un
 * grupo con consumidores conectados.
 */
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.streams.auto-startup=false",
        "spring.kafka.admin.auto-create=false",
        "spring.kafka.streams.replication-factor=1",
        "pedidos.topics.replicas=1"
})
@EmbeddedKafka(partitions = 1)
@AutoConfigureMockMvc
class KafkaConsumerGroupsControllerIntegrationTest {

    private static final int MENSAJES = 5;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminClient adminClient;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Test
    void inspeccionaReposicionaYEliminaUnGrupo() throws Exception {
        String topic = topicConMensajes();
        String grupo = "grupo-test-" + UUID.randomUUID();
        TopicPartition partition = new TopicPartition(topic, 0);

        // El grupo procesó 2 de 5 mensajes y se desconectó: queda con lag 3
        try (Consumer<String, String> consumer = consumer(grupo)) {
            consumer.assign(List.of(partition));
            consumer.commitSync(Map.of(partition, new OffsetAndMetadata(2)));
        }

        mockMvc.perform(get("/api/kafka/consumer-groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].groupId", hasItem(grupo)));

        mockMvc.perform(get("/api/kafka/consumer-groups/{groupId}", grupo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groupId").value(grupo))
                .andExpect(jsonPath("$.members.length()").value(0))
                .andExpect(jsonPath("$.offsets[0].topic").value(topic))
                .andExpect(jsonPath("$.offsets[0].committedOffset").value(2))
                .andExpect(jsonPath("$.offsets[0].endOffset").value(MENSAJES))
                .andExpect(jsonPath("$.offsets[0].lag").value(3))
                .andExpect(jsonPath("$.totalLag").value(3));

        // LATEST: descarta lo pendiente
        mockMvc.perform(post("/api/kafka/consumer-groups/{groupId}/reset-offsets", grupo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"topic":"%s","to":"LATEST"}
                                """.formatted(topic)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offsets[0].committedOffset").value(MENSAJES))
                .andExpect(jsonPath("$.totalLag").value(0));

        // EARLIEST: vuelve a procesar todo
        mockMvc.perform(post("/api/kafka/consumer-groups/{groupId}/reset-offsets", grupo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"topic":"%s","to":"EARLIEST"}
                                """.formatted(topic)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offsets[0].committedOffset").value(0))
                .andExpect(jsonPath("$.totalLag").value(MENSAJES));

        mockMvc.perform(delete("/api/kafka/consumer-groups/{groupId}", grupo))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/kafka/consumer-groups/{groupId}", grupo))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void rechazaCambiosSobreUnGrupoConConsumidoresConectados() throws Exception {
        String topic = topicConMensajes();
        String grupo = "grupo-activo-" + UUID.randomUUID();

        try (Consumer<String, String> consumer = consumer(grupo)) {
            consumer.subscribe(List.of(topic));
            long limite = System.currentTimeMillis() + 15_000;
            while (consumer.assignment().isEmpty() && System.currentTimeMillis() < limite) {
                consumer.poll(Duration.ofMillis(200));
            }

            mockMvc.perform(get("/api/kafka/consumer-groups/{groupId}", grupo))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.state").value("STABLE"))
                    .andExpect(jsonPath("$.members.length()").value(1))
                    .andExpect(jsonPath("$.members[0].partitions[0]").value(topic + "-0"));

            mockMvc.perform(post("/api/kafka/consumer-groups/{groupId}/reset-offsets", grupo)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"topic":"%s","to":"EARLIEST"}
                                    """.formatted(topic)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").exists());

            mockMvc.perform(delete("/api/kafka/consumer-groups/{groupId}", grupo))
                    .andExpect(status().isConflict());
        }
    }

    @Test
    void validaElCuerpoYLosRecursosInexistentes() throws Exception {
        String grupo = "grupo-validacion-" + UUID.randomUUID();

        // Posición desconocida -> 400 (enum inválido)
        mockMvc.perform(post("/api/kafka/consumer-groups/{groupId}/reset-offsets", grupo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"topic":"cualquiera","to":"AYER"}
                                """))
                .andExpect(status().isBadRequest());

        // Falta el topic -> 400 de Bean Validation
        mockMvc.perform(post("/api/kafka/consumer-groups/{groupId}/reset-offsets", grupo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"to":"LATEST"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.topic").exists());

        // Topic inexistente -> 404
        mockMvc.perform(post("/api/kafka/consumer-groups/{groupId}/reset-offsets", grupo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"topic":"no-existe-%s","to":"LATEST"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isNotFound());

        // Grupo inexistente -> 404
        mockMvc.perform(get("/api/kafka/consumer-groups/{groupId}", grupo))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/kafka/consumer-groups/{groupId}", grupo))
                .andExpect(status().isNotFound());
    }

    /** Crea un topic de 1 partición con {@link #MENSAJES} mensajes. */
    private String topicConMensajes() throws Exception {
        String topic = "grupos-test-" + UUID.randomUUID();
        adminClient.createTopics(List.of(new NewTopic(topic, 1, (short) 1))).all().get(10, TimeUnit.SECONDS);
        Map<String, Object> props = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        try (Producer<String, String> producer = new KafkaProducer<>(props, new StringSerializer(), new StringSerializer())) {
            for (int i = 0; i < MENSAJES; i++) {
                producer.send(new ProducerRecord<>(topic, "k" + i, "mensaje-" + i)).get(10, TimeUnit.SECONDS);
            }
        }
        return topic;
    }

    private Consumer<String, String> consumer(String grupo) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(embeddedKafkaBroker, grupo, false);
        return new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
    }
}
