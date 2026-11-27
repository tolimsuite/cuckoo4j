package cn.tolim.cuckoo4j.contract.generation;

import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Normalized embedding request.
 */
public record EmbeddingRequest(
        String modelId,
        List<String> texts,
        int dimensions,
        DistanceMetric metric,
        boolean query,
        Map<String, String> providerOptions) {

    public EmbeddingRequest {
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(texts, "texts");
        Objects.requireNonNull(metric, "metric");
        if (modelId.isBlank()) {
            throw new IllegalArgumentException("modelId must not be blank");
        }
        texts = List.copyOf(texts);
        if (texts.isEmpty() || texts.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("texts must be non-empty and non-blank");
        }
        if (dimensions <= 0) {
            throw new IllegalArgumentException("dimensions must be positive");
        }
        providerOptions = providerOptions == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(providerOptions));
    }
}