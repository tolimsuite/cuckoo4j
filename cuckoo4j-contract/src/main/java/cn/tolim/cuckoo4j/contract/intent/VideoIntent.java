package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.Modality;

import java.time.Duration;
import java.util.Objects;

/**
 * A video generation intent, including the desired output duration.
 */
public record VideoIntent(RequestContext context, Duration targetDuration, VideoFormat format)
        implements MediaIntent {

    public VideoIntent {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(targetDuration, "targetDuration");
        Objects.requireNonNull(format, "format");
        if (targetDuration.isZero() || targetDuration.isNegative()) {
            throw new IllegalArgumentException("targetDuration must be positive");
        }
    }

    public static VideoIntent of(String prompt, Duration duration, VideoFormat format) {
        return new VideoIntent(RequestContext.of(prompt), duration, format);
    }

    public static VideoIntent of(String prompt, int seconds, VideoFormat format) {
        return of(prompt, Duration.ofSeconds(seconds), format);
    }

    @Override
    public Modality modality() {
        return Modality.VIDEO;
    }

    public VideoIntent withContext(RequestContext newContext) {
        return new VideoIntent(newContext, targetDuration, format);
    }
}