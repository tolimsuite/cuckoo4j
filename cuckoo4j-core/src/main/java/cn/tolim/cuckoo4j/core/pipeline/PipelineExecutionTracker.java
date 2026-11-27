package cn.tolim.cuckoo4j.core.pipeline;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.time.Instant;
import java.util.List;

/**
 * Lightweight execution tracker used by observability endpoints and applications.
 *
 * <p>Implementations are developer-supplied. The pipeline only reports plan-level execution
 * lifecycle, never prompt content or provider credentials.</p>
 */
public interface PipelineExecutionTracker {

    /**
     * Starts tracking one plan execution.
     *
     * @param plan plan being executed
     * @return opaque execution id
     */
    String start(GenerationPlan plan);

    /**
     * Marks an execution as successfully completed.
     *
     * @param executionId id returned by {@link #start(GenerationPlan)}
     */
    void complete(String executionId);

    /**
     * Marks an execution as failed.
     *
     * @param executionId id returned by {@link #start(GenerationPlan)}
     * @param failure     failure cause
     */
    void fail(String executionId, Throwable failure);

    /**
     * @return currently running executions
     */
    List<ActiveExecution> active();

    /**
     * Plan-level execution metadata safe to expose to dashboards.
     */
    record ActiveExecution(
            String executionId,
            String planId,
            String providerId,
            String modelId,
            Modality modality,
            Instant startedAt) {
    }
}