package com.pedidos360.kafka.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CRUD completo contra un broker Kafka embebido: crear, listar, consultar, modificar
 * particiones y configuraciones, restablecer una configuración y eliminar.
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
class KafkaTopicsControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void crudCompletoDeUnTopic() throws Exception {
        String topic = "admin-test-" + UUID.randomUUID();

        // Crear
        mockMvc.perform(post("/api/kafka/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","partitions":3,"replicationFactor":1,
                                 "configs":{"retention.ms":"60000","cleanup.policy":"delete"}}
                                """.formatted(topic)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(topic))
                .andExpect(jsonPath("$.internal").value(false))
                .andExpect(jsonPath("$.partitions.length()").value(3))
                .andExpect(jsonPath("$.configs['retention.ms']").value("60000"))
                .andExpect(jsonPath("$.configs['cleanup.policy']").value("delete"));

        // Listar (sin internos)
        mockMvc.perform(get("/api/kafka/topics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem(topic)));

        // Detalle
        mockMvc.perform(get("/api/kafka/topics/{name}", topic))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(topic))
                .andExpect(jsonPath("$.partitions.length()").value(3))
                .andExpect(jsonPath("$.partitions[0].replicas.length()").value(1))
                .andExpect(jsonPath("$.configs['retention.ms']").value("60000"));

        // Modificar una configuración sin borrar las demás
        mockMvc.perform(patch("/api/kafka/topics/{name}", topic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"configs":{"retention.ms":"120000"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configs['retention.ms']").value("120000"))
                .andExpect(jsonPath("$.configs['cleanup.policy']").value("delete"));

        // Aumentar particiones
        mockMvc.perform(patch("/api/kafka/topics/{name}", topic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"partitions":4}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partitions.length()").value(4));

        // Restablecer una configuración al valor por defecto del broker
        mockMvc.perform(patch("/api/kafka/topics/{name}", topic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"configs":{"retention.ms":null}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configs['retention.ms']").doesNotExist())
                .andExpect(jsonPath("$.configs['cleanup.policy']").value("delete"));

        // Eliminar
        mockMvc.perform(delete("/api/kafka/topics/{name}", topic))
                .andExpect(status().isNoContent());

        // Ya no existe
        mockMvc.perform(get("/api/kafka/topics/{name}", topic))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void rechazaTopicDuplicadoEIntentosInvalidos() throws Exception {
        String topic = "admin-dup-" + UUID.randomUUID();
        String body = """
                {"name":"%s","partitions":2,"replicationFactor":1}
                """.formatted(topic);

        mockMvc.perform(post("/api/kafka/topics")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());

        // Duplicado -> 409
        mockMvc.perform(post("/api/kafka/topics")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").exists());

        // Reducir particiones -> 400
        mockMvc.perform(patch("/api/kafka/topics/{name}", topic)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"partitions":1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());

        mockMvc.perform(delete("/api/kafka/topics/{name}", topic))
                .andExpect(status().isNoContent());
    }

    @Test
    void validaElCuerpoYElNombreDelTopic() throws Exception {
        // Particiones inválidas -> 400 de Bean Validation
        mockMvc.perform(post("/api/kafka/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"admin-invalido","partitions":0,"replicationFactor":1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.partitions").exists());

        // Nombre con espacios -> 400
        mockMvc.perform(post("/api/kafka/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"topic con espacios","partitions":1,"replicationFactor":1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.name").exists());

        // Topic inexistente -> 404
        mockMvc.perform(get("/api/kafka/topics/{name}", "no-existe-" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }
}
