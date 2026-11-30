package com.pedidos360.kafka.consumer;

import com.pedidos360.kafka.config.PedidosKafkaProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Guía 3.3.2 - Consumidor con retardo simulado: es más lento que el productor para
 * provocar consumer lag (visible en Kafka UI → Consumers → analitica-pedidos-group).
 *
 * <p>Para bajar el lag se suman consumidores al grupo: subiendo la concurrencia
 * (CARGA_CONCURRENCIA=3) o levantando más instancias. Como el topic tiene 3
 * particiones, hasta 3 consumidores se reparten la carga.
 */
@Slf4j
@Component
public class CargaPedidosConsumer {

    private static final long LOG_CADA = 10_000;

    private final long retardoMs;
    private final AtomicLong procesados = new AtomicLong();

    public CargaPedidosConsumer(PedidosKafkaProperties properties) {
        this.retardoMs = properties.carga().retardoMs();
    }

    @KafkaListener(topics = "${pedidos.topics.carga}", groupId = "${pedidos.carga.group-id}",
            concurrency = "${pedidos.carga.concurrencia}")
    public void procesar(String mensaje) {
        // Simula un procesamiento pesado (escribir en BD, analítica, etc.)
        try {
            Thread.sleep(retardoMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // Se registra cada 10.000 mensajes para no saturar el log
        long total = procesados.incrementAndGet();
        if (total % LOG_CADA == 0) {
            log.info("CARGA PROCESADA | mensajes={}", total);
        }
    }
}
