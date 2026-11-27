package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.Modality;

import java.time.Duration;
import java.util.List;

/**
 * Sealed root of executable generation plans.
 */
public sealed interface GenerationPlan
        permits VideoGenerationPlan, AudioGenerationPlan, ImageGenerationPlan, VectorGenerationPlan {

    PlanCore core();

    List<GenerationSegment> segments();

    List<PostProcessOperation> postProcessing();

    Modality modality();

    /**
     * Desired final duration. Non-media plans return {@link Duration#ZERO}.
     */
    Duration targetDuration();

    /**
     * Overall duration multiplier applied during post-processing.
     */
    double stretchFactor();

    default String planId() {
        return core().planId();
    }

    default String providerId() {
        return core().providerId();
    }

    default String modelId() {
        return core().modelId();
    }

    default CostEstimate cost() {
        return core().cost();
    }

    default List<Degradation> degradations() {
        return core().degradations();
    }

    default boolean hasLocalPostProcessing() {
        return !postProcessing().isEmpty()
                || segments().stream().anyMatch(GenerationSegment::needsRetiming);
    }
}