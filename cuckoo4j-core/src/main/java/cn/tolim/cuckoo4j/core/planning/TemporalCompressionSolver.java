package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Solves the "longer than the model can generate" problem with two levers:
 *
 * <ol>
 *   <li>time stretching generated clips (cheapest, quality trade-off), and</li>
 *   <li>splitting the request into several provider calls and concatenating them.</li>
 * </ol>
 *
 * <p>The solver is pure and deterministic. Generated durations are always inside the model's
 * duration range and on its granularity grid. Output portions are distributed evenly with exact
 * millisecond accounting; the final plan trims to the exact requested duration.</p>
 */
public final class TemporalCompressionSolver {

    private static final double EPSILON = 1e-6;

    /**
     * Solves one duration against one model.
     *
     * @param target requested final duration
     * @param range model duration range
     * @param policy compression policy
     * @return timing plan
     * @throws PlanningException when no policy-compliant timing exists
     */
    public TemporalPlan solve(Duration target, DurationRange range, CompressionPolicy policy) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(policy, "policy");
        long targetMillis = target.toMillis();
        if (targetMillis <= 0) {
            throw new IllegalArgumentException("target duration must be positive");
        }
        long minMillis = range.min().toMillis();
        long maxMillis = range.max().toMillis();

        if (aligned(target, range)) {
            return single(target, targetMillis, 1.0, List.of(), false);
        }

        if (targetMillis < minMillis) {
            requireEnabled(policy, target, range, "trimming to a shorter duration");
            Duration generated = range.snapUp(Duration.ofMillis(minMillis));
            List<Degradation> degradations = List.of(new Degradation(
                    Degradation.Type.DURATION_TRIMMED,
                    "Model minimum duration is longer than the request; trimmed locally",
                    "requested " + pretty(target), "generated " + pretty(generated)));
            return single(target, generated.toMillis(), 1.0, degradations, true);
        }

        if (targetMillis <= maxMillis) {
            Duration down = range.snapDown(target);
            if (down.toMillis() > 0 && down.toMillis() != targetMillis) {
                double factor = targetMillis / (double) down.toMillis();
                if (policy.temporalStretchActive()
                        && down.toMillis() >= minMillis
                        && factor <= policy.maxSlowdownFactor() + EPSILON) {
                    List<Degradation> degradations = List.of(new Degradation(
                            Degradation.Type.DURATION_STRETCHED,
                            "Padded the requested duration by slowing generated media",
                            "generated " + pretty(down), "output " + pretty(target)));
                    return single(target, down.toMillis(), factor, degradations, true);
                }
            }
            Duration up = range.snapUp(target);
            if (policy.enabled()
                    && up.toMillis() > targetMillis
                    && up.toMillis() <= maxMillis) {
                List<Degradation> degradations = List.of(new Degradation(
                        Degradation.Type.DURATION_TRIMMED,
                        "Rounded the model duration up and trimmed to the exact request",
                        "generated " + pretty(up), "output " + pretty(target)));
                return single(target, up.toMillis(), 1.0, degradations, true);
            }
            throw fail(target, range, policy, "Requested duration cannot be aligned to the model grid");
        }

        double singleFactor = targetMillis / (double) maxMillis;
        if (policy.temporalStretchActive()
                && singleFactor <= policy.maxSlowdownFactor() + EPSILON) {
            List<Degradation> degradations = List.of(new Degradation(
                    Degradation.Type.DURATION_STRETCHED,
                    "Single segment stretched to the requested duration",
                    "generated " + pretty(range.max()), "output " + pretty(target)));
            return single(target, maxMillis, singleFactor, degradations, true);
        }

        if (!policy.recursiveSplitActive()) {
            throw fail(target, range, policy,
                    "Request exceeds the maximum single-segment output of " + pretty(range.max())
                            + " and recursive splitting is disabled");
        }

        long effectiveMax = policy.temporalStretchActive()
                ? (long) Math.floor(maxMillis * policy.maxSlowdownFactor() + EPSILON)
                : maxMillis;
        effectiveMax = Math.max(1, effectiveMax);
        int segmentCount = (int) ceilDiv(targetMillis, effectiveMax);
        segmentCount = Math.max(1, segmentCount);
        if (segmentCount > policy.maxSegments()) {
            throw fail(target, range, policy,
                    "Request needs " + segmentCount + " segments but the policy allows "
                            + policy.maxSegments());
        }

