package cn.tolim.cuckoo4j.contract.intent;

/**
 * How to fit generated media into a requested aspect ratio when the model's native ratio differs.
 */
public enum FitMode {
    /** Fill the frame and crop the overflow. */
    COVER,
    /** Preserve the whole image and pad the remainder. */
    CONTAIN
}