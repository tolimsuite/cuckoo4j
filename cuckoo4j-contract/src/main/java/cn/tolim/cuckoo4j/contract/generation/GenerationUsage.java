package cn.tolim.cuckoo4j.contract.generation;

import java.time.Duration;
import java.util.Objects;

/**
 * Provider-reported or locally estimated resource usage.
 */
public record GenerationUsage(
        Duration generatedDuration,
        int generatedImages,
        int inputTokens,
        int outputTokens,
        int characters,
        Duration inputAudioDuration) {

    public GenerationUsage {
        Objects.requireNonNull(generatedDuration, "generatedDuration");
        Objects.requireNonNull(inputAudioDuration, "inputAudioDuration");
        if (generatedDuration.isNegative() || inputAudioDuration.isNegative()) {
            throw new IllegalArgumentException("Usage durations must not be negative");
        }
        if (generatedImages < 0 || inputTokens < 0 || outputTokens < 0 || characters < 0) {
            throw new IllegalArgumentException("Usage counters must not be negative");
        }
    }

    public static GenerationUsage empty() {
        return new GenerationUsage(Duration.ZERO, 0, 0, 0, 0, Duration.ZERO);
    }

    public static GenerationUsage video(Duration duration) {
        return new GenerationUsage(duration, 0, 0, 0, 0, Duration.ZERO);
    }

    public static GenerationUsage image(int count) {
        return new GenerationUsage(Duration.ZERO, count, 0, 0, 0, Duration.ZERO);
    }

    public static GenerationUsage audio(Duration duration, int characters) {
        return new GenerationUsage(duration, 0, 0, 0, characters, Duration.ZERO);
    }

    public static GenerationUsage embedding(int inputTokens) {
        return new GenerationUsage(Duration.ZERO, 0, inputTokens, 0, 0, Duration.ZERO);
    }

    public GenerationUsage plus(GenerationUsage other) {
        return new GenerationUsage(
                generatedDuration.plus(other.generatedDuration),
                generatedImages + other.generatedImages,
                inputTokens + other.inputTokens,
                outputTokens + other.outputTokens,
                characters + other.characters,
                inputAudioDuration.plus(other.inputAudioDuration));
    }
}