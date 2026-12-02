package com.pedidos360.kafka.dto;

import java.math.BigDecimal;

/**
 * Agregación en tiempo real del pipeline: total gastado y cantidad de pedidos por
 * usuario. Se publica en {@code pedidos-totales-usuario} (topic compactado: Kafka
 * conserva solo el último total de cada usuario).
 */
public record TotalUsuario(String usuario, BigDecimal total, long cantidadPedidos) {

    public static TotalUsuario inicial() {
        return new TotalUsuario(null, BigDecimal.ZERO, 0);
    }

    public TotalUsuario sumar(PedidoEvento evento) {
        return new TotalUsuario(evento.usuario(), total.add(evento.monto()), cantidadPedidos + 1);
    }
}
