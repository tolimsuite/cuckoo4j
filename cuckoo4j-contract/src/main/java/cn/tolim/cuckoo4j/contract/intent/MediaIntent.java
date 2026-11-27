package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.Modality;

/**
 * Sealed root of a user's multimodal intent.
 */
public sealed interface MediaIntent
        permits VideoIntent, AudioIntent, ImageIntent, VectorIntent {

    RequestContext context();

    Modality modality();

    default String intentId() {
        return context().requestId();
    }

    default String prompt() {
        return context().prompt();
    }
}