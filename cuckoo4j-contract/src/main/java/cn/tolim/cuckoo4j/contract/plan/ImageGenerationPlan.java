package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * An image plan. Each segment corresponds to one provider batch.
 */
public record ImageGenerationPlan(
        PlanCore core,
        List<GenerationSegment> segments,
        ImageFormat generatedFormat,
        ImageFormat targetFormat,
        List<Integer> batchSizes,
        List<PostProcessOperation> postProcessing) implements GenerationPlan {

    public ImageGenerationPlan {
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(segments, "segments");
        Objects.requireNonNull(generatedFormat, "generatedFormat");
        Objects.requireNonNull(targetFormat, "targetFormat");
        segments = List.copyOf(segments);
        batchSizes = batchSizes == null ? List.of() : List.copyOf(batchSizes);
        postProcessing = postProcessing == null ? List.of() : List.copyOf(postProcessing);
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("An image plan requires at least one batch");
        }
        if (batchSizes.size() != segments.size()) {
            throw new IllegalArgumentException("batchSizes must correspond one-to-one with segments");
        }
        if (batchSizes.stream().anyMatch(size -> size <= 0)) {
            throw new IllegalArgumentException("Batch sizes must be positive");
        }
    }

    @Override
    public Modality modality() {
        return Modality.IMAGE;
    }

    @Override
    public Duration targetDuration() {
        return Duration.ZERO;
    }

    @Override
    public double stretchFactor() {
        return 1.0;
    }
}