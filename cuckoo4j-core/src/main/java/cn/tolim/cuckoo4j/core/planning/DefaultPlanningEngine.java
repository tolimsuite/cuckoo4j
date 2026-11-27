package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.VectorCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.error.NoCapableModelException;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.CostBudget;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressionRequest;
import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressor;
import cn.tolim.cuckoo4j.contract.plan.AudioGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ConstraintFinding;
import cn.tolim.cuckoo4j.contract.plan.ConstraintKind;
import cn.tolim.cuckoo4j.contract.plan.ConstraintReport;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.GenerationSegment;
import cn.tolim.cuckoo4j.contract.plan.ImageGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ModelAssessment;
import cn.tolim.cuckoo4j.contract.plan.ModelSelector;
import cn.tolim.cuckoo4j.contract.plan.PlanCore;
import cn.tolim.cuckoo4j.contract.plan.PlanningAssessment;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import cn.tolim.cuckoo4j.contract.plan.PlanningPreference;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.contract.plan.PromptPlan;
import cn.tolim.cuckoo4j.contract.plan.VectorGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.VideoGenerationPlan;
import cn.tolim.cuckoo4j.core.prompt.HeuristicPromptCompressor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Default deterministic planner. It evaluates every capable model, builds a concrete plan for
 * each feasible one and selects the lowest estimated actual cost. Ties prefer the model with the
 * fewest adjustments.
 */
public final class DefaultPlanningEngine implements PlanningEngine {

    private static final double EPSILON = 1e-6;

    private final CapabilityRegistry registry;
    private final PromptCompressor promptCompressor;
    private final ConstraintAnalyzer constraintAnalyzer;
    private final FormatSolver formatSolver;
    private final TemporalCompressionSolver temporalSolver;
    private final PlanCostEstimator costEstimator;
    private final AssetHarmonizer assetHarmonizer;
    private final ModelSelector modelSelector;

    public DefaultPlanningEngine(CapabilityRegistry registry) {
        this(registry, new HeuristicPromptCompressor());
    }

    public DefaultPlanningEngine(CapabilityRegistry registry, PromptCompressor promptCompressor) {
        this(registry, promptCompressor, new ConstraintAnalyzer(),
                new FormatSolver(), new TemporalCompressionSolver(),
                new PlanCostEstimator(), new AssetHarmonizer(), new PreferenceModelSelector());
    }

    public DefaultPlanningEngine(
            CapabilityRegistry registry,
            PromptCompressor promptCompressor,
            ConstraintAnalyzer constraintAnalyzer,
            FormatSolver formatSolver,
            TemporalCompressionSolver temporalSolver,
            PlanCostEstimator costEstimator,
            AssetHarmonizer assetHarmonizer) {
        this(registry, promptCompressor, constraintAnalyzer, formatSolver, temporalSolver,
                costEstimator, assetHarmonizer, new PreferenceModelSelector());
    }

