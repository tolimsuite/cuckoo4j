package cn.tolim.cuckoo4j.contract.intent;

/**
 * Declares how far cuckoo4j may bend a request to fit the selected model.
 *
 * <p>Compression is deliberately explicit. A caller that must get a pixel-exact result can use
 * {@link #exactOnly()}; a cost-sensitive batch job normally uses {@link #balanced()} or
 * {@link #costFirst()}. The policy switches whether developer-supplied motion cues may be appended;
 * cuckoo4j itself never ships prompt text.</p>
 */
public record CompressionPolicy(
        boolean enabled,
        boolean promptCompression,
        boolean temporalStretch,
        boolean recursiveSplit,
        boolean resolutionDowngrade,
        boolean assetReduction,
        boolean audioDrop,
        boolean injectMotionCues,
        double maxSlowdownFactor,
        double maxSpeedupFactor,
        int maxSegments,
        int promptBudgetCharacters,
        boolean preserveNegativePrompt) {

    public CompressionPolicy {
        if (maxSlowdownFactor < 1.0) {
            throw new IllegalArgumentException("maxSlowdownFactor must be >= 1.0");
        }
        if (maxSpeedupFactor < 1.0) {
            throw new IllegalArgumentException("maxSpeedupFactor must be >= 1.0");
        }
        if (maxSegments < 1) {
            throw new IllegalArgumentException("maxSegments must be >= 1");
        }
        if (promptBudgetCharacters < 0) {
            throw new IllegalArgumentException("promptBudgetCharacters must not be negative");
        }
    }

    /**
     * No structural changes. Prompt compression and motion cues are also disabled.
     */
    public static CompressionPolicy exactOnly() {
        return new CompressionPolicy(false, false, false, false, false, false, false, false,
                1.0, 1.0, 1, 0, true);
    }

    /**
     * General-purpose defaults: allow a 2x slow-down, up to four segments and an 800 character
     * prompt budget.
     */
    public static CompressionPolicy balanced() {
        return new CompressionPolicy(true, true, true, true, true, true, false, true,
                2.0, 2.0, 4, 800, true);
    }

    /**
     * Cost-first defaults: allow a 3x slow-down, up to eight segments and a tighter prompt budget.
     */
    public static CompressionPolicy costFirst() {
        return new CompressionPolicy(true, true, true, true, true, true, true, true,
                3.0, 2.0, 8, 500, true);
    }

    public boolean promptCompressionActive() {
        return enabled && promptCompression;
    }

    public boolean temporalStretchActive() {
        return enabled && temporalStretch;
    }

    public boolean recursiveSplitActive() {
        return enabled && recursiveSplit;
    }

    public boolean resolutionDowngradeActive() {
        return enabled && resolutionDowngrade;
    }

    public boolean assetReductionActive() {
        return enabled && assetReduction;
    }

    public boolean audioDropActive() {
        return enabled && audioDrop;
    }

    public boolean motionCuesActive() {
        return enabled && injectMotionCues;
    }

    public boolean hasPromptBudget() {
        return promptBudgetCharacters > 0;
    }

    public CompressionPolicy withEnabled(boolean value) {
        return new CompressionPolicy(value, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withPromptCompression(boolean value) {
        return new CompressionPolicy(enabled, value, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withTemporalStretch(boolean value) {
        return new CompressionPolicy(enabled, promptCompression, value, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withRecursiveSplit(boolean value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, value,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withResolutionDowngrade(boolean value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                value, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withAssetReduction(boolean value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, value, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withAudioDrop(boolean value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, value, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withInjectMotionCues(boolean value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, value,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withMaxSlowdownFactor(double value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                value, maxSpeedupFactor, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withMaxSpeedupFactor(double value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, value, maxSegments, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withMaxSegments(int value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, value, promptBudgetCharacters,
                preserveNegativePrompt);
    }

    public CompressionPolicy withPromptBudgetCharacters(int value) {
        return new CompressionPolicy(enabled, promptCompression, temporalStretch, recursiveSplit,
                resolutionDowngrade, assetReduction, audioDrop, injectMotionCues,
                maxSlowdownFactor, maxSpeedupFactor, maxSegments, value,
                preserveNegativePrompt);
    }
}