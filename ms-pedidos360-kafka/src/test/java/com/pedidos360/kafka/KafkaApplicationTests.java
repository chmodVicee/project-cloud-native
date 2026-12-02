package com.pedidos360.kafka;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Comprueba que el contexto del microservicio (productores, consumidores, pipeline y
 * endpoints) arranca. Sin broker: no se inician listeners ni el stream y no se crean topics.
 */
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.streams.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
class KafkaApplicationTests {

    @Test
    void contextLoads() {
    }
}
