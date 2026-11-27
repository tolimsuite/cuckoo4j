package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.intent.MediaIntent;

import java.util.List;
import java.util.Objects;

/**
 * Capability matrix for an intent across all registered models of its modality.
 */
public record PlanningAssessment(MediaIntent intent, List<ModelAssessment> models) {

    public PlanningAssessment {
        Objects.requireNonNull(intent, "intent");
        models = models == null ? List.of() : List.copyOf(models);
        models.forEach(Objects::requireNonNull);
    }

    public boolean feasible() {
        return models.stream().anyMatch(ModelAssessment::feasible);
    }

    public List<ModelAssessment> feasibleModels() {
        return models.stream().filter(ModelAssessment::feasible).toList();
    }

    public List<ModelAssessment> exactModels() {
        return models.stream()
                .filter(model -> model.constraints().overall() == ConstraintState.EXACT)
                .toList();
    }
}