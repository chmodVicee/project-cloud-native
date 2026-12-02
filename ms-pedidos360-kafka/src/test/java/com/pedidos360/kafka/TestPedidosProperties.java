package com.pedidos360.kafka;

import com.pedidos360.kafka.config.PedidosKafkaProperties;

import java.math.BigDecimal;

/** Propiedades del pipeline con nombres de prueba para los tests unitarios. */
public final class TestPedidosProperties {

    private TestPedidosProperties() {
    }

    public static PedidosKafkaProperties create() {
        return new PedidosKafkaProperties(
                new PedidosKafkaProperties.Topics(3, 1, 2,
                        "test-eventos", "test-alertas", "test-totales", "test-carga"),
                new PedidosKafkaProperties.Reglas(new BigDecimal("1000"), new BigDecimal("200000"),
                        new BigDecimal("500000"), new BigDecimal("950")),
                new PedidosKafkaProperties.Alertas("test-alertas-group"),
                new PedidosKafkaProperties.Carga("test-carga-group", 0, 1));
    }
}
