package com.pedidos360.kafka.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * Configuración del pipeline de pedidos (guía 3.2.2) y de la prueba de carga
 * (guía 3.3.2), prefijo {@code pedidos} en application.yaml.
 */
@Validated
@ConfigurationProperties(prefix = "pedidos")
public record PedidosKafkaProperties(@Valid @NotNull Topics topics,
                                     @Valid @NotNull Reglas reglas,
                                     @Valid @NotNull Alertas alertas,
                                     @Valid @NotNull Carga carga) {

    /** Nombres de los topics y su particionado/replicación. */
    public record Topics(@Min(1) int particiones,
                         @Min(1) int replicas,
                         @Min(1) int minInsyncReplicas,
                         @NotBlank String eventos,
                         @NotBlank String alertas,
                         @NotBlank String totales,
                         @NotBlank String carga) {

        /** min.insync.replicas nunca puede superar las réplicas (ej. un solo broker en tests). */
        public int minInsyncEfectivo() {
            return Math.min(minInsyncReplicas, replicas);
        }
    }

    /** Reglas de negocio del pipeline (montos en CLP). */
    public record Reglas(@NotNull @Positive BigDecimal montoMinimo,
                         @NotNull @Positive BigDecimal umbralAlertaMedia,
                         @NotNull @Positive BigDecimal umbralAlertaAlta,
                         @NotNull @Positive BigDecimal tipoCambioUsd) {
    }

    /** Consumidor de alertas generadas por el pipeline. */
    public record Alertas(@NotBlank String groupId) {
    }

    /** Consumidor lento de la prueba de carga. */
    public record Carga(@NotBlank String groupId,
                        @Min(0) long retardoMs,
                        @Min(1) int concurrencia) {
    }
}