    public DefaultPlanningEngine(
            CapabilityRegistry registry,
            PromptCompressor promptCompressor,
            ConstraintAnalyzer constraintAnalyzer,
            FormatSolver formatSolver,
            TemporalCompressionSolver temporalSolver,
            PlanCostEstimator costEstimator,
            AssetHarmonizer assetHarmonizer,
            ModelSelector modelSelector) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.promptCompressor = Objects.requireNonNull(promptCompressor, "promptCompressor");
        this.constraintAnalyzer = Objects.requireNonNull(constraintAnalyzer, "constraintAnalyzer");
        this.formatSolver = Objects.requireNonNull(formatSolver, "formatSolver");
        this.temporalSolver = Objects.requireNonNull(temporalSolver, "temporalSolver");
        this.costEstimator = Objects.requireNonNull(costEstimator, "costEstimator");
        this.assetHarmonizer = Objects.requireNonNull(assetHarmonizer, "assetHarmonizer");
        this.modelSelector = Objects.requireNonNull(modelSelector, "modelSelector");
    }

    @Override
    public GenerationPlan plan(MediaIntent intent) {
        Objects.requireNonNull(intent, "intent");
        List<ModelCapabilities> candidates = candidates(intent);
        if (candidates.isEmpty()) {
            throw new NoCapableModelException(intent.modality(),
                    List.of("No registered " + intent.modality() + " model matches the request"
                            + preferredSuffix(intent.context())));
        }
        List<GenerationPlan> feasible = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (ModelCapabilities model : candidates) {
            ConstraintReport constraints = constraintAnalyzer.analyze(intent, model);
            if (!constraints.supported()) {
                failures.addAll(constraints.problems().stream()
                        .map(problem -> model.key() + ": " + problem)
                        .toList());
                continue;
            }
            try {
                feasible.add(buildPlan(intent, model, constraints));
            } catch (PlanningException exception) {
                failures.add(model.key() + ": " + exception.getMessage());
            }
        }
        if (feasible.isEmpty()) {
            throw new NoCapableModelException(intent.modality(), failures);
        }
        return modelSelector.select(intent, List.copyOf(feasible));
    }

    @Override
    public PlanningAssessment assess(MediaIntent intent) {
        Objects.requireNonNull(intent, "intent");
        List<ModelAssessment> assessments = new ArrayList<>();
        for (ModelCapabilities model : registry.byModality(intent.modality())) {
            ConstraintReport constraints = constraintAnalyzer.analyze(intent, model);
            CostEstimate estimate = costEstimator.baseline(intent, model);
            if (constraints.supported()) {
                try {
                    GenerationPlan plan = buildPlan(intent, model, constraints);
                    constraints = plan.core().constraints();
                    estimate = plan.cost();
                } catch (PlanningException exception) {
                    List<ConstraintFinding> findings = new ArrayList<>(constraints.findings());
                    findings.add(ConstraintFinding.unsupported(
                            ConstraintKind.OTHER, exception.getMessage(),
                            "plan", "infeasible", "Relax the policy or choose another model"));
                    constraints = new ConstraintReport(findings);
                }
            }
            assessments.add(new ModelAssessment(model, constraints, estimate));
        }
        assessments.sort(Comparator
                .comparing(ModelAssessment::feasible).reversed()
                .thenComparing(assessment -> assessment.estimate().actual()));
        return new PlanningAssessment(intent, assessments);
    }

    @Override
    public CapabilityRegistry capabilities() {
        return registry;
    }


    private List<ModelCapabilities> candidates(MediaIntent intent) {
        RequestContext context = intent.context();
        String preferredProvider = context.attribute(RequestContext.PREFERRED_PROVIDER, "");
        String preferredModel = context.attribute(RequestContext.PREFERRED_MODEL, "");
        return registry.byModality(intent.modality()).stream()
                .filter(model -> preferredProvider.isBlank()
                        || model.providerId().equals(preferredProvider))
                .filter(model -> preferredModel.isBlank()
                        || model.modelId().equals(preferredModel))
                .toList();
    }

    private static String preferredSuffix(RequestContext context) {
        String provider = context.attribute(RequestContext.PREFERRED_PROVIDER, "");
        String model = context.attribute(RequestContext.PREFERRED_MODEL, "");
        if (provider.isBlank() && model.isBlank()) {
            return "";
        }
        return " (preferred provider=" + provider + ", model=" + model + ")";
    }

    private GenerationPlan buildPlan(
            MediaIntent intent, ModelCapabilities model, ConstraintReport constraints) {
        return switch (intent) {
            case VideoIntent video -> buildVideo(video, model, constraints);
            case AudioIntent audio -> buildAudio(audio, model, constraints);
            case ImageIntent image -> buildImage(image, model, constraints);
            case VectorIntent vector -> buildVector(vector, model, constraints);
        };
    }

    private GenerationPlan buildVideo(
            VideoIntent intent, ModelCapabilities model, ConstraintReport constraints) {
        VideoCapability capability = model.video().orElseThrow(
                () -> new PlanningException("Model " + model.key() + " has no video capability"));
        TemporalCompressionSolver.TemporalPlan timing = temporalSolver.solve(
                intent.targetDuration(), capability.durationRange(), intent.context().compressionPolicy());
        FormatSolver.VideoFormats formats = formatSolver.solve(intent, capability);
        AssetHarmonizer.VideoAssets assets = assetHarmonizer.harmonizeVideo(intent, capability);
        boolean temporal = timing.segments().size() > 1
                || timing.segments().stream().anyMatch(segment -> segment.stretchFactor() > 1.0 + EPSILON);
        PromptPlan prompt = promptPlan(intent, temporal);

        List<GenerationSegment> segments = new ArrayList<>(timing.segments().size());
        for (TemporalCompressionSolver.SegmentTiming segmentTiming : timing.segments()) {
            segments.add(new GenerationSegment(
                    segmentTiming.index(),
                    timing.segments().size() == 1 ? "video" : "video-" + (segmentTiming.index() + 1),
                    prompt.compressedPrompt(),
                    segmentTiming.outputDuration(),
                    segmentTiming.generatedDuration(),
                    segmentTiming.stretchFactor(),
                    assets.forSegment(segmentTiming.index(), timing.segments().size()),
                    videoParameters(formats.generated(), segmentTiming.generatedDuration())));
        }

        Duration generated = timing.totalGeneratedDuration();
        CostEstimate cost = costEstimator.actual(intent, model, segments);
        ensureBudget(intent, cost);
        List<Degradation> degradations = merge(
                timing.degradations(), formats.degradations(), assets.degradations(),
                promptDegradations(prompt));
        List<PostProcessOperation> postProcessing = mergeOperations(
                formats.operations(), timing.postProcessing());
        PlanCore core = core(intent, model, constraints, prompt, cost, degradations);
        return new VideoGenerationPlan(
                core, segments, intent.targetDuration(), generated,
                overallStretch(intent.targetDuration(), generated),
                formats.generated(), formats.target(), postProcessing);
    }

    private GenerationPlan buildAudio(
            AudioIntent intent, ModelCapabilities model, ConstraintReport constraints) {
        AudioCapability capability = model.audio().orElseThrow(
                () -> new PlanningException("Model " + model.key() + " has no audio capability"));
        CompressionPolicy policy = intent.context().compressionPolicy();
        TemporalCompressionSolver.TemporalPlan timing = temporalSolver.solve(
                intent.targetDuration(), capability.durationRange(), policy);
        int textSegments = (int) ceilDiv(intent.text().length(), capability.maxCharacters());
        int segmentCount = Math.max(timing.segments().size(), textSegments);
        if (segmentCount > policy.maxSegments()) {
            throw new PlanningException("Audio request requires " + segmentCount
                    + " segments but the policy allows " + policy.maxSegments());
        }
        if (segmentCount > timing.segments().size()) {
            if (!policy.recursiveSplitActive()) {
                throw new PlanningException("Splitting text requires recursive splitting");
            }
            timing = audioTimingsForCount(
                    intent.targetDuration(), capability.durationRange(), policy, segmentCount);
        }
        FormatSolver.AudioFormats formats = formatSolver.solve(intent, capability);
        AssetHarmonizer.AudioAssets assets = assetHarmonizer.harmonizeAudio(intent, capability);
        PromptPlan prompt = PromptPlan.unchanged(intent.text(), "");
        List<String> chunks = TextPartitioner.partition(intent.text(), segmentCount);

        List<GenerationSegment> segments = new ArrayList<>(segmentCount);
        for (int index = 0; index < segmentCount; index++) {
            TemporalCompressionSolver.SegmentTiming timingSegment = timing.segments().get(index);
            segments.add(new GenerationSegment(
                    index,
                    segmentCount == 1 ? "speech" : "speech-" + (index + 1),
                    chunks.get(index),
                    timingSegment.outputDuration(),
                    timingSegment.generatedDuration(),
                    timingSegment.stretchFactor(),
                    assets.references(),
                    audioParameters(formats.generated(), timingSegment.generatedDuration())));
        }

        Duration generated = timing.totalGeneratedDuration();
        CostEstimate cost = costEstimator.actual(intent, model, segments);
        ensureBudget(intent, cost);
        List<Degradation> degradations = new ArrayList<>();
        degradations.addAll(timing.degradations());
        degradations.addAll(formats.degradations());
        degradations.addAll(assets.degradations());
        if (textSegments > 1) {
            degradations.add(new Degradation(
                    Degradation.Type.TEXT_SPLIT,
                    "Speech text exceeded the per-request character limit and was split",
                    intent.text().length() + " characters",
                    textSegments + " segment(s)"));
        }
        List<PostProcessOperation> postProcessing = mergeOperations(
                formats.operations(), timing.postProcessing());
        PlanCore core = core(intent, model, constraints, prompt, cost, degradations);
        return new AudioGenerationPlan(
                core, segments, intent.targetDuration(), generated,
                overallStretch(intent.targetDuration(), generated),
                formats.generated(), formats.target(), postProcessing);
    }

    private GenerationPlan buildImage(
            ImageIntent intent, ModelCapabilities model, ConstraintReport constraints) {
        ImageCapability capability = model.image().orElseThrow(
                () -> new PlanningException("Model " + model.key() + " has no image capability"));
        CompressionPolicy policy = intent.context().compressionPolicy();
        FormatSolver.ImageFormats formats = formatSolver.solve(intent, capability);
        AssetHarmonizer.ImageAssets assets = assetHarmonizer.harmonizeImage(intent, capability);
        PromptPlan prompt = promptPlan(intent, false);

        List<Integer> batchSizes = batchSizes(intent.format().count(), capability.maxBatchSize());
        if (batchSizes.size() > policy.maxSegments()) {
            throw new PlanningException("Image request requires " + batchSizes.size()
                    + " batches but the policy allows " + policy.maxSegments());
        }
        List<GenerationSegment> segments = new ArrayList<>(batchSizes.size());
        for (int index = 0; index < batchSizes.size(); index++) {
            int batchSize = batchSizes.get(index);
            segments.add(new GenerationSegment(
                    index,
                    batchSizes.size() == 1 ? "image" : "image-batch-" + (index + 1),
                    prompt.compressedPrompt(),
                    Duration.ZERO,
                    Duration.ZERO,
                    1.0,
                    assets.references(),
                    imageParameters(formats.generated(), batchSize)));
        }

        CostEstimate cost = costEstimator.actual(intent, model, segments);
        ensureBudget(intent, cost);
        List<Degradation> degradations = new ArrayList<>();
        degradations.addAll(formats.degradations());
        degradations.addAll(assets.degradations());
        degradations.addAll(promptDegradations(prompt));
        if (batchSizes.size() > 1) {
            degradations.add(new Degradation(
                    Degradation.Type.BATCH_SPLIT,
                    "Image request was split into " + batchSizes.size() + " provider batches",
                    Integer.toString(intent.format().count()),
                    batchSizes.toString()));
        }
        PlanCore core = core(intent, model, constraints, prompt, cost, degradations);
        return new ImageGenerationPlan(
                core, segments, formats.generated(), formats.target(),
                batchSizes, formats.operations());
    }

    private GenerationPlan buildVector(
            VectorIntent intent, ModelCapabilities model, ConstraintReport constraints) {
        VectorCapability capability = model.vector().orElseThrow(
                () -> new PlanningException("Model " + model.key() + " has no vector capability"));
        CompressionPolicy policy = intent.context().compressionPolicy();
        List<Integer> batchSizes = batchSizes(intent.texts().size(), capability.maxBatchSize());
        if (batchSizes.size() > policy.maxSegments()) {
            throw new PlanningException("Vector request requires " + batchSizes.size()
                    + " batches but the policy allows " + policy.maxSegments());
        }
        PromptPlan prompt = PromptPlan.unchanged(intent.context().prompt(), intent.context().negativePrompt());
        List<GenerationSegment> segments = new ArrayList<>(batchSizes.size());
        for (int index = 0; index < batchSizes.size(); index++) {
            segments.add(new GenerationSegment(
                    index,
                    batchSizes.size() == 1 ? "embedding" : "embedding-batch-" + (index + 1),
                    "embedding batch " + (index + 1) + "/" + batchSizes.size(),
                    Duration.ZERO,
                    Duration.ZERO,
                    1.0,
                    List.of(),
                    vectorParameters(intent)));
        }
        CostEstimate cost = costEstimator.actual(intent, model, segments);
        ensureBudget(intent, cost);
        List<Degradation> degradations = new ArrayList<>();
        if (batchSizes.size() > 1) {
            degradations.add(new Degradation(
                    Degradation.Type.BATCH_SPLIT,
                    "Embedding request was split into " + batchSizes.size() + " provider batches",
                    Integer.toString(intent.texts().size()), batchSizes.toString()));
        }
        PlanCore core = core(intent, model, constraints, prompt, cost, degradations);
        return new VectorGenerationPlan(
                core, segments, intent.texts(), intent.dimensions(), intent.metric(),
                intent.query(), batchSizes);
    }

    private PromptPlan promptPlan(MediaIntent intent, boolean temporalCompression) {
        if (!(intent instanceof VideoIntent) && !(intent instanceof ImageIntent)) {
            return PromptPlan.unchanged(intent.prompt(), intent.context().negativePrompt());
        }
        CompressionPolicy policy = intent.context().compressionPolicy();
        int budget = policy.hasPromptBudget() ? policy.promptBudgetCharacters() : 0;
        return promptCompressor.compress(new PromptCompressionRequest(
                intent.prompt(),
                intent.context().negativePrompt(),
                budget,
                intent.context().mustKeepPhrases(),
                temporalCompression,
                policy.motionCuesActive(),
                policy.preserveNegativePrompt(),
                intent.context().motionCues()));
    }

    private static List<Degradation> promptDegradations(PromptPlan prompt) {
        List<Degradation> degradations = new ArrayList<>();
        if (prompt.truncated() || prompt.compressedCharacters() < prompt.originalCharacters()) {
            degradations.add(new Degradation(
                    Degradation.Type.PROMPT_COMPRESSED,
                    "Prompt exceeded its budget and was compressed",
                    prompt.originalCharacters() + " characters",
                    prompt.compressedCharacters() + " characters"));
        }
        if (!prompt.injectedCues().isEmpty()) {
            degradations.add(new Degradation(
                    Degradation.Type.MOTION_CUES_INJECTED,
                    "Appended developer-supplied motion cues for temporally compressed video",
                    "no motion cues",
                    String.join(", ", prompt.injectedCues())));
        }
        return degradations;
    }

    private static Map<String, String> videoParameters(VideoFormat format, Duration duration) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("durationSeconds", seconds(duration));
        values.put("aspectRatio", format.aspectRatio().asString());
        values.put("resolution", format.resolution().toString());
        values.put("fps", Integer.toString(format.framesPerSecond()));
        values.put("container", format.container());
        values.put("includeAudio", Boolean.toString(format.includeAudio()));
        return Map.copyOf(values);
    }

    private static Map<String, String> audioParameters(AudioFormat format, Duration duration) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("targetDurationSeconds", seconds(duration));
        values.put("sampleRate", Integer.toString(format.sampleRate()));
        values.put("channels", Integer.toString(format.channels()));
        values.put("container", format.container());
        values.put("voiceId", format.voiceId());
        values.put("emotion", format.emotion());
        values.put("speed", Double.toString(format.speed()));
        return Map.copyOf(values);
    }

    private static Map<String, String> imageParameters(ImageFormat format, int batchSize) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("width", Integer.toString(format.resolution().width()));
        values.put("height", Integer.toString(format.resolution().height()));
        values.put("aspectRatio", format.aspectRatio().asString());
        values.put("count", Integer.toString(batchSize));
        values.put("container", format.container());
        return Map.copyOf(values);
    }

    private static Map<String, String> vectorParameters(VectorIntent intent) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("dimensions", Integer.toString(intent.dimensions()));
        values.put("metric", intent.metric().name());
        values.put("query", Boolean.toString(intent.query()));
        return Map.copyOf(values);
    }

    private static PlanCore core(
            MediaIntent intent,
            ModelCapabilities model,
            ConstraintReport constraints,
            PromptPlan prompt,
            CostEstimate cost,
            List<Degradation> degradations) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("cuckoo4j.modality", intent.modality().name());
        attributes.put("cuckoo4j.promptCompressionRatio", Double.toString(prompt.compressionRatio()));
        attributes.put("cuckoo4j.costSavingsRatio", cost.savingsRatio().toPlainString());
        return new PlanCore(
                UUID.randomUUID().toString(),
                intent.intentId(),
                model.providerId(),
                model.modelId(),
                constraints,
                prompt,
                cost,
                degradations,
                attributes);
    }

    private static void ensureBudget(MediaIntent intent, CostEstimate cost) {
        CostBudget budget = intent.context().budget();
        if (budget.isUnlimited()) {
            return;
        }
        if (!budget.currency().equalsIgnoreCase(cost.currency()) && cost.actual().signum() > 0) {
            throw new PlanningException("Cost estimate currency " + cost.currency()
                    + " cannot be compared with budget currency " + budget.currency());
        }
        if (!budget.allows(cost.actual())) {
            throw new PlanningException("Estimated cost " + cost.actual().toPlainString() + " "
                    + cost.currency() + " exceeds the request budget "
                    + budget.maxAmount().orElseThrow().toPlainString() + " " + budget.currency());
        }
    }

    private static TemporalCompressionSolver.TemporalPlan audioTimingsForCount(
            Duration target, DurationRange range, CompressionPolicy policy, int count) {
        if (count < 1) {
            throw new IllegalArgumentException("count must be positive");
        }
        long targetMillis = target.toMillis();
        long maxMillis = range.max().toMillis();
        long minMillis = range.min().toMillis();
        long base = targetMillis / count;
        long remainder = targetMillis % count;
        List<TemporalCompressionSolver.SegmentTiming> timings = new ArrayList<>(count);
        long totalGenerated = 0L;
        boolean stretched = false;
        boolean trimmed = false;

        for (int index = 0; index < count; index++) {
            long outputMillis = Math.max(1L, base + (index < remainder ? 1L : 0L));
            long generatedMillis;
            double factor;
            if (outputMillis > maxMillis) {
                if (!policy.temporalStretchActive()) {
                    throw new PlanningException("Audio segment " + index
                            + " exceeds the model maximum duration and stretching is disabled");
                }
                factor = outputMillis / (double) maxMillis;
                if (factor > policy.maxSlowdownFactor() + EPSILON) {
                    throw new PlanningException("Audio segment " + index + " requires a "
                            + factor + "x slow-down, above the policy cap");
                }
                generatedMillis = maxMillis;
                stretched = true;
            } else {
                generatedMillis = Math.max(minMillis, snapUpMillis(outputMillis, range));
                if (generatedMillis > maxMillis) {
                    generatedMillis = maxMillis;
                }
                if (generatedMillis < outputMillis) {
                    if (!policy.temporalStretchActive()) {
                        throw new PlanningException("Audio segment " + index
                                + " needs stretching but stretching is disabled");
                    }
                    factor = outputMillis / (double) generatedMillis;
                    if (factor > policy.maxSlowdownFactor() + EPSILON) {
                        throw new PlanningException("Audio segment " + index + " requires a "
                                + factor + "x slow-down, above the policy cap");
                    }
                    stretched = true;
                } else {
                    factor = 1.0;
                    if (generatedMillis > outputMillis) {
                        trimmed = true;
                    }
                }
            }
            if (generatedMillis < minMillis || generatedMillis > maxMillis) {
                throw new PlanningException("Audio segment " + index + " is outside the model range");
            }
            timings.add(new TemporalCompressionSolver.SegmentTiming(
                    index, Duration.ofMillis(outputMillis), Duration.ofMillis(generatedMillis), factor));
            totalGenerated += generatedMillis;
        }

        List<Degradation> degradations = new ArrayList<>();
        degradations.add(new Degradation(
                Degradation.Type.DURATION_SPLIT,
                "Split audio across " + count + " provider calls",
                "requested " + target, count + " segments"));
        if (stretched) {
            degradations.add(new Degradation(
                    Degradation.Type.DURATION_STRETCHED,
                    "Stretched audio segments to the requested duration",
                    "generated " + Duration.ofMillis(totalGenerated), "output " + target));
        }
        if (trimmed) {
            degradations.add(new Degradation(
                    Degradation.Type.DURATION_TRIMMED,
                    "Trimmed rounded audio segment durations to the exact target",
                    "generated segments", "output " + target));
        }
        List<PostProcessOperation> operations = count > 1 || stretched || trimmed
                ? List.of(new PostProcessOperation.Trim(Duration.ZERO, target))
                : List.of();
        double overall = targetMillis / (double) Math.max(1L, totalGenerated);
        return new TemporalCompressionSolver.TemporalPlan(
                target, timings, overall, operations, degradations);
    }

    private static long snapUpMillis(long value, DurationRange range) {
        long snapped = range.snapUp(Duration.ofMillis(value)).toMillis();
        return snapped < value ? range.max().toMillis() : snapped;
    }

    private static List<Integer> batchSizes(int total, int maxBatch) {
        List<Integer> sizes = new ArrayList<>();
        int remaining = total;
        while (remaining > 0) {
            int size = Math.min(maxBatch, remaining);
            sizes.add(size);
            remaining -= size;
        }
        return List.copyOf(sizes);
    }

    private static double overallStretch(Duration target, Duration generated) {
        if (generated.isZero()) {
            return 1.0;
        }
        return target.toMillis() / (double) generated.toMillis();
    }

    private static String seconds(Duration duration) {
        return String.format(Locale.ROOT, "%.3f", duration.toMillis() / 1000.0);
    }

    private static long ceilDiv(long dividend, long divisor) {
        if (divisor <= 0) {
            return 1;
        }
        return (dividend + divisor - 1) / divisor;
    }

    private static List<Degradation> merge(
            List<Degradation> first,
            List<Degradation> second,
            List<Degradation> third,
            List<Degradation> fourth) {
        List<Degradation> merged = new ArrayList<>(
                first.size() + second.size() + third.size() + fourth.size());
        merged.addAll(first);
        merged.addAll(second);
        merged.addAll(third);
        merged.addAll(fourth);
        return List.copyOf(merged);
    }

    private static List<PostProcessOperation> mergeOperations(
            List<PostProcessOperation> first, List<PostProcessOperation> second) {
        List<PostProcessOperation> merged = new ArrayList<>(first.size() + second.size());
        merged.addAll(first);
        merged.addAll(second);
        return List.copyOf(merged);
    }
}