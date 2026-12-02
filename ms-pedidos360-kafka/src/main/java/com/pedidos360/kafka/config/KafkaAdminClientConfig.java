package com.pedidos360.kafka.config;

import org.apache.kafka.clients.admin.AdminClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaAdmin;

/**
 * Cliente administrativo para gestionar topics en runtime (crear, listar, modificar
 * particiones/configuración y eliminar).
 *
 * <p>Reutiliza la configuración de {@link KafkaAdmin}, que Spring Boot construye a
 * partir de {@code spring.kafka.*} (bootstrap servers, timeouts y seguridad). Así el
 * CRUD usa exactamente el mismo cluster que los productores y consumidores, sin
 * duplicar propiedades ni credenciales.
 */
@Configuration
public class KafkaAdminClientConfig {

    /**
     * {@code KafkaAdmin} mantiene su propio cliente para crear los topics de
     * {@link TopicsConfig}; este bean expone un {@link AdminClient} para las
     * operaciones del controlador REST. {@code AdminClient} es thread-safe.
     */
    @Bean(destroyMethod = "close")
    public AdminClient adminClient(KafkaAdmin kafkaAdmin) {
        return AdminClient.create(kafkaAdmin.getConfigurationProperties());
    }
}
