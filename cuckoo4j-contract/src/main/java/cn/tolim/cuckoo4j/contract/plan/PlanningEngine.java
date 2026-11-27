package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;

/**
 * Turns intents into deterministic, inspectable plans.
 */
public interface PlanningEngine {

    /**
     * Plans the cheapest feasible model under the intent's compression policy.
     *
     * @param intent user intent
     * @return an executable plan
     * @throws cn.tolim.cuckoo4j.contract.error.NoCapableModelException when no model can comply
     */
    GenerationPlan plan(MediaIntent intent);

    /**
     * Evaluates every registered model for the intent without choosing one.
     *
     * @param intent user intent
     * @return the capability matrix
     */
    PlanningAssessment assess(MediaIntent intent);

    CapabilityRegistry capabilities();
}