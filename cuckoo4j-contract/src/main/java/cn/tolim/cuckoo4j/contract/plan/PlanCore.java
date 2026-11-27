package cn.tolim.cuckoo4j.contract.plan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Planning fields common to every modality.
 */
public record PlanCore(
        String planId,
        String intentId,
        String providerId,
        String modelId,
        ConstraintReport constraints,
        PromptPlan prompt,
        CostEstimate cost,
        List<Degradation> degradations,
        Map<String, String> attributes) {

    public PlanCore {
        Objects.requireNonNull(planId, "planId");
        Objects.requireNonNull(intentId, "intentId");
        Objects.requireNonNull(providerId, "providerId");
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(constraints, "constraints");
        Objects.requireNonNull(prompt, "prompt");
        Objects.requireNonNull(cost, "cost");
        if (planId.isBlank() || intentId.isBlank() || providerId.isBlank() || modelId.isBlank()) {
            throw new IllegalArgumentException("Plan identifiers must not be blank");
        }
        degradations = degradations == null ? List.of() : List.copyOf(degradations);
        attributes = attributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }
}