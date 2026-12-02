package com.pedidos360.catalog.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Cuerpo de {@code PATCH /api/catalog/products/{id}/stock}.
 * Un delta negativo descuenta stock; uno positivo lo repone.
 */
@Data
public class StockChangeRequest {

    @NotNull(message = "El delta es obligatorio")
    private Integer delta;
}
