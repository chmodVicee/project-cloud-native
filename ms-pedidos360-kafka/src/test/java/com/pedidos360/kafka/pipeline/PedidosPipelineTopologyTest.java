package com.pedidos360.kafka.pipeline;

import com.pedidos360.kafka.TestPedidosProperties;
import com.pedidos360.kafka.config.PedidosKafkaProperties;
import com.pedidos360.kafka.dto.AlertaPedido;
import com.pedidos360.kafka.dto.AlertaPedido.Severidad;
import com.pedidos360.kafka.dto.PedidoEvento;
import com.pedidos360.kafka.dto.TotalUsuario;
import com.pedidos360.kafka.service.PedidoAnalisisService;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.errors.LogAndContinueExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.serializer.JacksonJsonSerde;

import java.math.BigDecimal;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Pipeline completo sin broker: TopologyTestDriver ejecuta la topología en memoria. */
class PedidosPipelineTopologyTest {

    private final PedidosKafkaProperties properties = TestPedidosProperties.create();
    private TopologyTestDriver driver;
    private TestInputTopic<String, PedidoEvento> eventos;
    private TestInputTopic<String, String> eventosCrudos;
    private TestOutputTopic<String, AlertaPedido> alertas;
    private TestOutputTopic<String, TotalUsuario> totales;

    @BeforeEach
    void setUp() {
        StreamsBuilder builder = new StreamsBuilder();
        new PedidosPipelineTopology(properties, new PedidoAnalisisService(properties)).pedidosPipeline(builder);

        Properties config = new Properties();
        config.put(StreamsConfig.APPLICATION_ID_CONFIG, "pipeline-test");
        config.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        config.put(StreamsConfig.DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueExceptionHandler.class);
        driver = new TopologyTestDriver(builder.build(), config);

        PedidosKafkaProperties.Topics topics = properties.topics();
        eventos = driver.createInputTopic(topics.eventos(), new StringSerializer(),
                new JacksonJsonSerde<>(PedidoEvento.class).noTypeInfo().serializer());
        eventosCrudos = driver.createInputTopic(topics.eventos(), new StringSerializer(), new StringSerializer());
        alertas = driver.createOutputTopic(topics.alertas(), new StringDeserializer(),
                new JacksonJsonSerde<>(AlertaPedido.class).ignoreTypeHeaders().deserializer());
        totales = driver.createOutputTopic(topics.totales(), new StringDeserializer(),
                new JacksonJsonSerde<>(TotalUsuario.class).ignoreTypeHeaders().deserializer());
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    @Test
    void pedidoNormalSumaAlTotalSinGenerarAlerta() {
        eventos.pipeInput("juan", pedido("P-1", "juan", "50000"));

        assertThat(alertas.isEmpty()).isTrue();
        TotalUsuario total = totales.readValue();
        assertThat(total.usuario()).isEqualTo("juan");
        assertThat(total.total()).isEqualByComparingTo("50000");
        assertThat(total.cantidadPedidos()).isEqualTo(1);
    }

    @Test
    void pedidoBajoElMinimoSeFiltra() {
        eventos.pipeInput("juan", pedido("P-1", "juan", "500"));

        assertThat(alertas.isEmpty()).isTrue();
        assertThat(totales.isEmpty()).isTrue();
    }

    @Test
    void pedidoAltoGeneraAlertaConLaKeyDelUsuario() {
        eventos.pipeInput("ana", pedido("P-9", "ana", "750000"));

        var alerta = alertas.readKeyValue();
        assertThat(alerta.key).isEqualTo("ana");
        assertThat(alerta.value.pedidoId()).isEqualTo("P-9");
        assertThat(alerta.value.severidad()).isEqualTo(Severidad.ALTA);
    }

    @Test
    void acumulaElTotalPorUsuario() {
        eventos.pipeInput("juan", pedido("P-1", "juan", "10000"));
        eventos.pipeInput("ana", pedido("P-2", "ana", "5000"));
        eventos.pipeInput("juan", pedido("P-3", "juan", "2500"));

        var ultimos = totales.readKeyValuesToMap();
        assertThat(ultimos.get("juan").total()).isEqualByComparingTo("12500");
        assertThat(ultimos.get("juan").cantidadPedidos()).isEqualTo(2);
        assertThat(ultimos.get("ana").total()).isEqualByComparingTo("5000");
    }

    @Test
    void unJsonCorruptoNoDetieneElPipeline() {
        eventosCrudos.pipeInput("juan", "{esto no es json");
        eventos.pipeInput("juan", pedido("P-2", "juan", "300000"));

        assertThat(alertas.readValue().severidad()).isEqualTo(Severidad.MEDIA);
    }

    private static PedidoEvento pedido(String id, String usuario, String monto) {
        return new PedidoEvento(id, usuario, new BigDecimal(monto), "web", 1L, null);
    }
}
