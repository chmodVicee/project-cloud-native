package com.pedidos360.kafka.controller;

import com.pedidos360.kafka.producer.CargaPedidosProducer;
import com.pedidos360.kafka.producer.CargaPedidosProducer.ResultadoCarga;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Guía 3.3.2 - Prueba de carga: {@code GET /api/kafka/carga/start?count=100000}. */
@RestController
@RequestMapping("/api/kafka/carga")
@RequiredArgsConstructor
public class CargaController {

    private final CargaPedidosProducer producer;

    @GetMapping("/start")
    public String iniciar(@RequestParam(defaultValue = "10000") @Min(1) @Max(1_000_000) int count) {
        ResultadoCarga resultado = producer.generar(count);
        return String.format("Carga completada: %d mensajes enviados en %d ms. Throughput: %.2f msg/sec",
                resultado.mensajes(), resultado.duracionMs(), resultado.throughput());
    }
}
