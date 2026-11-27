package cn.tolim.cuckoo4j.contract.plan;

/**
 * Three-state result of comparing an intent with a model capability.
 */
public enum ConstraintState {
    /** The model satisfies the request as written. */
    EXACT,
    /** The model can satisfy the request only after a declared adjustment. */
    ADJUSTABLE,
    /** No declared adjustment can satisfy the request. */
    UNSUPPORTED
}