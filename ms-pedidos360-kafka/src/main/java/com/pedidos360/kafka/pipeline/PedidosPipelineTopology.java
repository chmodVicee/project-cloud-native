package com.pedidos360.kafka.pipeline;

import com.pedidos360.kafka.config.PedidosKafkaProperties;
import com.pedidos360.kafka.dto.AlertaPedido;
import com.pedidos360.kafka.dto.PedidoEvento;
import com.pedidos360.kafka.dto.TotalUsuario;
import com.pedidos360.kafka.service.PedidoAnalisisService;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.state.KeyValueStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.support.serializer.JacksonJsonSerde;

/**
 * Guía 3.2.2 - Pipeline de eventos end-to-end con Kafka Streams, aplicado a pedidos:
 *
 * <pre>
 * pedidos-eventos ─► filtro (monto mínimo) ─► enriquecimiento (USD) ─┬─► detección ─► pedidos-alertas
 *                                                                    └─► total por usuario ─► pedidos-totales-usuario
 * </pre>
 *
 * La topología solo conecta los pasos; las reglas viven en {@link PedidoAnalisisService}.
 */
@Slf4j
@Configuration
@EnableKafkaStreams
public class PedidosPipelineTopology {

    static final String STORE_TOTALES = "totales-por-usuario";

    private final PedidosKafkaProperties.Topics topics;
    private final PedidoAnalisisService analisis;

    public PedidosPipelineTopology(PedidosKafkaProperties properties, PedidoAnalisisService analisis) {
        this.topics = properties.topics();
        this.analisis = analisis;
    }

    @Bean
    public KStream<String, PedidoEvento> pedidosPipeline(StreamsBuilder builder) {
        JacksonJsonSerde<PedidoEvento> eventoSerde = jsonSerde(PedidoEvento.class);
        JacksonJsonSerde<AlertaPedido> alertaSerde = jsonSerde(AlertaPedido.class);
        JacksonJsonSerde<TotalUsuario> totalSerde = jsonSerde(TotalUsuario.class);

        // 1. LEER (source): la key es el usuario
        KStream<String, PedidoEvento> entrada = builder.stream(topics.eventos(),
                Consumed.with(Serdes.String(), eventoSerde));

        // 2. PROCESAR: filtrar pedidos irrelevantes y enriquecer con el monto en USD
        KStream<String, PedidoEvento> validos = entrada
                .filter((usuario, evento) -> analisis.esProcesable(evento))
                .mapValues(analisis::enriquecer)
                .peek((usuario, evento) -> log.info("PEDIDO PROCESADO | pedido={} | usuario={} | monto={} CLP ({} USD)",
                        evento.pedidoId(), usuario, evento.monto(), evento.montoUsd()));

        // 3a. DETECTAR y ESCRIBIR (sink): solo los pedidos sospechosos generan alerta
        validos.flatMapValues(evento -> analisis.evaluarAlerta(evento).stream().toList())
                .peek((usuario, alerta) -> log.warn("ALERTA GENERADA | severidad={} | pedido={} | {}",
                        alerta.severidad(), alerta.pedidoId(), alerta.motivo()))
                .to(topics.alertas(), Produced.with(Serdes.String(), alertaSerde));

        // 3b. AGREGAR: total gastado por usuario en tiempo real (estado en un store local
        // respaldado por un topic changelog replicado)
        validos.groupByKey(Grouped.with(Serdes.String(), eventoSerde))
                .aggregate(TotalUsuario::inicial,
                        (usuario, evento, total) -> total.sumar(evento),
                        Materialized.<String, TotalUsuario, KeyValueStore<Bytes, byte[]>>as(STORE_TOTALES)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(totalSerde))
                .toStream()
                .peek((usuario, total) -> log.info("TOTAL ACUMULADO | usuario={} | total={} CLP | pedidos={}",
                        usuario, total.total(), total.cantidadPedidos()))
                .to(topics.totales(), Produced.with(Serdes.String(), totalSerde));

        return entrada;
    }

    /** Serde JSON sin headers de tipo: el tipo lo fija la topología, no el mensaje. */
    private static <T> JacksonJsonSerde<T> jsonSerde(Class<T> tipo) {
        return new JacksonJsonSerde<T>(tipo).noTypeInfo().ignoreTypeHeaders();
    }
}