        long baseOutput = targetMillis / segmentCount;
        long remainder = targetMillis % segmentCount;
        List<SegmentTiming> timings = new ArrayList<>(segmentCount);
        long totalGenerated = 0L;
        boolean stretched = false;
        boolean trimmed = false;

        for (int index = 0; index < segmentCount; index++) {
            long outputMillis = Math.max(1L, baseOutput + (index < remainder ? 1L : 0L));
            long generatedMillis;
            double factor;
            if (policy.temporalStretchActive()) {
                long desired = (long) Math.ceil(outputMillis / policy.maxSlowdownFactor());
                desired = Math.max(desired, minMillis);
                long snapped = snapUpMillis(desired, range);
                if (snapped > maxMillis) {
                    snapped = maxMillis;
                }
                if (snapped >= outputMillis) {
                    if (outputMillis >= minMillis && outputMillis <= maxMillis) {
                        long exactOutput = snapUpMillis(outputMillis, range);
                        generatedMillis = Math.min(exactOutput, maxMillis);
                        if (generatedMillis < outputMillis) {
                            generatedMillis = maxMillis;
                        }
                    } else {
                        generatedMillis = Math.min(minMillis, maxMillis);
                    }
                    factor = 1.0;
                    if (generatedMillis > outputMillis) {
                        trimmed = true;
                    }
                } else {
                    generatedMillis = snapped;
                    factor = outputMillis / (double) generatedMillis;
                    if (factor < 1.0 - EPSILON) {
                        factor = 1.0;
                        trimmed = true;
                    }
                    if (factor > policy.maxSlowdownFactor() + EPSILON) {
                        throw fail(target, range, policy,
                                "Segment " + index + " would require a "
                                        + String.format(java.util.Locale.ROOT, "%.3f", factor)
                                        + "x slow-down");
                    }
                    if (factor > 1.0 + EPSILON) {
                        stretched = true;
                    }
                }
            } else {
                long snapped = snapUpMillis(outputMillis, range);
                if (snapped > maxMillis) {
                    snapped = maxMillis;
                }
                if (snapped < outputMillis) {
                    throw fail(target, range, policy,
                            "Segment " + index + " cannot fit output duration " + pretty(Duration.ofMillis(outputMillis)));
                }
                generatedMillis = snapped;
                factor = 1.0;
                if (generatedMillis > outputMillis) {
                    trimmed = true;
                }
            }

            if (generatedMillis < minMillis || generatedMillis > maxMillis) {
                throw fail(target, range, policy,
                        "Segment " + index + " generated duration is outside the model range");
            }
            timings.add(new SegmentTiming(index, Duration.ofMillis(outputMillis),
                    Duration.ofMillis(generatedMillis), factor));
            totalGenerated += generatedMillis;
        }

