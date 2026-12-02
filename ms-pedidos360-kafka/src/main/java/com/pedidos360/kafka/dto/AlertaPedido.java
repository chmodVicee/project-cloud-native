package com.pedidos360.kafka.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** Evento de salida del pipeline: un pedido sospechoso, publicado en {@code pedidos-alertas}. */
public record AlertaPedido(
        @NotBlank String pedidoId,
        @NotBlank String usuario,
        @NotNull BigDecimal monto,
        String motivo,
        @NotNull Severidad severidad,
        Long timestamp
) {

    public enum Severidad { MEDIA, ALTA }
}
