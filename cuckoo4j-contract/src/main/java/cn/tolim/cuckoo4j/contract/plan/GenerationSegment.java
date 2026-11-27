package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.intent.MediaReference;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One provider call in a plan. Image and vector plans use zero durations; video and audio plans
 * carry the exact generated and output portions.
 *
 * @param index                 zero-based segment index
 * @param label                 human-readable label such as {@code part 1/2}
 * @param prompt                prompt or text fragment for this call
 * @param requestedDuration     desired output duration of this segment after local processing
 * @param generatedDuration     duration requested from the provider
 * @param stretchFactor         output duration divided by generated duration
 * @param references            references to attach to this segment
 * @param providerParameters    extra provider-specific parameters
 */
public record GenerationSegment(
        int index,
        String label,
        String prompt,
        Duration requestedDuration,
        Duration generatedDuration,
        double stretchFactor,
        List<MediaReference> references,
        Map<String, String> providerParameters) {

    public GenerationSegment {
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative");
        }
        label = label == null || label.isBlank() ? "segment-" + index : label;
        prompt = prompt == null ? "" : prompt;
        Objects.requireNonNull(requestedDuration, "requestedDuration");
        Objects.requireNonNull(generatedDuration, "generatedDuration");
        if (requestedDuration.isNegative() || generatedDuration.isNegative()) {
            throw new IllegalArgumentException("Segment durations must not be negative");
        }
        if (stretchFactor <= 0 || !Double.isFinite(stretchFactor)) {
            throw new IllegalArgumentException("stretchFactor must be a positive finite number");
        }
        references = references == null ? List.of() : List.copyOf(references);
        providerParameters = providerParameters == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(providerParameters));
    }

    public boolean needsRetiming() {
        return Math.abs(stretchFactor - 1.0) > 1e-6;
    }

    public boolean hasDuration() {
        return !generatedDuration.isZero();
    }
}