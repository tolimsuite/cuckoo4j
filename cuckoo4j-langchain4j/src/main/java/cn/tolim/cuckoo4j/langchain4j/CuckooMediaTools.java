package cn.tolim.cuckoo4j.langchain4j;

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
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * LangChain4j tools for planning, assessing and generating cuckoo4j media.
 *
 * <p>Pass one instance to {@code AiServices.tools(...)} so an LLM can inspect capabilities,
 * produce an auditable plan or execute it. Every tool returns compact JSON. Invalid arguments and
 * normalized cuckoo4j failures are returned as JSON error objects instead of aborting the LLM tool
 * loop; unexpected runtime failures are not swallowed.</p>
 *
 * <p>Advanced tools accept a developer- or LLM-supplied options JSON described by
 * {@link CuckooToolOptions}. Simple tools use {@link CuckooToolOptions#defaults()}. No tool and no
 * option field contains generated prompt text: prompts are always explicit arguments.</p>
 *
 * <p>Generation tools consult a {@link CostApprovalPolicy} after planning and before calling the
 * provider. The two-argument constructor uses {@link CostApprovalPolicy#freeOnly()}, so paid plans
 * are not executed unless the developer supplies an explicit policy such as
 * {@link CostApprovalPolicy#allowAll()} or a custom human-approval implementation. Planning and
 * assessment tools are never gated.</p>
 *
 * <p>No API key or provider credential is ever included in a tool result.</p>
 */
public final class CuckooMediaTools {

    private static final int DEFAULT_VIDEO_FPS = 24;
    private static final int DEFAULT_AUDIO_SAMPLE_RATE = 24_000;
    private static final Resolution IMAGE_BOX = new Resolution(1024, 1024);

    private final PlanningEngine planner;
    private final GenerationPipeline pipeline;
    private final CostApprovalPolicy approvalPolicy;

    /**
     * Creates the tool set with the safe default approval policy.
     *
     * <p>Equivalent to {@code new CuckooMediaTools(planner, pipeline,
     * CostApprovalPolicy.freeOnly())}: generation plans with a non-zero estimated actual cost are
     * denied until a developer supplies a policy that allows them.</p>
     *
     * @param planner  planning engine, must not be null
     * @param pipeline generation pipeline used to execute plans, must not be null
     */
    public CuckooMediaTools(PlanningEngine planner, GenerationPipeline pipeline) {
        this(planner, pipeline, CostApprovalPolicy.freeOnly());
    }

    /**
     * Creates the tool set with an explicit cost approval policy.
     *
     * @param planner        planning engine, must not be null
     * @param pipeline       generation pipeline used to execute plans, must not be null
     * @param approvalPolicy policy consulted before every billable execution, must not be null
     */
    public CuckooMediaTools(
            PlanningEngine planner, GenerationPipeline pipeline, CostApprovalPolicy approvalPolicy) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.approvalPolicy = Objects.requireNonNull(approvalPolicy, "approvalPolicy");
    }

    /**
     * Plans a video generation request without calling a provider.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @return JSON plan summary
     */
    @Tool("Plan a video without generating it. Returns provider/model, target and generated "
            + "durations, stretch factor, segments, prompt changes, constraint state, cost and "
            + "degradations as JSON.")
    public String planVideo(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Display aspect ratio such as 16:9; blank means 16:9") String aspectRatio,
            @P("720p, 1080p or WIDTHxHEIGHT; blank means 720p") String resolution) {
        return safe("planVideo", () -> CuckooJson.toJson(planner.plan(
                videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                        CuckooToolOptions.defaults()))));
    }

    /**
     * Plans a video generation request with developer-supplied policy options.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @param optionsJson   options JSON such as a budget, compression policy, references or model
     *                      preferences; blank means defaults
     * @return JSON plan summary or a JSON error
     */
    @Tool("Plan a video with policy options without generating it. The options JSON may contain "
            + "a budget, compression policy, motion cues, must-keep phrases, reference assets and "
            + "provider/model/fit preferences. Returns an auditable plan as JSON.")
    public String planVideoWithOptions(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Display aspect ratio such as 16:9; blank means 16:9") String aspectRatio,
            @P("720p, 1080p or WIDTHxHEIGHT; blank means 720p") String resolution,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("planVideoWithOptions", () -> CuckooJson.toJson(planner.plan(
                videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                        CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Plans a text-to-speech request without calling a provider.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @return JSON plan summary
     */
    @Tool("Plan text-to-speech without generating it. Returns provider/model, target and generated "
            + "durations, stretch factor, segments, prompt changes, constraint state, cost and "
            + "degradations as JSON.")
    public String planAudio(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Provider voice identifier; blank uses the provider default") String voiceId) {
        return safe("planAudio", () -> CuckooJson.toJson(planner.plan(
                audioIntent(text, targetSeconds, voiceId, CuckooToolOptions.defaults()))));
    }

    /**
     * Plans a text-to-speech request with developer-supplied policy options.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @param optionsJson   options JSON; blank means defaults
     * @return JSON plan summary or a JSON error
     */
    @Tool("Plan text-to-speech with policy options without generating it. The options JSON may "
            + "contain a budget, compression policy, reference assets and provider/model "
            + "preferences. Returns an auditable plan as JSON.")
    public String planAudioWithOptions(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Provider voice identifier; blank uses the provider default") String voiceId,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("planAudioWithOptions", () -> CuckooJson.toJson(planner.plan(
                audioIntent(text, targetSeconds, voiceId, CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Plans an image generation request without calling a provider.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @return JSON plan summary
     */
    @Tool("Plan image generation without generating it. Returns provider/model, batches, prompt "
            + "changes, constraint state, cost and degradations as JSON.")
    public String planImage(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P("Aspect ratio such as 1:1 or 16:9; blank means square") String aspectRatio) {
        return safe("planImage", () -> CuckooJson.toJson(planner.plan(
                imageIntent(prompt, count, aspectRatio, CuckooToolOptions.defaults()))));
    }

    /**
     * Plans an image generation request with developer-supplied policy options.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @param optionsJson options JSON; blank means defaults
     * @return JSON plan summary or a JSON error
     */
    @Tool("Plan image generation with policy options without generating it. The options JSON may "
            + "contain a budget, compression policy, reference assets and provider/model/fit "
            + "preferences. Returns an auditable plan as JSON.")
    public String planImageWithOptions(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P("Aspect ratio such as 1:1 or 16:9; blank means square") String aspectRatio,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("planImageWithOptions", () -> CuckooJson.toJson(planner.plan(
                imageIntent(prompt, count, aspectRatio, CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Plans a text embedding request without calling a provider.
     *
     * @param textsCsv   comma-separated texts to embed
     * @param dimensions requested embedding dimensions
     * @param metric     distance metric name such as {@code cosine}
     * @param optionsJson options JSON; blank means defaults
     * @return JSON plan summary or a JSON error
     */
    @Tool("Plan text embeddings without generating them. Arguments are comma-separated texts, "
            + "dimensions, a distance metric and an options JSON object. Returns provider/model, "
            + "batch sizes, prompt changes, cost and degradations as JSON.")
    public String planVector(
            @P("Comma-separated texts to embed") String textsCsv,
            @P("Requested embedding dimensions") int dimensions,
            @P("Distance metric such as cosine or euclidean") String metric,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("planVector", () -> CuckooJson.toJson(planner.plan(
                vectorIntent(textsCsv, dimensions, metric, CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Assesses every registered video model against a request without choosing one.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @return JSON capability matrix
     */
    @Tool("Assess every registered video model against a request. Returns feasibility, per-model "
            + "constraint findings and costs as JSON.")
    public String assessVideo(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Display aspect ratio such as 16:9; blank means 16:9") String aspectRatio,
            @P("720p, 1080p or WIDTHxHEIGHT; blank means 720p") String resolution) {
        return safe("assessVideo", () -> CuckooJson.toJson(planner.assess(
                videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                        CuckooToolOptions.defaults()))));
    }

    /**
     * Assesses every registered audio model against a request without choosing one.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @param optionsJson   options JSON; blank means defaults
     * @return JSON capability matrix
     */
    @Tool("Assess every registered audio model against a request. Returns feasibility, per-model "
            + "constraint findings and costs as JSON.")
    public String assessAudio(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Provider voice identifier; blank uses the provider default") String voiceId,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("assessAudio", () -> CuckooJson.toJson(planner.assess(
                audioIntent(text, targetSeconds, voiceId, CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Assesses every registered image model against a request without choosing one.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @param optionsJson options JSON; blank means defaults
     * @return JSON capability matrix
     */
    @Tool("Assess every registered image model against a request. Returns feasibility, per-model "
            + "constraint findings and costs as JSON.")
    public String assessImage(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P("Aspect ratio such as 1:1 or 16:9; blank means square") String aspectRatio,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("assessImage", () -> CuckooJson.toJson(planner.assess(
                imageIntent(prompt, count, aspectRatio, CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Assesses every registered vector model against a request without choosing one.
     *
     * @param textsCsv   comma-separated texts to embed
     * @param dimensions requested embedding dimensions
     * @param metric     distance metric name such as {@code cosine}
     * @param optionsJson options JSON; blank means defaults
     * @return JSON capability matrix
     */
    @Tool("Assess every registered vector model against an embedding request. Returns feasibility, "
            + "per-model constraint findings and costs as JSON.")
    public String assessVector(
            @P("Comma-separated texts to embed") String textsCsv,
            @P("Requested embedding dimensions") int dimensions,
            @P("Distance metric such as cosine or euclidean") String metric,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("assessVector", () -> CuckooJson.toJson(planner.assess(
                vectorIntent(textsCsv, dimensions, metric, CuckooToolOptions.parse(optionsJson)))));
    }

    /**
     * Generates a video. This tool calls the configured provider and may be slow or billable.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @return JSON result with artifact URIs/paths, cost and provider task ids
     */
    @Tool("Generate a video. This calls the configured provider and may be slow or billable. "
            + "Returns artifact URIs/paths, cost and provider task ids as JSON.")
    public String generateVideo(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Display aspect ratio such as 16:9; blank means 16:9") String aspectRatio,
            @P("720p, 1080p or WIDTHxHEIGHT; blank means 720p") String resolution) {
        return safe("generateVideo", () -> execute("generateVideo",
                videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                        CuckooToolOptions.defaults())));
    }

    /**
     * Generates a video using developer-supplied policy options.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @param optionsJson   options JSON; blank means defaults
     * @return JSON result or an {@code approval-required} error
     */
    @Tool("Generate a video with policy options. This may be slow or billable and requires the "
            + "configured cost approval policy. Returns artifact URIs/paths, cost and provider "
            + "task ids as JSON.")
    public String generateVideoWithOptions(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Display aspect ratio such as 16:9; blank means 16:9") String aspectRatio,
            @P("720p, 1080p or WIDTHxHEIGHT; blank means 720p") String resolution,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("generateVideoWithOptions", () -> execute("generateVideoWithOptions",
                videoIntent(prompt, targetSeconds, aspectRatio, resolution,
                        CuckooToolOptions.parse(optionsJson))));
    }

    /**
     * Generates speech. This tool calls the configured provider and may be billable.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @return JSON result with artifact URIs/paths, cost and provider task ids
     */
    @Tool("Generate speech from text. This calls the configured provider and may be billable. "
            + "Returns artifact URIs/paths, cost and provider task ids as JSON.")
    public String generateAudio(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Provider voice identifier; blank uses the provider default") String voiceId) {
        return safe("generateAudio", () -> execute("generateAudio",
                audioIntent(text, targetSeconds, voiceId, CuckooToolOptions.defaults())));
    }

    /**
     * Generates speech using developer-supplied policy options.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @param optionsJson   options JSON; blank means defaults
     * @return JSON result or an {@code approval-required} error
     */
    @Tool("Generate speech with policy options. This may be billable and requires the configured "
            + "cost approval policy. Returns artifact URIs/paths, cost and provider task ids as "
            + "JSON.")
    public String generateAudioWithOptions(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P("Provider voice identifier; blank uses the provider default") String voiceId,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("generateAudioWithOptions", () -> execute("generateAudioWithOptions",
                audioIntent(text, targetSeconds, voiceId, CuckooToolOptions.parse(optionsJson))));
    }

    /**
     * Generates images. This tool calls the configured provider and may be billable.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @return JSON result with artifact URIs/paths, cost and provider task ids
     */
    @Tool("Generate images. This calls the configured provider and may be billable. Returns "
            + "artifact URIs/paths, cost and provider task ids as JSON.")
    public String generateImage(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P("Aspect ratio such as 1:1 or 16:9; blank means square") String aspectRatio) {
        return safe("generateImage", () -> execute("generateImage",
                imageIntent(prompt, count, aspectRatio, CuckooToolOptions.defaults())));
    }

    /**
     * Generates images using developer-supplied policy options.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @param optionsJson options JSON; blank means defaults
     * @return JSON result or an {@code approval-required} error
     */
    @Tool("Generate images with policy options. This may be billable and requires the configured "
            + "cost approval policy. Returns artifact URIs/paths, cost and provider task ids as "
            + "JSON.")
    public String generateImageWithOptions(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P("Aspect ratio such as 1:1 or 16:9; blank means square") String aspectRatio,
            @P("Options JSON object; blank means defaults") String optionsJson) {
        return safe("generateImageWithOptions", () -> execute("generateImageWithOptions",
                imageIntent(prompt, count, aspectRatio, CuckooToolOptions.parse(optionsJson))));
    }

    /**
     * Lists every registered model and its modalities, formats, limits and prices.
     *
     * @return JSON capability list
     */
    @Tool("List every registered provider model with its modalities, formats, limits and prices.")
    public String capabilities() {
        return safe("capabilities", () -> CuckooJson.toJson(planner.capabilities()));
    }

    /**
     * Reports aggregated actual and baseline cost from the pipeline ledger.
     *
     * @return JSON cost totals
     */
    @Tool("Report aggregated baseline and actual cost totals from the pipeline ledger.")
    public String costReport() {
        return safe("costReport", () -> CuckooJson.toJson(pipeline.costReport()));
    }

    private String execute(String tool, MediaIntent intent) {
        GenerationPlan plan = planner.plan(intent);
        CostApprovalPolicy.Decision decision = approvalPolicy.decide(plan);
        if (decision == null || !decision.approved()) {
            return CuckooJson.approvalRequired(
                    tool, plan, decision == null ? "" : decision.reason());
        }
        PipelineResult result = pipeline.execute(plan);
        return CuckooJson.toJson(result);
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
        return new AudioIntent(options.applyTo(context(speech)), Duration.ofSeconds(seconds), format);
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
            String textsCsv, int dimensions, String metric, CuckooToolOptions options) {
        List<String> texts = texts(textsCsv);
        int size = requirePositive(dimensions, "dimensions");
        DistanceMetric distance = distanceMetric(metric);
        RequestContext context = options.applyTo(RequestContext.of(""));
        return new VectorIntent(context, texts, size, distance, false);
    }

    private static List<String> texts(String textsCsv) {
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

    private static String safe(String tool, Supplier<String> action) {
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
