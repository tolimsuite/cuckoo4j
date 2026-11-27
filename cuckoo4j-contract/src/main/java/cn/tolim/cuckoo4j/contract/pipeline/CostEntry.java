package cn.tolim.cuckoo4j.contract.pipeline;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;

import java.time.Instant;
import java.util.Objects;

/**
 * One ledger entry for a planned or executed request.
 */
public record CostEntry(
        Instant occurredAt,
        String planId,
        String providerId,
        String modelId,
        Modality modality,
        CostEstimate estimate) {

    public CostEntry {
        occurredAt = occurredAt == null ? Instant.now() : occurredAt;
        Objects.requireNonNull(planId, "planId");
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(modality, "modality");
        Objects.requireNonNull(estimate, "estimate");
    }
}