package cn.tolim.cuckoo4j.contract.generation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Synchronous image generation result.
 */
public record ImageGenerationResult(
        List<MediaArtifact> images,
        GenerationUsage usage,
        Map<String, String> metadata) {

    public ImageGenerationResult {
        Objects.requireNonNull(images, "images");
        images = List.copyOf(images);
        usage = usage == null ? GenerationUsage.empty() : usage;
        metadata = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }
}