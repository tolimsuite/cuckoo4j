package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate.CostLine;
import cn.tolim.cuckoo4j.contract.plan.GenerationSegment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic cost estimator.
 *
 * <p>The baseline is "satisfy the same intent without the compression shortcut" - for a 30-second
 * video against a 15-second model that means two 15-second calls. The actual plan may use one
 * 15-second call and stretch locally. Both estimates use the same {@link CostProfile}.</p>
 */
public final class PlanCostEstimator {

    private static final int SCALE = 6;

    /**
     * Estimates the uncompressed baseline for one intent and model.
     */
    public CostEstimate baseline(MediaIntent intent, ModelCapabilities model) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(model, "model");
        Quantities quantities = baselineQuantities(intent, model);
        return build(quantities, model.costProfile());
    }

    /**
     * Estimates the actual cost of a planned request.
     *
     * @param intent   original intent
     * @param model    selected model
     * @param segments planned provider calls (including per-segment prompts)
     * @return estimate with baseline and actual totals
     */
    public CostEstimate actual(
            MediaIntent intent,
            ModelCapabilities model,
            List<GenerationSegment> segments) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(segments, "segments");
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("segments must not be empty");
        }
        Quantities baselineQuantities = baselineQuantities(intent, model);
        Quantities actualQuantities = actualQuantities(intent, segments);
        CostProfile profile = model.costProfile();
        BigDecimal baseline = price(baselineQuantities, profile).total();
        BigDecimal actual = price(actualQuantities, profile).total();
        return new CostEstimate(profile.currency(), baseline, actual,
                price(actualQuantities, profile).lines());
    }

    private static Quantities baselineQuantities(MediaIntent intent, ModelCapabilities model) {
        return switch (intent) {
            case VideoIntent video -> {
                VideoCapability capability = model.video().orElseThrow(
                        () -> new IllegalArgumentException("Model does not support video"));
                long targetMillis = video.targetDuration().toMillis();
                long maxMillis = capability.durationRange().max().toMillis();
                long minMillis = capability.durationRange().min().toMillis();
                long calls;
                BigDecimal generatedSeconds;
                if (maxMillis <= 0) {
                    calls = 1;
                    generatedSeconds = seconds(targetMillis);
                } else if (targetMillis > maxMillis) {
                    calls = ceilDiv(targetMillis, maxMillis);
                    generatedSeconds = seconds(calls * maxMillis);
                } else {
                    calls = 1;
                    generatedSeconds = seconds(Math.max(targetMillis, minMillis));
                }
                BigDecimal promptTokens = promptTokens(video.prompt()).multiply(BigDecimal.valueOf(calls));
                yield new Quantities(BigDecimal.valueOf(calls), generatedSeconds,
                        BigDecimal.ZERO, BigDecimal.ZERO, promptTokens, BigDecimal.ZERO);
            }
            case AudioIntent audio -> {
                AudioCapability capability = model.audio().orElseThrow(
                        () -> new IllegalArgumentException("Model does not support audio"));
                long targetMillis = audio.targetDuration().toMillis();
                long maxMillis = capability.durationRange().max().toMillis();
                long minMillis = capability.durationRange().min().toMillis();
                long durationCalls = maxMillis > 0 && targetMillis > maxMillis
                        ? ceilDiv(targetMillis, maxMillis) : 1;
                long characterCalls = (audio.text().length() + capability.maxCharacters() - 1L)
                        / capability.maxCharacters();
                long calls = Math.max(1, Math.max(durationCalls, characterCalls));
                BigDecimal generatedSeconds = seconds(Math.max(targetMillis, minMillis));
                yield new Quantities(BigDecimal.valueOf(calls), generatedSeconds,
                        BigDecimal.ZERO, BigDecimal.valueOf(audio.text().length()),
                        BigDecimal.ZERO, BigDecimal.ZERO);
            }
            case ImageIntent image -> {
                int maxBatch = model.image().orElseThrow(
                        () -> new IllegalArgumentException("Model does not support images"))
                        .maxBatchSize();
                int count = image.format().count();
                long calls = ceilDiv(count, maxBatch);
                BigDecimal promptTokens = promptTokens(image.prompt()).multiply(BigDecimal.valueOf(calls));
                yield new Quantities(BigDecimal.valueOf(calls), BigDecimal.ZERO,
                        BigDecimal.valueOf(count), BigDecimal.ZERO, promptTokens, BigDecimal.ZERO);
            }
            case VectorIntent vector -> {
                int maxBatch = model.vector().orElseThrow(
                        () -> new IllegalArgumentException("Model does not support vectors"))
                        .maxBatchSize();
                long calls = ceilDiv(vector.texts().size(), maxBatch);
                BigDecimal tokens = promptTokens(String.join(" ", vector.texts()));
                yield new Quantities(BigDecimal.valueOf(calls), BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, tokens);
            }
        };
    }

    private static Quantities actualQuantities(MediaIntent intent, List<GenerationSegment> segments) {
        BigDecimal calls = BigDecimal.valueOf(segments.size());
        Duration generated = segments.stream()
                .map(GenerationSegment::generatedDuration)
                .reduce(Duration.ZERO, Duration::plus);
        BigDecimal segmentPromptTokens = segments.stream()
                .map(segment -> promptTokens(segment.prompt()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return switch (intent) {
            case VideoIntent video -> new Quantities(
                    calls, seconds(generated.toMillis()), BigDecimal.ZERO, BigDecimal.ZERO,
                    segmentPromptTokens, BigDecimal.ZERO);
            case AudioIntent audio -> new Quantities(
                    calls, seconds(generated.toMillis()), BigDecimal.ZERO,
                    BigDecimal.valueOf(audio.text().length()), BigDecimal.ZERO, BigDecimal.ZERO);
            case ImageIntent image -> new Quantities(
                    calls, BigDecimal.ZERO, BigDecimal.valueOf(image.format().count()),
                    BigDecimal.ZERO, segmentPromptTokens, BigDecimal.ZERO);
            case VectorIntent vector -> new Quantities(
                    calls, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    promptTokens(String.join(" ", vector.texts())));
        };
    }

    private static Priced price(Quantities quantities, CostProfile profile) {
        List<CostLine> lines = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        total = addLine(lines, total, "requests", CostUnit.REQUEST, quantities.requests(), profile);
        total = addLine(lines, total, "generated-seconds", CostUnit.GENERATED_SECOND,
                quantities.generatedSeconds(), profile);
        total = addLine(lines, total, "images", CostUnit.IMAGE, quantities.images(), profile);
        total = addLine(lines, total, "characters", CostUnit.THOUSAND_CHARACTERS,
                quantities.characters().divide(BigDecimal.valueOf(1000), SCALE, RoundingMode.HALF_UP),
                profile);
        total = addLine(lines, total, "prompt-tokens", CostUnit.THOUSAND_TOKENS,
                quantities.promptTokens().divide(BigDecimal.valueOf(1000), SCALE, RoundingMode.HALF_UP),
                profile);
        total = addLine(lines, total, "text-tokens", CostUnit.THOUSAND_TOKENS,
                quantities.textTokens().divide(BigDecimal.valueOf(1000), SCALE, RoundingMode.HALF_UP),
                profile);
        return new Priced(total.setScale(SCALE, RoundingMode.HALF_UP), List.copyOf(lines));
    }

    private static BigDecimal addLine(
            List<CostLine> lines, BigDecimal total, String label, CostUnit unit,
            BigDecimal quantity, CostProfile profile) {
        BigDecimal rate = profile.rate(unit);
        if (rate.signum() == 0 || quantity.signum() == 0) {
            return total;
        }
        BigDecimal amount = quantity.multiply(rate).setScale(SCALE, RoundingMode.HALF_UP);
        lines.add(new CostLine(label, unit, quantity, rate, amount));
        return total.add(amount);
    }

    private static CostEstimate build(Quantities quantities, CostProfile profile) {
        Priced priced = price(quantities, profile);
        return new CostEstimate(profile.currency(), priced.total(), priced.total(), priced.lines());
    }

    private static BigDecimal seconds(long millis) {
        return BigDecimal.valueOf(millis).divide(BigDecimal.valueOf(1000), SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal promptTokens(String text) {
        if (text == null || text.isBlank()) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf((text.length() + 3L) / 4L);
    }

    private static long ceilDiv(long dividend, long divisor) {
        if (divisor <= 0) {
            return 1;
        }
        return (dividend + divisor - 1) / divisor;
    }

    private record Quantities(
            BigDecimal requests,
            BigDecimal generatedSeconds,
            BigDecimal images,
            BigDecimal characters,
            BigDecimal promptTokens,
            BigDecimal textTokens) {
    }

    private record Priced(BigDecimal total, List<CostLine> lines) {
    }
}