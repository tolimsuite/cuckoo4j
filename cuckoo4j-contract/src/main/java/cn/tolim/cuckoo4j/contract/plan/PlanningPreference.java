package cn.tolim.cuckoo4j.contract.plan;

/**
 * Developer-selected preference when several models can satisfy the same intent.
 */
public enum PlanningPreference {
    /** Lowest estimated actual cost first. This is the default. */
    COST_FIRST,
    /** Smallest number of capability adjustments first, then cost. */
    EXACT_FIRST,
    /** Fewest provider segments first, then cost. */
    FEWEST_SEGMENTS,
    /** Cost first, then fewest adjustments and segments. */
    BALANCED
}
