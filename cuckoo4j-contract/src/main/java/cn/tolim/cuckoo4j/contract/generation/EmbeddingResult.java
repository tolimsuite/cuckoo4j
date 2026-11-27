package cn.tolim.cuckoo4j.contract.generation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Synchronous embedding result.
 */
public record EmbeddingResult(
        List<EmbeddingVector> vectors,
        GenerationUsage usage,
        Map<String, String> metadata) {

    public EmbeddingResult {
        Objects.requireNonNull(vectors, "vectors");
        vectors = List.copyOf(vectors);
        usage = usage == null ? GenerationUsage.empty() : usage;
        metadata = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }
}