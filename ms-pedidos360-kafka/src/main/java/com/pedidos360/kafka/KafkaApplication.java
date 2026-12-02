package com.pedidos360.kafka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Microservicio Kafka de Pedidos360: productor REST y consumidor (actividad 3.2.1),
 * pipeline de pedidos con Kafka Streams (guía 3.2.2) y tuning/pruebas de carga
 * (guía 3.3.2). Es independiente de la mensajería RabbitMQ/Pub-Sub de orders.
 */
@SpringBootApplication
public class KafkaApplication {

    public static void main(String[] args) {
        SpringApplication.run(KafkaApplication.class, args);
    }
}
