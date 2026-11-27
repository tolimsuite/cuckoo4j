package cn.tolim.cuckoo4j.contract.generation;

import cn.tolim.cuckoo4j.contract.Modality;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Normalized asynchronous generation task.
 */
public record GenerationTask(
        String taskId,
        String providerId,
        String modelId,
        Modality modality,
        Status status,
        List<MediaArtifact> artifacts,
        GenerationUsage usage,
        Optional<ProviderFailure> failure,
        Instant submittedAt,
        Instant updatedAt,
        Map<String, String> metadata) {

    public enum Status {
        PENDING,
        RUNNING,
        SUCCEEDED,
        FAILED,
        CANCELED,
        EXPIRED;

        public boolean terminal() {
            return this == SUCCEEDED || this == FAILED || this == CANCELED || this == EXPIRED;
        }
    }

    public GenerationTask {
        Objects.requireNonNull(taskId, "taskId");
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(modality, "modality");
        Objects.requireNonNull(status, "status");
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        usage = usage == null ? GenerationUsage.empty() : usage;
        failure = failure == null ? Optional.empty() : failure;
        submittedAt = submittedAt == null ? Instant.now() : submittedAt;
        updatedAt = updatedAt == null ? submittedAt : updatedAt;
        metadata = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
        if (taskId.isBlank()) {
            throw new IllegalArgumentException("taskId must not be blank");
        }
    }

    public static GenerationTask pending(
            String taskId, String providerId, String modelId, Modality modality) {
        return new GenerationTask(taskId, providerId, modelId, modality, Status.PENDING,
                List.of(), GenerationUsage.empty(), Optional.empty(), Instant.now(), Instant.now(), Map.of());
    }

    public static GenerationTask succeeded(
            String taskId, String providerId, String modelId, Modality modality,
            List<MediaArtifact> artifacts, GenerationUsage usage, Map<String, String> metadata) {
        return new GenerationTask(taskId, providerId, modelId, modality, Status.SUCCEEDED,
                artifacts, usage, Optional.empty(), Instant.now(), Instant.now(), metadata);
    }

    public static GenerationTask failed(
            String taskId, String providerId, String modelId, Modality modality,
            ProviderFailure failure) {
        return new GenerationTask(taskId, providerId, modelId, modality, Status.FAILED,
                List.of(), GenerationUsage.empty(), Optional.of(failure), Instant.now(), Instant.now(), Map.of());
    }

    public boolean succeeded() {
        return status == Status.SUCCEEDED;
    }
}