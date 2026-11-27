package cn.tolim.cuckoo4j.contract.plan;

import java.util.List;
import java.util.Objects;

/**
 * Result of prompt compression.
 */
public record PromptPlan(
        String originalPrompt,
        String compressedPrompt,
        String negativePrompt,
        double compressionRatio,
        List<String> injectedCues,
        boolean truncated,
        int originalCharacters,
        int compressedCharacters) {

    public PromptPlan {
        originalPrompt = originalPrompt == null ? "" : originalPrompt;
        compressedPrompt = compressedPrompt == null ? "" : compressedPrompt;
        negativePrompt = negativePrompt == null ? "" : negativePrompt;
        injectedCues = injectedCues == null ? List.of() : List.copyOf(injectedCues);
        if (compressionRatio < 0) {
            throw new IllegalArgumentException("compressionRatio must not be negative");
        }
    }

    public static PromptPlan unchanged(String prompt, String negativePrompt) {
        String positive = prompt == null ? "" : prompt;
        String negative = negativePrompt == null ? "" : negativePrompt;
        return new PromptPlan(positive, positive, negative, 1.0, List.of(), false,
                positive.length(), positive.length());
    }

    public boolean changed() {
        return !Objects.equals(originalPrompt, compressedPrompt) || !injectedCues.isEmpty();
    }

    public int savedCharacters() {
        return Math.max(0, originalCharacters - compressedCharacters);
    }
}