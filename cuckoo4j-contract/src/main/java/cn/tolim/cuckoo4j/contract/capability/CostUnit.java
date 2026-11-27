package cn.tolim.cuckoo4j.contract.capability;

/**
 * Billing units used by {@link CostProfile}.
 */
public enum CostUnit {
    /** A single provider request or asynchronous task. */
    REQUEST,
    /** One second of generated video or audio. */
    GENERATED_SECOND,
    /** One second of supplied reference video or audio. */
    INPUT_SECOND,
    /** One generated image. */
    IMAGE,
    /** One thousand characters of text-to-speech input. */
    THOUSAND_CHARACTERS,
    /** One thousand input or output model tokens. */
    THOUSAND_TOKENS
}