package com.pedidos360.kafka.service;

import com.pedidos360.kafka.TestPedidosProperties;
import com.pedidos360.kafka.dto.AlertaPedido;
import com.pedidos360.kafka.dto.AlertaPedido.Severidad;
import com.pedidos360.kafka.dto.PedidoEvento;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PedidoAnalisisServiceTest {

    private final PedidoAnalisisService analisis = new PedidoAnalisisService(TestPedidosProperties.create());

    @Test
    void descartaPedidosBajoElMontoMinimoOIncompletos() {
        assertThat(analisis.esProcesable(pedido("999"))).isFalse();
        assertThat(analisis.esProcesable(new PedidoEvento("P-1", null, new BigDecimal("5000"), "web", 1L, null)))
                .isFalse();
        assertThat(analisis.esProcesable(null)).isFalse();
        assertThat(analisis.esProcesable(pedido("1000"))).isTrue();
    }

    @Test
    void enriqueceConElMontoEnUsd() {
        assertThat(analisis.enriquecer(pedido("95000")).montoUsd()).isEqualByComparingTo("100.00");
    }

    @Test
    void noGeneraAlertaBajoElUmbralMedio() {
        assertThat(analisis.evaluarAlerta(pedido("200000"))).isEmpty();
    }

    @Test
    void generaAlertaMediaYAltaSegunElMonto() {
        assertThat(analisis.evaluarAlerta(pedido("300000")))
                .get().extracting(AlertaPedido::severidad).isEqualTo(Severidad.MEDIA);

        AlertaPedido alta = analisis.evaluarAlerta(pedido("600000")).orElseThrow();
        assertThat(alta.severidad()).isEqualTo(Severidad.ALTA);
        assertThat(alta.pedidoId()).isEqualTo("P-1");
        assertThat(alta.motivo()).contains("web");
    }

    private static PedidoEvento pedido(String monto) {
        return new PedidoEvento("P-1", "juan", new BigDecimal(monto), "web", 1L, null);
    }
}
