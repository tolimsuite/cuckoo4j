package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Short-lived store for planned-but-not-yet-executed generations.
 *
 * <p>A store lets a caller show a plan to a human or another policy component and later execute
 * exactly that plan by {@code planId}. Implementations must be thread-safe. Expiry and capacity
 * enforcement are implementation concerns; {@link InMemoryPlanStore} provides bounded defaults
 * suitable for a single process.</p>
 */
public interface PlanStore {

    /**
     * A stored plan and the output detail requested when it was created.
     *
     * @param plan      executable plan
     * @param detail    output detail associated with the plan
     * @param createdAt creation instant
     */
    record Entry(GenerationPlan plan, ToolOutputDetail detail, Instant createdAt) {

        public Entry {
            Objects.requireNonNull(plan, "plan");
            detail = detail == null ? ToolOutputDetail.SUMMARY : detail;
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    /**
     * Saves a plan using summary output detail.
     *
     * @param plan plan to store
     */
    default void save(GenerationPlan plan) {
        save(plan, ToolOutputDetail.SUMMARY);
    }

    /**
     * Saves a plan and its output detail, replacing any entry with the same plan id.
     *
     * @param plan   plan to store
     * @param detail output detail associated with the plan
     */
    void save(GenerationPlan plan, ToolOutputDetail detail);

    /**
     * Looks up a live plan.
     *
     * @param planId plan identifier
     * @return the stored entry, or empty when unknown or expired
     */
    Optional<Entry> get(String planId);

    /**
     * Removes a plan.
     *
     * @param planId plan identifier
     */
    void remove(String planId);
}
