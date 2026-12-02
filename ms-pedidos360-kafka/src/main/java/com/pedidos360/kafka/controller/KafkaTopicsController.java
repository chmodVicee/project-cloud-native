package com.pedidos360.kafka.controller;

import com.pedidos360.kafka.dto.CreateTopicRequest;
import com.pedidos360.kafka.dto.TopicDetail;
import com.pedidos360.kafka.dto.TopicNames;
import com.pedidos360.kafka.dto.TopicSummary;
import com.pedidos360.kafka.dto.UpdateTopicRequest;
import com.pedidos360.kafka.service.KafkaTopicAdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * Administración de topics de Kafka.
 *
 * <pre>
 * GET    /api/kafka/topics           listar (includeInternal=false por defecto)
 * GET    /api/kafka/topics/{name}    detalle con particiones y configuración
 * POST   /api/kafka/topics           crear
 * PATCH  /api/kafka/topics/{name}    aumentar particiones y/o cambiar configuración
 * DELETE /api/kafka/topics/{name}    eliminar
 * </pre>
 */
@RestController
@RequestMapping("/api/kafka/topics")
@RequiredArgsConstructor
public class KafkaTopicsController {

    private final KafkaTopicAdminService kafkaTopicAdminService;

    @GetMapping
    public List<TopicSummary> list(
            @RequestParam(defaultValue = "false") boolean includeInternal) {
        return kafkaTopicAdminService.list(includeInternal);
    }

    @GetMapping("/{name}")
    public TopicDetail get(@PathVariable
                           @Pattern(regexp = TopicNames.PATTERN, message = TopicNames.MESSAGE)
                           String name) {
        return kafkaTopicAdminService.get(name);
    }

    @PostMapping
    public ResponseEntity<TopicDetail> create(@Valid @RequestBody CreateTopicRequest request) {
        TopicDetail created = kafkaTopicAdminService.create(request);
        return ResponseEntity.created(URI.create("/api/kafka/topics/" + created.name())).body(created);
    }

    @PatchMapping("/{name}")
    public TopicDetail update(@PathVariable
                              @Pattern(regexp = TopicNames.PATTERN, message = TopicNames.MESSAGE)
                              String name,
                              @Valid @RequestBody UpdateTopicRequest request) {
        return kafkaTopicAdminService.update(name, request);
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable
                                       @Pattern(regexp = TopicNames.PATTERN, message = TopicNames.MESSAGE)
                                       String name) {
        kafkaTopicAdminService.delete(name);
        return ResponseEntity.noContent().build();
    }
}
