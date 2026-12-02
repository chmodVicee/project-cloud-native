package com.pedidos360.kafka.controller;

import com.pedidos360.kafka.dto.PedidoEvento;
import com.pedidos360.kafka.producer.PedidoEventoProducer;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Guía 3.2.2 - Entrada del pipeline: publica un pedido en {@code pedidos-eventos}. */
@Slf4j
@RestController
@RequestMapping("/api/kafka/pedidos")
@RequiredArgsConstructor
public class PedidosPipelineController {

    private static final long TIMEOUT_SEGUNDOS = 10;

    private final PedidoEventoProducer producer;

    /** Espera la confirmación del broker para responder en qué partición y offset quedó. */
    @PostMapping
    public ResponseEntity<String> publicar(@Valid @RequestBody PedidoEvento evento)
            throws ExecutionException, InterruptedException, TimeoutException {
        RecordMetadata metadata = producer.publicar(evento)
                .get(TIMEOUT_SEGUNDOS, TimeUnit.SECONDS)
                .getRecordMetadata();
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(String.format(
                "Pedido %s de %s publicado en %s | particion=%d | offset=%d",
                evento.pedidoId(), evento.usuario(), metadata.topic(), metadata.partition(), metadata.offset()));
    }

    @ExceptionHandler({ExecutionException.class, TimeoutException.class})
    public ResponseEntity<String> kafkaNoDisponible(Exception e) {
        log.error("No se pudo publicar el pedido en Kafka: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body("Kafka no confirmó el pedido: " + e.getMessage());
    }
}
