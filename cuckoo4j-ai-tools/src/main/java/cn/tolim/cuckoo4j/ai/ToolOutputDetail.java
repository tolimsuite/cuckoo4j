package cn.tolim.cuckoo4j.ai;

import java.util.Locale;

/**
 * Amount of detail included in JSON returned by agent tools.
 *
 * <p>{@link #SUMMARY} is the default. It omits full prompt text, prompt segments, vector input
 * text and local absolute paths. {@link #DETAIL} restores the complete deterministic view for
 * trusted, developer-facing workflows.</p>
 */
public enum ToolOutputDetail {

    /** Redacted operational view suitable for untrusted model context. */
    SUMMARY,

    /** Complete view including prompt, segment and local-path fields. */
    DETAIL;

    /**
     * Parses a case-insensitive detail name.
     *
     * @param value {@code summary} or {@code detail}
     * @return parsed detail level
     * @throws IllegalArgumentException when the value is not recognized
     */
    public static ToolOutputDetail parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IllegalArgumentException("detail must be 'summary' or 'detail'");
        }
    }
}
