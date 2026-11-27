package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;

import java.util.Objects;

/**
 * Feasibility assessment of one model for one intent.
 */
public record ModelAssessment(
        ModelCapabilities model,
        ConstraintReport constraints,
        CostEstimate estimate) {

    public ModelAssessment {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(constraints, "constraints");
        Objects.requireNonNull(estimate, "estimate");
    }

    public boolean feasible() {
        return constraints.supported();
    }
}