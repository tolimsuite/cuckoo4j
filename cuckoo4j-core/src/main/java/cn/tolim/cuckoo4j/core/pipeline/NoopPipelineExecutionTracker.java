package cn.tolim.cuckoo4j.core.pipeline;

import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.util.List;
import java.util.UUID;

/**
 * Tracker that records nothing. Used when an application does not configure observability.
 */
public final class NoopPipelineExecutionTracker implements PipelineExecutionTracker {

    @Override
    public String start(GenerationPlan plan) {
        return UUID.randomUUID().toString();
    }

    @Override
    public void complete(String executionId) {
    }

    @Override
    public void fail(String executionId, Throwable failure) {
    }

    @Override
    public List<ActiveExecution> active() {
        return List.of();
    }
}