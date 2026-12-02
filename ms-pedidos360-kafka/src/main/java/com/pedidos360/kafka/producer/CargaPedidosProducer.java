package com.pedidos360.kafka.producer;

import com.pedidos360.kafka.config.PedidosKafkaProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.stream.IntStream;

/**
 * Guía 3.3.2 - Generador de carga: inunda el topic de carga con mensajes en paralelo.
 * El envío es fire-and-forget; el batching (batch.size, linger.ms) y la compresión
 * snappy del productor son los que permiten miles de mensajes por segundo.
 */
@Slf4j
@Component
public class CargaPedidosProducer {

    private static final int TIENDAS = 5;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;

    public CargaPedidosProducer(KafkaTemplate<String, String> kafkaTemplate, PedidosKafkaProperties properties) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = properties.topics().carga();
    }

    public ResultadoCarga generar(int cantidad) {
        // El productor se crea con el primer envío. Se fuerza aquí, en el hilo de la
        // petición: los hilos del ForkJoinPool común usan otro classloader y no ven las
        // clases del jar de Spring Boot (falla con "JmxReporter cannot be found").
        kafkaTemplate.execute(producer -> null);

        long inicio = System.currentTimeMillis();

        IntStream.range(0, cantidad).parallel().forEach(i ->
                kafkaTemplate.send(topic, "tienda-" + (i % TIENDAS),
                        "Pedido-Carga-" + i + "-Payload-Voluminoso-Para-Llenar-Bytes"));

        // Evita dividir por 0 con cargas chicas
        long duracionMs = Math.max(System.currentTimeMillis() - inicio, 1);
        ResultadoCarga resultado = new ResultadoCarga(cantidad, duracionMs, cantidad / (duracionMs / 1000.0));
        log.info("CARGA COMPLETADA | topic={} | mensajes={} | duracion={} ms | throughput={} msg/s",
                topic, cantidad, duracionMs, String.format("%.2f", resultado.throughput()));
        return resultado;
    }

    public record ResultadoCarga(int mensajes, long duracionMs, double throughput) {
    }
}
