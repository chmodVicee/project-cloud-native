package com.pedidos360.kafka.controller;

import com.pedidos360.kafka.dto.ConsumerGroupDetail;
import com.pedidos360.kafka.dto.ConsumerGroupNames;
import com.pedidos360.kafka.dto.ConsumerGroupSummary;
import com.pedidos360.kafka.dto.ResetOffsetsRequest;
import com.pedidos360.kafka.service.KafkaConsumerGroupAdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Administración de consumer groups de Kafka.
 *
 * <pre>
 * GET    /api/kafka/consumer-groups                         listar con estado y miembros
 * GET    /api/kafka/consumer-groups/{groupId}               consumidores, asignación y lag por partición
 * POST   /api/kafka/consumer-groups/{groupId}/reset-offsets mover offsets a EARLIEST o LATEST
 * DELETE /api/kafka/consumer-groups/{groupId}               eliminar (sin consumidores conectados)
 * </pre>
 */
@RestController
@RequestMapping("/api/kafka/consumer-groups")
@RequiredArgsConstructor
public class KafkaConsumerGroupsController {

    private final KafkaConsumerGroupAdminService consumerGroupAdminService;

    @GetMapping
    public List<ConsumerGroupSummary> list() {
        return consumerGroupAdminService.list();
    }

    @GetMapping("/{groupId}")
    public ConsumerGroupDetail get(@PathVariable
                                   @Pattern(regexp = ConsumerGroupNames.PATTERN, message = ConsumerGroupNames.MESSAGE)
                                   String groupId) {
        return consumerGroupAdminService.get(groupId);
    }

    @PostMapping("/{groupId}/reset-offsets")
    public ConsumerGroupDetail resetOffsets(@PathVariable
                                            @Pattern(regexp = ConsumerGroupNames.PATTERN, message = ConsumerGroupNames.MESSAGE)
                                            String groupId,
                                            @Valid @RequestBody ResetOffsetsRequest request) {
        return consumerGroupAdminService.resetOffsets(groupId, request);
    }

    @DeleteMapping("/{groupId}")
    public ResponseEntity<Void> delete(@PathVariable
                                       @Pattern(regexp = ConsumerGroupNames.PATTERN, message = ConsumerGroupNames.MESSAGE)
                                       String groupId) {
        consumerGroupAdminService.delete(groupId);
        return ResponseEntity.noContent().build();
    }
}
