package cn.tolim.cuckoo4j.contract.plan;

import java.util.Objects;

/**
 * One deliberate quality or fidelity trade-off made to satisfy a model constraint.
 */
public record Degradation(Type type, String message, String before, String after) {

    public enum Type {
        DURATION_STRETCHED,
        DURATION_TRIMMED,
        DURATION_SPLIT,
        PROMPT_COMPRESSED,
        MOTION_CUES_INJECTED,
        RESOLUTION_REDUCED,
        ASPECT_ADAPTED,
        FRAME_RATE_ADAPTED,
        ASSETS_DROPPED,
        REFERENCE_TRUNCATED,
        AUDIO_DROPPED,
        AUDIO_SETTING_DROPPED,
        TEXT_SPLIT,
        BATCH_SPLIT,
        FORMAT_CHANGED
    }

    public Degradation {
        Objects.requireNonNull(type, "type");
        message = message == null ? "" : message;
        before = before == null ? "" : before;
        after = after == null ? "" : after;
    }
}