        double overall = targetMillis / (double) totalGenerated;
        List<Degradation> degradations = new ArrayList<>();
        degradations.add(new Degradation(
                Degradation.Type.DURATION_SPLIT,
                "Split the request across " + segmentCount + " provider calls",
                "requested " + pretty(target), segmentCount + " segments"));
        if (stretched) {
            degradations.add(new Degradation(
                    Degradation.Type.DURATION_STRETCHED,
                    "Stretched generated segments to the requested duration",
                    "generated " + pretty(Duration.ofMillis(totalGenerated)), "output " + pretty(target)));
        }
        if (trimmed) {
            degradations.add(new Degradation(
                    Degradation.Type.DURATION_TRIMMED,
                    "Trimmed rounded segment outputs to the exact target",
                    "generated segments", "output " + pretty(target)));
        }
        boolean needsTrim = segmentCount > 1 || stretched || trimmed;
        List<PostProcessOperation> operations = needsTrim
                ? List.of(new PostProcessOperation.Trim(Duration.ZERO, target))
                : List.of();
        return new TemporalPlan(target, List.copyOf(timings), overall,
                operations, List.copyOf(degradations));
    }

    private TemporalPlan single(
            Duration target,
            long generatedMillis,
            double factor,
            List<Degradation> degradations,
            boolean trimToTarget) {
        SegmentTiming timing = new SegmentTiming(0, target,
                Duration.ofMillis(generatedMillis), factor);
        boolean needsTrim = trimToTarget || generatedMillis != target.toMillis()
                || Math.abs(factor - 1.0) > EPSILON;
        List<PostProcessOperation> operations = needsTrim
                ? List.of(new PostProcessOperation.Trim(Duration.ZERO, target))
                : List.of();
        double overall = target.toMillis() / (double) Math.max(1L, generatedMillis);
        return new TemporalPlan(target, List.of(timing), overall, operations, degradations);
    }

    private static boolean aligned(Duration value, DurationRange range) {
        return range.contains(value)
                && Math.abs(range.snapNearest(value).toMillis() - value.toMillis()) < 1L;
    }

    private static long snapUpMillis(long value, DurationRange range) {
        Duration snapped = range.snapUp(Duration.ofMillis(value));
        long millis = snapped.toMillis();
        if (millis < value) {
            return range.max().toMillis();
        }
        return millis;
    }

    private static long ceilDiv(long dividend, long divisor) {
        return (dividend + divisor - 1) / divisor;
    }

    private static void requireEnabled(
            CompressionPolicy policy, Duration target, DurationRange range, String operation) {
        if (!policy.enabled()) {
            throw fail(target, range, policy, operation + " is disabled by the compression policy");
        }
    }

    private static PlanningException fail(
            Duration target, DurationRange range, CompressionPolicy policy, String reason) {
        return new PlanningException(
                "Cannot fit " + pretty(target) + " into " + pretty(range.min()) + ".." + pretty(range.max())
                        + " (step " + pretty(range.step()) + ", maxSlowdown="
                        + policy.maxSlowdownFactor() + ", maxSegments=" + policy.maxSegments()
                        + "): " + reason);
    }

    private static String pretty(Duration duration) {
        return String.format(java.util.Locale.ROOT, "%.3fs", duration.toMillis() / 1000.0);
    }

    /**
     * Result of temporal solving.
     */
    public record TemporalPlan(
            Duration targetDuration,
            List<SegmentTiming> segments,
            double overallStretchFactor,
            List<PostProcessOperation> postProcessing,
            List<Degradation> degradations) {

        public TemporalPlan {
            Objects.requireNonNull(targetDuration, "targetDuration");
            Objects.requireNonNull(segments, "segments");
            Objects.requireNonNull(postProcessing, "postProcessing");
            Objects.requireNonNull(degradations, "degradations");
            segments = List.copyOf(segments);
            postProcessing = List.copyOf(postProcessing);
            degradations = List.copyOf(degradations);
            if (segments.isEmpty()) {
                throw new IllegalArgumentException("A temporal plan requires at least one segment");
            }
            if (overallStretchFactor <= 0 || !Double.isFinite(overallStretchFactor)) {
                throw new IllegalArgumentException("overallStretchFactor must be positive");
            }
        }

        public Duration totalGeneratedDuration() {
            return segments.stream()
                    .map(SegmentTiming::generatedDuration)
                    .reduce(Duration.ZERO, Duration::plus);
        }
    }

    /**
     * Timing of one provider segment.
     */
    public record SegmentTiming(
            int index,
            Duration outputDuration,
            Duration generatedDuration,
            double stretchFactor) {

        public SegmentTiming {
            if (index < 0) {
                throw new IllegalArgumentException("index must not be negative");
            }
            Objects.requireNonNull(outputDuration, "outputDuration");
            Objects.requireNonNull(generatedDuration, "generatedDuration");
            if (outputDuration.isZero() || outputDuration.isNegative()) {
                throw new IllegalArgumentException("outputDuration must be positive");
            }
            if (generatedDuration.isZero() || generatedDuration.isNegative()) {
                throw new IllegalArgumentException("generatedDuration must be positive");
            }
            if (stretchFactor <= 0 || !Double.isFinite(stretchFactor)) {
                throw new IllegalArgumentException("stretchFactor must be a positive finite number");
            }
        }
    }
}