package cn.tolim.cuckoo4j.contract.capability;

import java.time.Duration;
import java.util.Objects;

/**
 * The duration range a model can produce, including its granularity.
 */
public record DurationRange(Duration min, Duration max, Duration step) {

    public DurationRange {
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        Objects.requireNonNull(step, "step");
        if (min.isNegative() || max.isNegative()) {
            throw new IllegalArgumentException("Duration bounds must not be negative");
        }
        if (min.compareTo(max) > 0) {
            throw new IllegalArgumentException("min must not exceed max");
        }
        if (step.isZero() || step.isNegative()) {
            throw new IllegalArgumentException("step must be positive");
        }
    }

    public static DurationRange ofSeconds(long min, long max) {
        return new DurationRange(Duration.ofSeconds(min), Duration.ofSeconds(max), Duration.ofSeconds(1));
    }

    public static DurationRange ofSeconds(long min, long max, long step) {
        return new DurationRange(Duration.ofSeconds(min), Duration.ofSeconds(max), Duration.ofSeconds(step));
    }

    public static DurationRange exact(Duration value) {
        return new DurationRange(value, value, Duration.ofMillis(1));
    }

    public boolean contains(Duration value) {
        return value != null && value.compareTo(min) >= 0 && value.compareTo(max) <= 0;
    }

    public Duration clamp(Duration value) {
        Objects.requireNonNull(value, "value");
        if (value.compareTo(min) < 0) {
            return min;
        }
        if (value.compareTo(max) > 0) {
            return max;
        }
        return value;
    }

    /**
     * Rounds to the nearest representable duration in this range.
     */
    public Duration snapNearest(Duration value) {
        Objects.requireNonNull(value, "value");
        long stepMillis = step.toMillis();
        long minMillis = min.toMillis();
        long maxMillis = max.toMillis();
        long clamped = Math.clamp(value.toMillis(), minMillis, maxMillis);
        long steps = Math.round((double) (clamped - minMillis) / stepMillis);
        long snapped = minMillis + steps * stepMillis;
        return Duration.ofMillis(Math.clamp(snapped, minMillis, maxMillis));
    }

    /**
     * Rounds up to the next representable duration, clamped to {@link #max()}.
     */
    public Duration snapUp(Duration value) {
        Objects.requireNonNull(value, "value");
        long stepMillis = step.toMillis();
        long minMillis = min.toMillis();
        long maxMillis = max.toMillis();
        long target = Math.max(minMillis, value.toMillis());
        if (target >= maxMillis) {
            return max;
        }
        long steps = (target - minMillis + stepMillis - 1) / stepMillis;
        long snapped = minMillis + steps * stepMillis;
        return Duration.ofMillis(Math.min(snapped, maxMillis));
    }

    /**
     * Rounds down to the previous representable duration, clamped to {@link #min()}.
     */
    public Duration snapDown(Duration value) {
        Objects.requireNonNull(value, "value");
        long stepMillis = step.toMillis();
        long minMillis = min.toMillis();
        long maxMillis = max.toMillis();
        long clamped = Math.clamp(value.toMillis(), minMillis, maxMillis);
        long steps = (clamped - minMillis) / stepMillis;
        return Duration.ofMillis(minMillis + steps * stepMillis);
    }

    public double maxSeconds() {
        return max.toMillis() / 1000.0;
    }

    public double minSeconds() {
        return min.toMillis() / 1000.0;
    }
}