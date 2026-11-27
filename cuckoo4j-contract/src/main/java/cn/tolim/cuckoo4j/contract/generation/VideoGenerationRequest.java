package cn.tolim.cuckoo4j.contract.generation;

import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Normalized provider video request.
 */
public record VideoGenerationRequest(
        String modelId,
        String prompt,
        String negativePrompt,
        Duration duration,
        VideoFormat format,
        List<MediaReference> references,
        Map<String, String> providerOptions) {

    public VideoGenerationRequest {
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(format, "format");
        if (modelId.isBlank()) {
            throw new IllegalArgumentException("modelId must not be blank");
        }
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("duration must be positive");
        }
        prompt = prompt == null ? "" : prompt;
        negativePrompt = negativePrompt == null ? "" : negativePrompt;
        references = references == null ? List.of() : List.copyOf(references);
        providerOptions = providerOptions == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(providerOptions));
    }
}