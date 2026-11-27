package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * A complete audio plan. Text may be split across segments; each segment is concatenated and
 * optionally time-stretched by local processing.
 */
public record AudioGenerationPlan(
        PlanCore core,
        List<GenerationSegment> segments,
        Duration targetDuration,
        Duration generatedDuration,
        double stretchFactor,
        AudioFormat generatedFormat,
        AudioFormat targetFormat,
        List<PostProcessOperation> postProcessing) implements GenerationPlan {

    public AudioGenerationPlan {
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(segments, "segments");
        Objects.requireNonNull(targetDuration, "targetDuration");
        Objects.requireNonNull(generatedDuration, "generatedDuration");
        Objects.requireNonNull(generatedFormat, "generatedFormat");
        Objects.requireNonNull(targetFormat, "targetFormat");
        segments = List.copyOf(segments);
        postProcessing = postProcessing == null ? List.of() : List.copyOf(postProcessing);
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("An audio plan requires at least one segment");
        }
        if (targetDuration.isNegative() || generatedDuration.isNegative()) {
            throw new IllegalArgumentException("Durations must not be negative");
        }
        if (stretchFactor <= 0 || !Double.isFinite(stretchFactor)) {
            throw new IllegalArgumentException("stretchFactor must be a positive finite number");
        }
    }

    @Override
    public Modality modality() {
        return Modality.AUDIO;
    }
}