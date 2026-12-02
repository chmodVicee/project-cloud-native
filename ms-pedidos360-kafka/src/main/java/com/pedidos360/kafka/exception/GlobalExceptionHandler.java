package com.pedidos360.kafka.exception;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.KafkaException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.util.HashMap;
import java.util.Map;

/** Respuestas de error consistentes para la administración de topics y consumer groups. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(KafkaAdminException.class)
    public ResponseEntity<Map<String, String>> handleKafkaAdmin(KafkaAdminException ex) {
        if (ex.status().is5xxServerError()) {
            log.error("Operación administrativa de Kafka falló: {}", ex.getMessage(), ex);
        } else {
            log.warn("Operación administrativa de Kafka rechazada: {}", ex.getMessage());
        }
        return ResponseEntity.status(ex.status()).body(Map.of("error", ex.getMessage()));
    }

    /** Errores de validación del cuerpo JSON (@RequestBody). */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<Map<String, String>> handleValidation(BindException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(e -> errors.put(e.getField(), e.getDefaultMessage()));
        ex.getBindingResult().getGlobalErrors()
                .forEach(e -> errors.put(e.getObjectName(), e.getDefaultMessage()));
        return ResponseEntity.badRequest().body(errors);
    }

    /**
     * Errores de validación de @PathVariable / @RequestParam. Si el método también
     * valida un @RequestBody, Spring reporta aquí sus campos: se usa el nombre del campo.
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Map<String, String>> handleParameterValidation(HandlerMethodValidationException ex) {
        Map<String, String> errors = new HashMap<>();
        ex.getParameterValidationResults().forEach(result -> result.getResolvableErrors()
                .forEach(e -> errors.put(
                        e instanceof FieldError fieldError
                                ? fieldError.getField()
                                : result.getMethodParameter().getParameterName(),
                        e.getDefaultMessage())));
        return ResponseEntity.badRequest().body(errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "Cuerpo JSON inválido o con valores no permitidos"));
    }

    /** Fallo del cliente Kafka que no pasó por el servicio (ej. broker caído). */
    @ExceptionHandler(org.apache.kafka.common.KafkaException.class)
    public ResponseEntity<Map<String, String>> handleKafka(KafkaException ex) {
        log.error("Kafka no disponible: {}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Kafka no está disponible: " + ex.getMessage()));
    }
}
