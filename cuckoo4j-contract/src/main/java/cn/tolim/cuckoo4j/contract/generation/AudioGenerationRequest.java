package cn.tolim.cuckoo4j.contract.generation;

import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Normalized provider speech/audio request.
 */
public record AudioGenerationRequest(
        String modelId,
        String text,
        Duration targetDuration,
        AudioFormat format,
        List<MediaReference> references,
        Map<String, String> providerOptions) {

    public AudioGenerationRequest {
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(targetDuration, "targetDuration");
        Objects.requireNonNull(format, "format");
        if (modelId.isBlank()) {
            throw new IllegalArgumentException("modelId must not be blank");
        }
        text = text == null ? "" : text;
        if (text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        if (targetDuration.isZero() || targetDuration.isNegative()) {
            throw new IllegalArgumentException("targetDuration must be positive");
        }
        references = references == null ? List.of() : List.copyOf(references);
        providerOptions = providerOptions == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(providerOptions));
    }
}