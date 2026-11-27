package cn.tolim.cuckoo4j.core.pipeline;

import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory tracker suitable for a single application instance.
 */
public final class InMemoryPipelineExecutionTracker implements PipelineExecutionTracker {

    private final ConcurrentHashMap<String, ActiveExecution> running = new ConcurrentHashMap<>();

    @Override
    public String start(GenerationPlan plan) {
        Objects.requireNonNull(plan, "plan");
        String executionId = UUID.randomUUID().toString();
        running.put(executionId, new ActiveExecution(
                executionId,
                plan.planId(),
                plan.providerId(),
                plan.modelId(),
                plan.modality(),
                Instant.now()));
        return executionId;
    }

    @Override
    public void complete(String executionId) {
        running.remove(executionId);
    }

    @Override
    public void fail(String executionId, Throwable failure) {
        running.remove(executionId);
    }

    @Override
    public List<ActiveExecution> active() {
        return running.values().stream()
                .sorted(Comparator.comparing(ActiveExecution::startedAt))
                .toList();
    }
}