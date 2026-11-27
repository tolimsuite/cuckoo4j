package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.intent.MediaIntent;

import java.util.List;

/**
 * Developer-facing strategy for choosing one feasible plan among several.
 */
@FunctionalInterface
public interface ModelSelector {

    /**
     * @param intent        original intent, including developer attributes
     * @param feasiblePlans plans built for every feasible model; never empty
     * @return one of the supplied plans
     */
    GenerationPlan select(MediaIntent intent, List<GenerationPlan> feasiblePlans);
}
