package com.pedidos360.kafka.producer;

import com.pedidos360.kafka.TestPedidosProperties;
import com.pedidos360.kafka.dto.PedidoEvento;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PedidoEventoProducerTest {

    private KafkaTemplate<String, PedidoEvento> kafkaTemplate;
    private PedidoEventoProducer producer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), any())).thenReturn(new CompletableFuture<>());
        producer = new PedidoEventoProducer(kafkaTemplate, TestPedidosProperties.create());
    }

    @Test
    void publicaEnElTopicDeEventosConElUsuarioComoKey() {
        PedidoEvento evento = new PedidoEvento("P-1", "juan", new BigDecimal("5000"), "web", 123L, null);

        producer.publicar(evento);

        verify(kafkaTemplate).send("test-eventos", "juan", evento);
    }

    @Test
    void completaElTimestampSiNoViene() {
        producer.publicar(new PedidoEvento("P-1", "juan", new BigDecimal("5000"), "web", null, null));

        ArgumentCaptor<PedidoEvento> enviado = ArgumentCaptor.forClass(PedidoEvento.class);
        verify(kafkaTemplate).send(eq("test-eventos"), eq("juan"), enviado.capture());
        assertThat(enviado.getValue().timestamp()).isNotNull();
    }
}
