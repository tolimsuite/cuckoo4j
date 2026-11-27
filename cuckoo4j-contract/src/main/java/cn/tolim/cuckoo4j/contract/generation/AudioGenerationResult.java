package cn.tolim.cuckoo4j.contract.generation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Synchronous audio generation result.
 */
public record AudioGenerationResult(
        MediaArtifact audio,
        GenerationUsage usage,
        Map<String, String> metadata) {

    public AudioGenerationResult {
        Objects.requireNonNull(audio, "audio");
        usage = usage == null ? GenerationUsage.empty() : usage;
        metadata = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }
}