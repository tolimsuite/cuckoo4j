package cn.tolim.cuckoo4j.contract.pipeline;

import java.util.List;

/**
 * Input to a {@link PromptCompressor}.
 */
public record PromptCompressionRequest(
        String prompt,
        String negativePrompt,
        int budgetCharacters,
        List<String> mustKeepPhrases,
        boolean temporalCompression,
        boolean injectMotionCues,
        boolean preserveNegativePrompt,
        List<String> motionCues) {

    public PromptCompressionRequest {
        prompt = prompt == null ? "" : prompt;
        negativePrompt = negativePrompt == null ? "" : negativePrompt;
        mustKeepPhrases = mustKeepPhrases == null ? List.of() : List.copyOf(mustKeepPhrases);
        motionCues = motionCues == null ? List.of() : List.copyOf(motionCues);
        if (budgetCharacters < 0) {
            throw new IllegalArgumentException("budgetCharacters must not be negative");
        }
    }

    /**
     * Compatibility constructor for callers that do not supply temporal prompt cues.
     */
    public PromptCompressionRequest(
            String prompt,
            String negativePrompt,
            int budgetCharacters,
            List<String> mustKeepPhrases,
            boolean temporalCompression,
            boolean injectMotionCues,
            boolean preserveNegativePrompt) {
        this(prompt, negativePrompt, budgetCharacters, mustKeepPhrases,
                temporalCompression, injectMotionCues, preserveNegativePrompt, List.of());
    }
}