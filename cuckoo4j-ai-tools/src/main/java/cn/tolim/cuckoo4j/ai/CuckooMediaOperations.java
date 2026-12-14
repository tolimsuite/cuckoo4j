package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.CuckooException;
import cn.tolim.cuckoo4j.contract.error.NoCapableModelException;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Framework-neutral media operations behind cuckoo4j's agent tool adapters.
 *
 * <p>Every method returns the deterministic JSON view used by LangChain4j and AgentScope. Invalid
 * arguments and normalized cuckoo4j failures become JSON error objects; unexpected runtime
 * failures are not swallowed. Generation is always checked against a
 * {@link CostApprovalPolicy} after planning and before provider execution.</p>
 *
 * <p>Planning methods retain plans in a short-lived {@link PlanStore}. An agent can therefore
 * present a plan, obtain approval outside the model context and call
 * {@link #executePlan(String)} to execute exactly the approved plan. Successful execution removes
 * the plan, preventing accidental duplicate execution.</p>
 *
 * <p>Generation tools accept an optional explicit request key. A key is bound to the tool name
 * and request arguments and provides process-local at-most-once semantics: a duplicate call waits
 * for or replays the first result, including provider failures that may already have incurred a
 * charge. Retrying an ambiguous provider failure requires a new key. Deployments with multiple
 * processes should add a shared gateway-level idempotency mechanism.</p>
 */
public final class CuckooMediaOperations {

    private static final int DEFAULT_VIDEO_FPS = 24;
    private static final int DEFAULT_AUDIO_SAMPLE_RATE = 24_000;
    private static final Resolution IMAGE_BOX = new Resolution(1024, 1024);

    private final PlanningEngine planner;
    private final GenerationPipeline pipeline;
    private final CostApprovalPolicy approvalPolicy;
    private final ReferenceAccessPolicy referenceAccessPolicy;
    private final PlanStore planStore;
    private final IdempotencyCache idempotency;
    private final Set<String> executingPlans = ConcurrentHashMap.newKeySet();

    /**
     * Creates operations that deny non-zero-cost generation by default.
     *
     * @param planner  planning engine
     * @param pipeline generation pipeline
     */
    public CuckooMediaOperations(PlanningEngine planner, GenerationPipeline pipeline) {
        this(planner, pipeline, CostApprovalPolicy.freeOnly(),
                ReferenceAccessPolicy.remoteOnly());
    }

    /**
     * Creates operations with an explicit approval policy.
     *
     * @param planner        planning engine
     * @param pipeline       generation pipeline
     * @param approvalPolicy policy consulted before provider execution
     */
    public CuckooMediaOperations(
            PlanningEngine planner, GenerationPipeline pipeline, CostApprovalPolicy approvalPolicy) {
        this(planner, pipeline, approvalPolicy, ReferenceAccessPolicy.remoteOnly());
    }

    /**
     * Creates operations with explicit cost and reference policies.
     *
     * @param planner               planning engine
     * @param pipeline              generation pipeline
     * @param approvalPolicy        policy consulted before provider execution
     * @param referenceAccessPolicy policy applied to references parsed from tool options
     */
    public CuckooMediaOperations(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy) {
        this(planner, pipeline, approvalPolicy, referenceAccessPolicy, new InMemoryPlanStore());
    }

    /**
     * Creates operations with an explicit plan store.
     *
     * @param planner               planning engine
     * @param pipeline              generation pipeline
     * @param approvalPolicy        policy consulted before provider execution
     * @param referenceAccessPolicy policy applied to references parsed from tool options
     * @param planStore             short-lived plan store
     */
    public CuckooMediaOperations(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy,
            PlanStore planStore) {
        this(planner, pipeline, approvalPolicy, referenceAccessPolicy, planStore,
                new IdempotencyCache());
    }

    CuckooMediaOperations(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy,
            PlanStore planStore,
            IdempotencyCache idempotency) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.approvalPolicy = Objects.requireNonNull(approvalPolicy, "approvalPolicy");
        this.referenceAccessPolicy = Objects.requireNonNull(
                referenceAccessPolicy, "referenceAccessPolicy");
        this.planStore = Objects.requireNonNull(planStore, "planStore");
        this.idempotency = Objects.requireNonNull(idempotency, "idempotency");
    }

    /**
     * Plans a video and stores the plan for later approved execution.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   display aspect ratio; blank defaults to 16:9
     * @param resolution    output resolution; blank defaults to 720p
     * @return compact JSON plan summary or error
     */
    public String planVideo(
            String prompt, int targetSeconds, String aspectRatio, String resolution) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("planVideo", () -> {
            GenerationPlan plan = remember(planner.plan(
                    videoIntent(prompt, targetSeconds, aspectRatio, resolution, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planVideoWithOptions(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            String optionsJson) {
        return safe("planVideoWithOptions", () -> {
            CuckooToolOptions options = options(optionsJson);
            GenerationPlan plan = remember(planner.plan(
                    videoIntent(prompt, targetSeconds, aspectRatio, resolution, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planAudio(String text, int targetSeconds, String voiceId) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("planAudio", () -> {
            GenerationPlan plan = remember(planner.plan(
                    audioIntent(text, targetSeconds, voiceId, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planAudioWithOptions(
            String text, int targetSeconds, String voiceId, String optionsJson) {
        return safe("planAudioWithOptions", () -> {
            CuckooToolOptions options = options(optionsJson);
            GenerationPlan plan = remember(planner.plan(
                    audioIntent(text, targetSeconds, voiceId, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planImage(String prompt, int count, String aspectRatio) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("planImage", () -> {
            GenerationPlan plan = remember(planner.plan(
                    imageIntent(prompt, count, aspectRatio, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planImageWithOptions(
            String prompt, int count, String aspectRatio, String optionsJson) {
        return safe("planImageWithOptions", () -> {
            CuckooToolOptions options = options(optionsJson);
            GenerationPlan plan = remember(planner.plan(
                    imageIntent(prompt, count, aspectRatio, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planVector(
            List<String> texts, int dimensions, String metric, String optionsJson) {
        return safe("planVector", () -> {
            CuckooToolOptions options = options(optionsJson);
            GenerationPlan plan = remember(planner.plan(
                    vectorIntent(texts, dimensions, metric, options)), options);
            return CuckooJson.toJson(plan, options.detail());
        });
    }

    public String planVector(
            String textsCsv, int dimensions, String metric, String optionsJson) {
        return planVector(legacyTexts(textsCsv), dimensions, metric, optionsJson);
    }

    public String assessVideo(
            String prompt, int targetSeconds, String aspectRatio, String resolution) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("assessVideo", () -> CuckooJson.toJson(planner.assess(
                videoIntent(prompt, targetSeconds, aspectRatio, resolution, options)),
                options.detail()));
    }

    public String assessAudio(
            String text, int targetSeconds, String voiceId, String optionsJson) {
        return safe("assessAudio", () -> {
            CuckooToolOptions options = options(optionsJson);
            return CuckooJson.toJson(planner.assess(
                    audioIntent(text, targetSeconds, voiceId, options)), options.detail());
        });
    }

    public String assessImage(
            String prompt, int count, String aspectRatio, String optionsJson) {
        return safe("assessImage", () -> {
            CuckooToolOptions options = options(optionsJson);
            return CuckooJson.toJson(planner.assess(
                    imageIntent(prompt, count, aspectRatio, options)), options.detail());
        });
    }

    public String assessVector(
            List<String> texts, int dimensions, String metric, String optionsJson) {
        return safe("assessVector", () -> {
            CuckooToolOptions options = options(optionsJson);
            return CuckooJson.toJson(planner.assess(
                    vectorIntent(texts, dimensions, metric, options)), options.detail());
        });
    }

    public String assessVector(
            String textsCsv, int dimensions, String metric, String optionsJson) {
        return assessVector(legacyTexts(textsCsv), dimensions, metric, optionsJson);
    }

    /**
     * Generates a video without an idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   display aspect ratio; blank defaults to 16:9
     * @param resolution    output resolution; blank defaults to 720p
     * @return compact JSON result or error
     */
    public String generateVideo(
            String prompt, int targetSeconds, String aspectRatio, String resolution) {
        return generateVideo(prompt, targetSeconds, aspectRatio, resolution, null);
    }

    /**
     * Generates a video with an optional explicit idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   display aspect ratio; blank defaults to 16:9
     * @param resolution    output resolution; blank defaults to 720p
     * @param requestKey    optional idempotency key
     * @return compact JSON result or error
     */
    public String generateVideo(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            String requestKey) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("generateVideo", () -> {
            String fingerprint = IdempotencyCache.fingerprint(
                    "generateVideo", prompt, Integer.toString(targetSeconds), aspectRatio,
                    resolution);
            return idempotency.execute("generateVideo", requestKey, fingerprint,
                    () -> errorJson("generateVideo",
                            () -> execute("generateVideo",
                                    videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                                            options),
                                    options)));
        });
    }

    public String generateVideoWithOptions(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            String optionsJson) {
        return generateVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson, null);
    }

    public String generateVideoWithOptions(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            String optionsJson,
            String requestKey) {
        return safe("generateVideoWithOptions", () -> {
            CuckooToolOptions options = options(optionsJson);
            String fingerprint = IdempotencyCache.fingerprint(
                    "generateVideoWithOptions", prompt, Integer.toString(targetSeconds),
                    aspectRatio, resolution, optionsJson);
            return idempotency.execute("generateVideoWithOptions", requestKey, fingerprint,
                    () -> errorJson("generateVideoWithOptions",
                            () -> execute("generateVideoWithOptions",
                                    videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                                            options),
                                    options)));
        });
    }

    public String generateAudio(String text, int targetSeconds, String voiceId) {
        return generateAudio(text, targetSeconds, voiceId, null);
    }

    public String generateAudio(
            String text, int targetSeconds, String voiceId, String requestKey) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("generateAudio", () -> {
            String fingerprint = IdempotencyCache.fingerprint(
                    "generateAudio", text, Integer.toString(targetSeconds), voiceId);
            return idempotency.execute("generateAudio", requestKey, fingerprint,
                    () -> errorJson("generateAudio",
                            () -> execute("generateAudio",
                                    audioIntent(text, targetSeconds, voiceId, options), options)));
        });
    }

    public String generateAudioWithOptions(
            String text, int targetSeconds, String voiceId, String optionsJson) {
        return generateAudioWithOptions(text, targetSeconds, voiceId, optionsJson, null);
    }

    public String generateAudioWithOptions(
            String text,
            int targetSeconds,
            String voiceId,
            String optionsJson,
            String requestKey) {
        return safe("generateAudioWithOptions", () -> {
            CuckooToolOptions options = options(optionsJson);
            String fingerprint = IdempotencyCache.fingerprint(
                    "generateAudioWithOptions", text, Integer.toString(targetSeconds), voiceId,
                    optionsJson);
            return idempotency.execute("generateAudioWithOptions", requestKey, fingerprint,
                    () -> errorJson("generateAudioWithOptions",
                            () -> execute("generateAudioWithOptions",
                                    audioIntent(text, targetSeconds, voiceId, options), options)));
        });
    }

    public String generateImage(String prompt, int count, String aspectRatio) {
        return generateImage(prompt, count, aspectRatio, null);
    }

    public String generateImage(
            String prompt, int count, String aspectRatio, String requestKey) {
        CuckooToolOptions options = CuckooToolOptions.defaults();
        return safe("generateImage", () -> {
            String fingerprint = IdempotencyCache.fingerprint(
                    "generateImage", prompt, Integer.toString(count), aspectRatio);
            return idempotency.execute("generateImage", requestKey, fingerprint,
                    () -> errorJson("generateImage",
                            () -> execute("generateImage",
                                    imageIntent(prompt, count, aspectRatio, options), options)));
        });
    }

    public String generateImageWithOptions(
            String prompt, int count, String aspectRatio, String optionsJson) {
        return generateImageWithOptions(prompt, count, aspectRatio, optionsJson, null);
    }

    public String generateImageWithOptions(
            String prompt,
            int count,
            String aspectRatio,
            String optionsJson,
            String requestKey) {
        return safe("generateImageWithOptions", () -> {
            CuckooToolOptions options = options(optionsJson);
            String fingerprint = IdempotencyCache.fingerprint(
                    "generateImageWithOptions", prompt, Integer.toString(count), aspectRatio,
                    optionsJson);
            return idempotency.execute("generateImageWithOptions", requestKey, fingerprint,
                    () -> errorJson("generateImageWithOptions",
                            () -> execute("generateImageWithOptions",
                                    imageIntent(prompt, count, aspectRatio, options), options)));
        });
    }

    /**
     * Executes an earlier plan, applying the current approval policy to that exact plan.
     *
     * @param planId plan identifier returned by a planning or generation tool
     * @return compact JSON result, approval-required error or plan-not-found error
     */
    public String executePlan(String planId) {
        return executePlan(planId, null);
    }

    /**
     * Executes an earlier plan with an optional explicit idempotency key.
     *
     * @param planId     plan identifier returned by a planning or generation tool
     * @param requestKey optional idempotency key
     * @return compact JSON result or error
     */
    public String executePlan(String planId, String requestKey) {
        return safe("executePlan", () -> {
            String id = requireText(planId, "planId");
            String fingerprint = IdempotencyCache.fingerprint("executePlan", id);
            return idempotency.execute("executePlan", requestKey, fingerprint,
                    () -> errorJson("executePlan", () -> executeStored("executePlan", id)));
        });
    }

    public String capabilities() {
        return safe("capabilities", () -> CuckooJson.toJson(planner.capabilities()));
    }

    public String costReport() {
        return safe("costReport", () -> CuckooJson.toJson(pipeline.costReport()));
    }

    private GenerationPlan remember(GenerationPlan plan, CuckooToolOptions options) {
        planStore.save(plan, options.detail());
        return plan;
    }

    private String execute(String tool, MediaIntent intent, CuckooToolOptions options) {
        GenerationPlan plan = remember(planner.plan(intent), options);
        CostApprovalPolicy.Decision decision = approvalPolicy.decide(plan);
        if (decision == null || !decision.approved()) {
            return CuckooJson.approvalRequired(
                    tool, plan, decision == null ? "" : decision.reason());
        }
        PipelineResult result = pipeline.execute(plan);
        planStore.remove(plan.planId());
        return CuckooJson.toJson(result, options.detail());
    }

    private String executeStored(String tool, String planId) {
        if (!executingPlans.add(planId)) {
            return CuckooJson.error(tool, "PLAN_IN_USE",
                    "Plan " + planId + " is already being executed");
        }
        try {
            Optional<PlanStore.Entry> stored = planStore.get(planId);
            if (stored.isEmpty()) {
                return CuckooJson.error(tool, "PLAN_NOT_FOUND",
                        "Plan " + planId + " is unknown, expired or already executed");
            }
            PlanStore.Entry entry = stored.get();
            GenerationPlan plan = entry.plan();
            CostApprovalPolicy.Decision decision = approvalPolicy.decide(plan);
            if (decision == null || !decision.approved()) {
                return CuckooJson.approvalRequired(
                        tool, plan, decision == null ? "" : decision.reason());
            }
            PipelineResult result = pipeline.execute(plan);
            planStore.remove(planId);
            return CuckooJson.toJson(result, entry.detail());
        } finally {
            executingPlans.remove(planId);
        }
    }

    private static VideoIntent videoIntent(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            CuckooToolOptions options) {
        String text = requireText(prompt, "prompt");
        int seconds = requirePositive(targetSeconds, "targetSeconds");
        AspectRatio ratio = aspectRatio(aspectRatio, AspectRatio.WIDESCREEN_16_9);
        Resolution pixels = resolution(resolution);
        return new VideoIntent(options.applyTo(context(text)), Duration.ofSeconds(seconds),
                VideoFormat.mp4(ratio, pixels, DEFAULT_VIDEO_FPS, false));
    }

    private static AudioIntent audioIntent(
            String text, int targetSeconds, String voiceId, CuckooToolOptions options) {
        String speech = requireText(text, "text");
        int seconds = requirePositive(targetSeconds, "targetSeconds");
        AudioFormat format = AudioFormat.wav(DEFAULT_AUDIO_SAMPLE_RATE)
                .withVoice(voiceId == null ? "" : voiceId, "");
        return new AudioIntent(
                options.applyTo(context(speech)), Duration.ofSeconds(seconds), format);
    }

    private static ImageIntent imageIntent(
            String prompt, int count, String aspectRatio, CuckooToolOptions options) {
        String text = requireText(prompt, "prompt");
        int images = requirePositive(count, "count");
        AspectRatio ratio = aspectRatio(aspectRatio, AspectRatio.SQUARE);
        Resolution pixels = ratio.resolveWithin(IMAGE_BOX);
        return new ImageIntent(options.applyTo(context(text)),
                new ImageFormat(ratio, pixels, images, "png"));
    }

    private static VectorIntent vectorIntent(
            List<String> texts, int dimensions, String metric, CuckooToolOptions options) {
        List<String> embeddings = requireTexts(texts);
        int size = requirePositive(dimensions, "dimensions");
        DistanceMetric distance = distanceMetric(metric);
        RequestContext context = options.applyTo(RequestContext.of(""));
        return new VectorIntent(context, embeddings, size, distance, false);
    }

    private static List<String> legacyTexts(String textsCsv) {
        String value = requireText(textsCsv, "textsCsv");
        List<String> texts = new ArrayList<>();
        for (String part : value.split(",", -1)) {
            String text = part.trim();
            if (text.isEmpty()) {
                throw new IllegalArgumentException("textsCsv must not contain blank texts");
            }
            texts.add(text);
        }
        return List.copyOf(texts);
    }

    private static List<String> requireTexts(List<String> values) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("texts must contain at least one text");
        }
        List<String> texts = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            String text = values.get(index);
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("texts[" + index + "] must not be blank");
            }
            texts.add(text);
        }
        return List.copyOf(texts);
    }

    private static DistanceMetric distanceMetric(String value) {
        String normalized = requireText(value, "metric").trim().toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        try {
            return DistanceMetric.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown metric '" + value + "'; expected one of "
                    + List.of(DistanceMetric.values()));
        }
    }

    private static RequestContext context(String prompt) {
        return RequestContext.of(prompt).withCompressionPolicy(CompressionPolicy.balanced());
    }

    private static AspectRatio aspectRatio(String value, AspectRatio fallback) {
        return value == null || value.isBlank() ? fallback : AspectRatio.parse(value);
    }

    private static Resolution resolution(String value) {
        if (value == null || value.isBlank()) {
            return Resolution.HD_720;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "720", "720p", "hd", "hd720" -> Resolution.HD_720;
            case "1080", "1080p", "fhd", "fullhd", "full-hd" -> Resolution.FHD_1080;
            default -> Resolution.parse(normalized);
        };
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static int requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private CuckooToolOptions options(String json) {
        CuckooToolOptions options = CuckooToolOptions.parse(json);
        options.references().forEach(referenceAccessPolicy::check);
        return options;
    }

    private static String safe(String tool, Supplier<String> action) {
        return errorJson(tool, action);
    }

    private static String errorJson(String tool, Supplier<String> action) {
        try {
            return action.get();
        } catch (IllegalArgumentException exception) {
            return CuckooJson.error(tool, "INVALID_ARGUMENT", exception.getMessage());
        } catch (NoCapableModelException exception) {
            return CuckooJson.error(tool, "NO_CAPABLE_MODEL", exception.getMessage(),
                    exception.findings());
        } catch (PlanningException exception) {
            return CuckooJson.error(tool, "PLANNING_FAILED", exception.getMessage());
        } catch (ProviderException exception) {
            return CuckooJson.error(tool, "PROVIDER_FAILED", providerMessage(exception));
        } catch (CuckooException exception) {
            return CuckooJson.error(tool, "EXECUTION_FAILED", exception.getMessage());
        }
    }

    private static String providerMessage(ProviderException exception) {
        ProviderFailure failure = exception.failure();
        String retryable = failure.retryable() ? " (retryable)" : "";
        return failure.category().name() + ": " + failure.message() + retryable;
    }
}
