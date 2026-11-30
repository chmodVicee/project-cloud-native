package com.pedidos360.kafka.service;

import com.pedidos360.kafka.dto.AlertaPedido;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Lógica de negocio al recibir una alerta (separada del consumidor Kafka). Por ahora
 * notifica en el log; aquí se integraría un correo o un aviso al panel de admin.
 */
@Slf4j
@Service
public class NotificacionAlertaService {

    public void notificar(AlertaPedido alerta) {
        log.warn("NOTIFICACION ADMIN | severidad={} | pedido={} | usuario={} | monto={} CLP | {}",
                alerta.severidad(), alerta.pedidoId(), alerta.usuario(), alerta.monto(), alerta.motivo());
    }
}
