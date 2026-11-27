package cn.tolim.cuckoo4j.contract.pipeline;

import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

/**
 * End-to-end plan-and-generate facade.
 */
public interface GenerationPipeline {

    GenerationPlan plan(MediaIntent intent);

    PipelineResult execute(MediaIntent intent);

    PipelineResult execute(GenerationPlan plan);

    CostReport costReport();
}