package com.pedidos360.kafka.service;

import com.pedidos360.kafka.config.PedidosKafkaProperties;
import com.pedidos360.kafka.dto.AlertaPedido;
import com.pedidos360.kafka.dto.AlertaPedido.Severidad;
import com.pedidos360.kafka.dto.PedidoEvento;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * Reglas de negocio del pipeline (filtro, enriquecimiento y detección), separadas de
 * la topología de Kafka Streams para poder probarlas sin broker.
 */
@Service
public class PedidoAnalisisService {

    private final PedidosKafkaProperties.Reglas reglas;

    public PedidoAnalisisService(PedidosKafkaProperties properties) {
        this.reglas = properties.reglas();
    }

    /** Filtro: descarta eventos incompletos y pedidos bajo el monto mínimo. */
    public boolean esProcesable(PedidoEvento evento) {
        return evento != null
                && evento.usuario() != null
                && evento.monto() != null
                && evento.monto().compareTo(reglas.montoMinimo()) >= 0;
    }

    /** Enriquecimiento: agrega el monto convertido a USD (tipo de cambio simulado). */
    public PedidoEvento enriquecer(PedidoEvento evento) {
        BigDecimal montoUsd = evento.monto().divide(reglas.tipoCambioUsd(), 2, RoundingMode.HALF_UP);
        return evento.conMontoUsd(montoUsd);
    }

    /** Detección: pedidos sobre los umbrales generan una alerta MEDIA o ALTA. */
    public Optional<AlertaPedido> evaluarAlerta(PedidoEvento evento) {
        Severidad severidad;
        if (evento.monto().compareTo(reglas.umbralAlertaAlta()) > 0) {
            severidad = Severidad.ALTA;
        } else if (evento.monto().compareTo(reglas.umbralAlertaMedia()) > 0) {
            severidad = Severidad.MEDIA;
        } else {
            return Optional.empty();
        }
        String motivo = "Pedido inusualmente alto en canal " + evento.canal();
        return Optional.of(new AlertaPedido(evento.pedidoId(), evento.usuario(), evento.monto(),
                motivo, severidad, evento.timestamp()));
    }
}
