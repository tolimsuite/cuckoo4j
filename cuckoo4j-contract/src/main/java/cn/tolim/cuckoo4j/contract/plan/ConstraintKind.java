package cn.tolim.cuckoo4j.contract.plan;

/**
 * Categories of capability constraints.
 */
public enum ConstraintKind {
    DURATION,
    ASPECT_RATIO,
    RESOLUTION,
    FRAME_RATE,
    AUDIO_TRACK,
    REFERENCE_COUNT,
    REFERENCE_DURATION,
    BATCH_SIZE,
    VECTOR_DIMENSION,
    DISTANCE_METRIC,
    AUDIO_FORMAT,
    PROMPT_BUDGET,
    COST_BUDGET,
    OTHER
}