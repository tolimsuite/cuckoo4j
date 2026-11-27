package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.Modality;

import java.time.Duration;
import java.util.Objects;

/**
 * A speech/audio generation intent. {@link RequestContext#prompt()} is the text to speak.
 */
public record AudioIntent(RequestContext context, Duration targetDuration, AudioFormat format)
        implements MediaIntent {

    public AudioIntent {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(targetDuration, "targetDuration");
        Objects.requireNonNull(format, "format");
        if (targetDuration.isZero() || targetDuration.isNegative()) {
            throw new IllegalArgumentException("targetDuration must be positive");
        }
        if (context.prompt().isBlank()) {
            throw new IllegalArgumentException("Audio intent requires non-blank text to speak");
        }
    }

    public static AudioIntent of(String text, Duration duration, AudioFormat format) {
        return new AudioIntent(RequestContext.of(text), duration, format);
    }

    public static AudioIntent of(String text, int seconds, AudioFormat format) {
        return of(text, Duration.ofSeconds(seconds), format);
    }

    @Override
    public Modality modality() {
        return Modality.AUDIO;
    }

    public String text() {
        return context.prompt();
    }

    public AudioIntent withContext(RequestContext newContext) {
        return new AudioIntent(newContext, targetDuration, format);
    }
}