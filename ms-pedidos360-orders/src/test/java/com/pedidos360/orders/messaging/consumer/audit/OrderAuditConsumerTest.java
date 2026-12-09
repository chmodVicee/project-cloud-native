package com.pedidos360.orders.messaging.consumer.audit;

import com.pedidos360.orders.messaging.TestMessagingProperties;
import com.pedidos360.orders.messaging.support.MessageRetryHandler;
import com.pedidos360.orders.messaging.support.NonRecoverableMessageException;
import com.pedidos360.orders.messaging.support.OrderEventReader;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class OrderAuditConsumerTest {

    private static final long TAG = 7L;
    private static final String STATUS_CHANGE = """
            {"eventId":"e-1","orderId":10,"userEmail":"cliente@test.cl","previousStatus":"RECIBIDO",
             "newStatus":"CONFIRMADO","total":1500,"occurredAt":"2026-10-28T12:00:00-03:00"}
            """;
    private static final String CREATION = """
            {"eventId":"e-2","orderId":11,"userEmail":"cliente@test.cl","newStatus":"RECIBIDO",
             "total":1500,"occurredAt":"2026-10-28T12:00:00-03:00"}
            """;

    private MessageRetryHandler retryHandler;
    private Channel channel;
    private OrderAuditConsumer consumer;

    @BeforeEach
    void setUp() {
        retryHandler = mock(MessageRetryHandler.class);
        channel = mock(Channel.class);
        consumer = new OrderAuditConsumer(new OrderEventReader(JsonMapper.builder().build()),
                retryHandler, TestMessagingProperties.create());
    }

    @Test
    void registraElCambioDeEstadoYHaceAck() throws Exception {
        consumer.onStatusChange(message(STATUS_CHANGE), channel);

        verify(channel).basicAck(TAG, false);
        verifyNoInteractions(retryHandler);
    }

    @Test
    void eventoSinEstadoAnteriorSeRechazaHaciaLaDlq() throws Exception {
        Message message = message(CREATION);

        consumer.onStatusChange(message, channel);

        verify(retryHandler).reject(eq(message), eq(channel), eq("test.audit"),
                any(NonRecoverableMessageException.class));
        verify(channel, never()).basicAck(TAG, false);
    }

    @Test
    void jsonInvalidoSeRechazaHaciaLaDlq() throws Exception {
        Message message = message("{roto");

        consumer.onStatusChange(message, channel);

        verify(retryHandler).reject(eq(message), eq(channel), eq("test.audit"),
                any(NonRecoverableMessageException.class));
    }

    private static Message message(String body) {
        MessageProperties props = new MessageProperties();
        props.setDeliveryTag(TAG);
        return new Message(body.getBytes(StandardCharsets.UTF_8), props);
    }
}
