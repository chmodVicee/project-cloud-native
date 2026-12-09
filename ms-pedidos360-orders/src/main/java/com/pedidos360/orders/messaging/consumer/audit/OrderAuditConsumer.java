package com.pedidos360.orders.messaging.consumer.audit;

import com.pedidos360.orders.config.MessagingProperties;
import com.pedidos360.orders.event.OrderStatusEvent;
import com.pedidos360.orders.messaging.support.MessageRetryHandler;
import com.pedidos360.orders.messaging.support.NonRecoverableMessageException;
import com.pedidos360.orders.messaging.support.OrderEventReader;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Consumidor del dominio "auditoría": recibe solo los cambios de estado
 * ({@code order.status.*}) y registra la transición anterior → nueva. ACK manual:
 * <ul>
 *   <li>Éxito → ACK.</li>
 *   <li>JSON inválido o evento sin estado anterior → NACK sin requeue → DLQ.</li>
 *   <li>Cualquier otro error → reintento con espera; al agotar los intentos → DLQ.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderAuditConsumer {

    private final OrderEventReader eventReader;
    private final MessageRetryHandler retryHandler;
    private final MessagingProperties properties;

    @RabbitListener(id = "orders-audit", queues = "${messaging.rabbitmq.queues.audit.name}")
    public void onStatusChange(Message message, Channel channel) throws IOException {
        String queue = properties.queues().audit().name();
        try {
            audit(eventReader.read(message));
            channel.basicAck(message.getMessageProperties().getDeliveryTag(), false);
        } catch (NonRecoverableMessageException ex) {
            retryHandler.reject(message, channel, queue, ex);
        } catch (RuntimeException ex) {
            retryHandler.retryOrReject(message, channel, queue, ex);
        }
    }

    private void audit(OrderStatusEvent event) {
        if (event.isCreation()) {
            // Por el binding order.status.* nunca debería llegar una creación: es un evento mal enrutado.
            throw new NonRecoverableMessageException("Un cambio de estado debe incluir previousStatus");
        }
        log.info("[AUDITORIA] pedido={} usuario={} {} -> {} total={} evento={} fecha={}",
                event.orderId(), event.userEmail(), event.previousStatus(), event.newStatus(),
                event.total(), event.eventId(), event.occurredAt());
    }
}
