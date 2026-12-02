package com.pedidos360.kafka.exception;

import org.springframework.http.HttpStatus;

/**
 * Error de una operación administrativa contra Kafka. Lleva el {@link HttpStatus}
 * que corresponde para que el {@link GlobalExceptionHandler} no tenga que adivinar
 * si el fallo fue de validación, de un topic inexistente o del broker.
 */
public class KafkaAdminException extends RuntimeException {

    private final HttpStatus status;

    public KafkaAdminException(HttpStatus status, String message) {
        this(status, message, null);
    }

    public KafkaAdminException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
