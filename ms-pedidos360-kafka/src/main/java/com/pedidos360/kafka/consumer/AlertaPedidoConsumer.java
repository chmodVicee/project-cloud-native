package com.pedidos360.kafka.consumer;

import com.pedidos360.kafka.dto.AlertaPedido;
import com.pedidos360.kafka.service.NotificacionAlertaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Consumidor de las alertas que genera el pipeline. Deserializa el JSON a
 * {@link AlertaPedido} y lo valida; un mensaje corrupto o incompleto no detiene el
 * consumidor: el ErrorHandlingDeserializer y el DefaultErrorHandler lo registran en
 * el log y se continúa con el siguiente (ver KafkaConfig).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertaPedidoConsumer {

    private final NotificacionAlertaService notificaciones;

    @KafkaListener(topics = "${pedidos.topics.alertas}", groupId = "${pedidos.alertas.group-id}",
            properties = {
                    "value.deserializer=org.springframework.kafka.support.serializer.ErrorHandlingDeserializer",
                    "spring.deserializer.value.delegate.class=org.springframework.kafka.support.serializer.JacksonJsonDeserializer",
                    "spring.json.value.default.type=com.pedidos360.kafka.dto.AlertaPedido",
                    "spring.json.use.type.headers=false"
            })
    public void recibir(@Payload @Valid AlertaPedido alerta,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) int particion,
                        @Header(KafkaHeaders.OFFSET) long offset) {
        log.info("ALERTA RECIBIDA | particion={} | offset={} | pedido={}", particion, offset, alerta.pedidoId());
        notificaciones.notificar(alerta);
    }
}
