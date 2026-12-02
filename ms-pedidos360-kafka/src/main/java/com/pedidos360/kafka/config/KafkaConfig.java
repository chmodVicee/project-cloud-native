package com.pedidos360.kafka.config;

import com.pedidos360.kafka.dto.PedidoEvento;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.annotation.KafkaListenerConfigurer;
import org.springframework.kafka.config.KafkaListenerEndpointRegistrar;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;

import jakarta.validation.Validator;
import java.util.Map;

/**
 * Cliente Kafka del microservicio. Las propiedades base (bootstrap servers,
 * serializers, acks y el tuning de la guía 3.3.2) vienen de {@code spring.kafka.*};
 * aquí se declaran los dos templates, el manejo de errores de los consumidores y
 * la validación de payloads de los {@code @KafkaListener}.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties({KafkaProperties.class, PedidosKafkaProperties.class})
public class KafkaConfig implements KafkaListenerConfigurer {

    private final Validator validator;

    public KafkaConfig(Validator validator) {
        this.validator = validator;
    }

    /**
     * Template de texto (actividad 3.2.1 y prueba de carga). Se declara explícito
     * porque, al existir el template JSON, Spring Boot ya no crea el suyo.
     */
    @Bean
    @Primary
    public KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Template JSON para {@link PedidoEvento}: reutiliza la configuración del
     * productor de Spring Boot cambiando solo el serializer del valor. Sin headers de
     * tipo, para que el JSON lo pueda leer cualquier consumidor (Streams, Kafka UI).
     */
    @Bean
    @SuppressWarnings("unchecked")
    public KafkaTemplate<String, PedidoEvento> pedidoEventoKafkaTemplate(ProducerFactory<?, ?> producerFactory) {
        Map<String, Object> overrides = Map.of(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class,
                JacksonJsonSerializer.ADD_TYPE_INFO_HEADERS, false);
        return new KafkaTemplate<>((ProducerFactory<String, PedidoEvento>) producerFactory, overrides);
    }

    /**
     * Manejo de errores de los {@code @KafkaListener}: 2 reintentos separados por 1s y,
     * si sigue fallando, se registra el mensaje con su contexto y se continúa con el
     * siguiente. Payloads ilegibles o inválidos no se reintentan (no van a mejorar).
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler((consumerRecord, exception) ->
                log.error("MENSAJE DESCARTADO | topic={} | particion={} | offset={} | key={} | error={}",
                        consumerRecord.topic(), consumerRecord.partition(), consumerRecord.offset(),
                        consumerRecord.key(), exception.getMessage()),
                new FixedBackOff(1000L, 2L));
    }

    /** Activa las anotaciones de Bean Validation sobre los payloads de los listeners. */
    @Override
    public void configureKafkaListeners(KafkaListenerEndpointRegistrar registrar) {
        registrar.setValidator(new SpringValidatorAdapter(validator));
    }
}
