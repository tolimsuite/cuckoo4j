package cn.tolim.cuckoo4j.contract.pipeline;

import cn.tolim.cuckoo4j.contract.generation.EmbeddingVector;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.util.List;
import java.util.Objects;

/**
 * Result of executing a plan.
 */
public record PipelineResult(
        GenerationPlan plan,
        List<MediaArtifact> artifacts,
        List<EmbeddingVector> vectors,
        GenerationUsage usage,
        List<String> providerTaskIds) {

    public PipelineResult {
        Objects.requireNonNull(plan, "plan");
        artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        vectors = vectors == null ? List.of() : List.copyOf(vectors);
        usage = usage == null ? GenerationUsage.empty() : usage;
        providerTaskIds = providerTaskIds == null ? List.of() : List.copyOf(providerTaskIds);
    }

    public CostEstimate cost() {
        return plan.core().cost();
    }

    public List<Degradation> degradations() {
        return plan.degradations();
    }
}