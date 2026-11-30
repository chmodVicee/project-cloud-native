package com.pedidos360.kafka.producer;

import com.pedidos360.kafka.config.PedidosKafkaProperties;
import com.pedidos360.kafka.dto.PedidoEvento;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

/**
 * Productor de la entrada del pipeline. Usa el usuario como key: Kafka envía todos
 * los pedidos de un usuario a la misma partición, lo que mantiene su orden y permite
 * que Kafka Streams agregue el total por usuario sin reparticionar.
 */
@Slf4j
@Component
public class PedidoEventoProducer {

    private final KafkaTemplate<String, PedidoEvento> kafkaTemplate;
    private final String topic;

    public PedidoEventoProducer(KafkaTemplate<String, PedidoEvento> kafkaTemplate,
                                PedidosKafkaProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = properties.topics().eventos();
    }

    public CompletableFuture<SendResult<String, PedidoEvento>> publicar(PedidoEvento evento) {
        PedidoEvento conHora = evento.timestamp() == null
                ? evento.conTimestamp(System.currentTimeMillis())
                : evento;
        return kafkaTemplate.send(topic, conHora.usuario(), conHora)
                .whenComplete((resultado, error) -> {
                    if (error != null) {
                        log.error("Error publicando pedido {} en {}: {}", conHora.pedidoId(), topic, error.getMessage());
                    } else {
                        log.info("PEDIDO PUBLICADO | topic={} | particion={} | offset={} | pedido={} | usuario={}",
                                topic, resultado.getRecordMetadata().partition(),
                                resultado.getRecordMetadata().offset(), conHora.pedidoId(), conHora.usuario());
                    }
                });
    }
}
