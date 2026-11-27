package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * An embedding plan. Each segment corresponds to one provider batch over {@link #texts()}.
 */
public record VectorGenerationPlan(
        PlanCore core,
        List<GenerationSegment> segments,
        List<String> texts,
        int dimensions,
        DistanceMetric metric,
        boolean query,
        List<Integer> batchSizes) implements GenerationPlan {

    public VectorGenerationPlan {
        Objects.requireNonNull(core, "core");
        Objects.requireNonNull(segments, "segments");
        Objects.requireNonNull(texts, "texts");
        Objects.requireNonNull(metric, "metric");
        segments = List.copyOf(segments);
        texts = List.copyOf(texts);
        batchSizes = batchSizes == null ? List.of() : List.copyOf(batchSizes);
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("A vector plan requires at least one batch");
        }
        if (batchSizes.size() != segments.size()) {
            throw new IllegalArgumentException("batchSizes must correspond one-to-one with segments");
        }
        if (texts.isEmpty() || dimensions <= 0) {
            throw new IllegalArgumentException("Vector plans require texts and a positive dimension");
        }
    }

    @Override
    public Modality modality() {
        return Modality.VECTOR;
    }

    @Override
    public List<PostProcessOperation> postProcessing() {
        return List.of();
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