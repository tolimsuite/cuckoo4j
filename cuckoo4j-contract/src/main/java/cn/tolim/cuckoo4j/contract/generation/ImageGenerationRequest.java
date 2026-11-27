package cn.tolim.cuckoo4j.contract.generation;

import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Normalized provider image request.
 */
public record ImageGenerationRequest(
        String modelId,
        String prompt,
        String negativePrompt,
        ImageFormat format,
        List<MediaReference> references,
        Map<String, String> providerOptions) {

    public ImageGenerationRequest {
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(format, "format");
        if (modelId.isBlank()) {
            throw new IllegalArgumentException("modelId must not be blank");
        }
        prompt = prompt == null ? "" : prompt;
        negativePrompt = negativePrompt == null ? "" : negativePrompt;
        references = references == null ? List.of() : List.copyOf(references);
        providerOptions = providerOptions == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(providerOptions));
    }
}