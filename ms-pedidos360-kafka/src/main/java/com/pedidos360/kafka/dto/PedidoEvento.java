package com.pedidos360.kafka.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/**
 * Evento de entrada del pipeline: un pedido registrado en Pedidos360. Viaja como
 * JSON por el topic {@code pedidos-eventos} con el usuario como key, para que todos
 * los pedidos de un mismo usuario caigan en la misma partición (orden garantizado).
 *
 * @param canal     origen del pedido: "web", "app" o "tienda"
 * @param timestamp epoch millis; si no viene, lo completa el productor
 * @param montoUsd  lo completa el paso de enriquecimiento del pipeline
 */
public record PedidoEvento(
        @NotBlank String pedidoId,
        @NotBlank String usuario,
        @NotNull @Positive BigDecimal monto,
        @NotBlank String canal,
        Long timestamp,
        BigDecimal montoUsd
) {

    public PedidoEvento conTimestamp(long nuevoTimestamp) {
        return new PedidoEvento(pedidoId, usuario, monto, canal, nuevoTimestamp, montoUsd);
    }

    public PedidoEvento conMontoUsd(BigDecimal nuevoMontoUsd) {
        return new PedidoEvento(pedidoId, usuario, monto, canal, timestamp, nuevoMontoUsd);
    }
}
