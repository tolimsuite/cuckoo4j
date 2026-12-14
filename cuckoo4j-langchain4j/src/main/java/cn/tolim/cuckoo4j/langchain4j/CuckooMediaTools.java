package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.ai.CuckooMediaOperations;
import cn.tolim.cuckoo4j.ai.PlanStore;
import cn.tolim.cuckoo4j.ai.ReferenceAccessPolicy;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

import java.util.List;
import java.util.Objects;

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
 * <p>References supplied through options JSON are checked by a {@link ReferenceAccessPolicy}.
 * The default {@link ReferenceAccessPolicy#remoteOnly()} rejects local {@code file:} and custom
 * schemes before provider execution. Pass {@link ReferenceAccessPolicy#allowAll()} or a custom
 * policy explicitly when the model may reference local files.</p>
 *
 * <p>No API key or provider credential is ever included in a tool result.</p>
 *
 * <p>Responses default to a redacted summary that omits full prompts, segments and local absolute
 * paths. Add {@code "detail":"detail"} to options JSON for a trusted full view. Plans are retained
 * by {@link cn.tolim.cuckoo4j.ai.PlanStore} and can be executed with
 * {@link #executePlan(String)}; generation methods accept an optional request key for
 * process-local at-most-once retries.</p>
 */
public final class CuckooMediaTools {

    private final CuckooMediaOperations operations;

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
        this(planner, pipeline, CostApprovalPolicy.freeOnly(),
                ReferenceAccessPolicy.remoteOnly());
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
        this(planner, pipeline, approvalPolicy, ReferenceAccessPolicy.remoteOnly());
    }

    /**
     * Creates the tool set with explicit cost and reference access policies.
     *
     * @param planner               planning engine, must not be null
     * @param pipeline              generation pipeline used to execute plans, must not be null
     * @param approvalPolicy        policy consulted before every billable execution
     * @param referenceAccessPolicy policy applied to references supplied in options JSON
     */
    public CuckooMediaTools(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy) {
        this(planner, pipeline, approvalPolicy, referenceAccessPolicy,
                new cn.tolim.cuckoo4j.ai.InMemoryPlanStore());
    }

    /**
     * Creates the tool set with explicit cost, reference and plan-store configuration.
     *
     * @param planner               planning engine, must not be null
     * @param pipeline              generation pipeline used to execute plans, must not be null
     * @param approvalPolicy        policy consulted before every billable execution
     * @param referenceAccessPolicy policy applied to references supplied in options JSON
     * @param planStore             short-lived store for plans executed by id
     */
    public CuckooMediaTools(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy,
            PlanStore planStore) {
        Objects.requireNonNull(approvalPolicy, "approvalPolicy");
        Objects.requireNonNull(referenceAccessPolicy, "referenceAccessPolicy");
        this.operations = new CuckooMediaOperations(planner, pipeline,
                plan -> adapt(approvalPolicy.decide(plan)), referenceAccessPolicy, planStore);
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
            + "durations, stretch factor, segment count, prompt metrics, constraint state, cost and "
            + "degradations as JSON.")
    public String planVideo(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P(description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false) String aspectRatio,
            @P(description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false) String resolution) {
        return operations.planVideo(prompt, targetSeconds, aspectRatio, resolution);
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
            @P(description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false) String aspectRatio,
            @P(description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false) String resolution,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.planVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson);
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
            + "durations, stretch factor, segment count, prompt metrics, constraint state, cost and "
            + "degradations as JSON.")
    public String planAudio(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P(description = "Provider voice identifier; blank uses the provider default",
                    required = false) String voiceId) {
        return operations.planAudio(text, targetSeconds, voiceId);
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
            @P(description = "Provider voice identifier; blank uses the provider default",
                    required = false) String voiceId,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.planAudioWithOptions(text, targetSeconds, voiceId, optionsJson);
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
            @P(description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false) String aspectRatio) {
        return operations.planImage(prompt, count, aspectRatio);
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
            @P(description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false) String aspectRatio,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.planImageWithOptions(prompt, count, aspectRatio, optionsJson);
    }

    /**
     * Plans a text embedding request without calling a provider.
     *
     * @param texts      texts to embed; each element is independent
     * @param dimensions requested embedding dimensions
     * @param metric     distance metric name such as {@code cosine}
     * @param optionsJson options JSON; blank means defaults
     * @return JSON plan summary or a JSON error
     */
    @Tool("Plan text embeddings without generating them. Arguments are an array of texts, "
            + "dimensions, a distance metric and an options JSON object. Each array element is "
            + "one independent text. Returns provider/model, batch sizes, prompt metrics, cost "
            + "and degradations as JSON.")
    public String planVector(
            @P("Texts to embed; each array element is one independent text") List<String> texts,
            @P("Requested embedding dimensions") int dimensions,
            @P("Distance metric such as cosine or euclidean") String metric,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.planVector(texts, dimensions, metric, optionsJson);
    }

    /**
     * Compatibility overload accepting comma-separated texts.
     *
     * @param textsCsv comma-separated texts
     * @param dimensions requested embedding dimensions
     * @param metric distance metric
     * @param optionsJson options JSON
     * @return JSON plan summary or a JSON error
     */
    public String planVector(
            String textsCsv, int dimensions, String metric, String optionsJson) {
        return operations.planVector(textsCsv, dimensions, metric, optionsJson);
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
            @P(description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false) String aspectRatio,
            @P(description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false) String resolution) {
        return operations.assessVideo(prompt, targetSeconds, aspectRatio, resolution);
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
            @P(description = "Provider voice identifier; blank uses the provider default",
                    required = false) String voiceId,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.assessAudio(text, targetSeconds, voiceId, optionsJson);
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
            @P(description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false) String aspectRatio,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.assessImage(prompt, count, aspectRatio, optionsJson);
    }

    /**
     * Assesses every registered vector model against a request without choosing one.
     *
     * @param texts      texts to embed; each element is independent
     * @param dimensions requested embedding dimensions
     * @param metric     distance metric name such as {@code cosine}
     * @param optionsJson options JSON; blank means defaults
     * @return JSON capability matrix
     */
    @Tool("Assess every registered vector model against an embedding request. Returns feasibility, "
            + "per-model constraint findings and costs as JSON.")
    public String assessVector(
            @P("Texts to embed; each array element is one independent text") List<String> texts,
            @P("Requested embedding dimensions") int dimensions,
            @P("Distance metric such as cosine or euclidean") String metric,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson) {
        return operations.assessVector(texts, dimensions, metric, optionsJson);
    }

    /**
     * Compatibility overload accepting comma-separated texts.
     *
     * @param textsCsv comma-separated texts
     * @param dimensions requested embedding dimensions
     * @param metric distance metric
     * @param optionsJson options JSON
     * @return JSON capability matrix
     */
    public String assessVector(
            String textsCsv, int dimensions, String metric, String optionsJson) {
        return operations.assessVector(textsCsv, dimensions, metric, optionsJson);
    }

    /**
     * Generates a video with an optional idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @param requestKey    optional caller-generated idempotency key
     * @return JSON result with artifact metadata, cost and provider task ids
     */
    @Tool("Generate a video. This calls the configured provider and may be slow or billable. "
            + "Set requestKey to make retries replay the first outcome instead of billing twice. "
            + "Returns artifact metadata, cost and provider task ids as JSON.")
    public String generateVideo(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P(description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false) String aspectRatio,
            @P(description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false) String resolution,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.generateVideo(
                prompt, targetSeconds, aspectRatio, resolution, requestKey);
    }

    /**
     * Source-compatible generation overload without an idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @return JSON result or error
     */
    public String generateVideo(
            String prompt, int targetSeconds, String aspectRatio, String resolution) {
        return generateVideo(prompt, targetSeconds, aspectRatio, resolution, null);
    }

    /**
     * Generates a video with policy options and an optional idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @param optionsJson   options JSON; blank means defaults
     * @param requestKey    optional caller-generated idempotency key
     * @return JSON result or an {@code approval-required} error
     */
    @Tool("Generate a video with policy options. This may be slow or billable and requires the "
            + "configured cost approval policy. Set requestKey to make retries replay the first "
            + "outcome instead of billing twice.")
    public String generateVideoWithOptions(
            @P("What the video should show") String prompt,
            @P("Requested final duration in seconds") int targetSeconds,
            @P(description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false) String aspectRatio,
            @P(description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false) String resolution,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.generateVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson, requestKey);
    }

    /**
     * Source-compatible options overload without an idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   textual ratio such as {@code 16:9}; blank defaults to 16:9
     * @param resolution    {@code 720p}, {@code 1080p} or {@code WIDTHxHEIGHT}; blank defaults to 720p
     * @param optionsJson   options JSON; blank means defaults
     * @return JSON result or error
     */
    public String generateVideoWithOptions(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            String optionsJson) {
        return generateVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson, null);
    }

    /**
     * Generates speech with an optional idempotency key.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @param requestKey    optional caller-generated idempotency key
     * @return JSON result with artifact metadata, cost and provider task ids
     */
    @Tool("Generate speech from text. This calls the configured provider and may be billable. "
            + "Set requestKey to make retries replay the first outcome instead of billing twice.")
    public String generateAudio(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P(description = "Provider voice identifier; blank uses the provider default",
                    required = false) String voiceId,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.generateAudio(text, targetSeconds, voiceId, requestKey);
    }

    /**
     * Source-compatible generation overload without an idempotency key.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @return JSON result or error
     */
    public String generateAudio(String text, int targetSeconds, String voiceId) {
        return generateAudio(text, targetSeconds, voiceId, null);
    }

    /**
     * Generates speech with policy options and an optional idempotency key.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @param optionsJson   options JSON; blank means defaults
     * @param requestKey    optional caller-generated idempotency key
     * @return JSON result or an {@code approval-required} error
     */
    @Tool("Generate speech with policy options. This may be billable and requires the configured "
            + "cost approval policy. Set requestKey to make retries replay the first outcome.")
    public String generateAudioWithOptions(
            @P("Text to speak") String text,
            @P("Requested final duration in seconds") int targetSeconds,
            @P(description = "Provider voice identifier; blank uses the provider default",
                    required = false) String voiceId,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.generateAudioWithOptions(
                text, targetSeconds, voiceId, optionsJson, requestKey);
    }

    /**
     * Source-compatible options overload without an idempotency key.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       provider voice identifier; blank uses the provider default
     * @param optionsJson   options JSON; blank means defaults
     * @return JSON result or error
     */
    public String generateAudioWithOptions(
            String text, int targetSeconds, String voiceId, String optionsJson) {
        return generateAudioWithOptions(text, targetSeconds, voiceId, optionsJson, null);
    }

    /**
     * Generates images with an optional idempotency key.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @param requestKey  optional caller-generated idempotency key
     * @return JSON result with artifact metadata, cost and provider task ids
     */
    @Tool("Generate images. This calls the configured provider and may be billable. Set "
            + "requestKey to make retries replay the first outcome instead of billing twice.")
    public String generateImage(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P(description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false) String aspectRatio,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.generateImage(prompt, count, aspectRatio, requestKey);
    }

    /**
     * Source-compatible generation overload without an idempotency key.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @return JSON result or error
     */
    public String generateImage(String prompt, int count, String aspectRatio) {
        return generateImage(prompt, count, aspectRatio, null);
    }

    /**
     * Generates images with policy options and an optional idempotency key.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @param optionsJson options JSON; blank means defaults
     * @param requestKey  optional caller-generated idempotency key
     * @return JSON result or an {@code approval-required} error
     */
    @Tool("Generate images with policy options. This may be billable and requires the configured "
            + "cost approval policy. Set requestKey to make retries replay the first outcome.")
    public String generateImageWithOptions(
            @P("What the images should show") String prompt,
            @P("Number of images") int count,
            @P(description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false) String aspectRatio,
            @P(description = cn.tolim.cuckoo4j.ai.CuckooToolOptions.JSON_HINT,
                    required = false) String optionsJson,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.generateImageWithOptions(
                prompt, count, aspectRatio, optionsJson, requestKey);
    }

    /**
     * Source-compatible options overload without an idempotency key.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio textual ratio such as {@code 1:1}; blank defaults to square
     * @param optionsJson options JSON; blank means defaults
     * @return JSON result or error
     */
    public String generateImageWithOptions(
            String prompt, int count, String aspectRatio, String optionsJson) {
        return generateImageWithOptions(prompt, count, aspectRatio, optionsJson, null);
    }

    /**
     * Executes an earlier plan by id after applying the current approval policy to that exact plan.
     *
     * @param planId     plan identifier returned by a planning or generation tool
     * @param requestKey optional caller-generated idempotency key
     * @return JSON result, approval-required error or plan-not-found error
     */
    @Tool("Execute a previously planned cuckoo4j request by planId. The current cost approval "
            + "policy is applied to the exact stored plan. Use requestKey for safe retries.")
    public String executePlan(
            @P("Plan identifier returned by a planning or generation tool") String planId,
            @P(description = "Optional idempotency key for safe retries",
                    required = false) String requestKey) {
        return operations.executePlan(planId, requestKey);
    }

    /**
     * Source-compatible plan execution overload without an idempotency key.
     *
     * @param planId plan identifier
     * @return JSON result or error
     */
    public String executePlan(String planId) {
        return operations.executePlan(planId);
    }

    /**
     * Lists every registered model and its modalities, formats, limits and prices.
     *
     * @return JSON capability list
     */
    @Tool("List every registered provider model with its modalities, formats, limits and prices.")
    public String capabilities() {
        return operations.capabilities();
    }

    /**
     * Reports aggregated actual and baseline cost from the pipeline ledger.
     *
     * @return JSON cost totals
     */
    @Tool("Report aggregated baseline and actual cost totals from the pipeline ledger.")
    public String costReport() {
        return operations.costReport();
    }

    private static cn.tolim.cuckoo4j.ai.CostApprovalPolicy.Decision adapt(
            CostApprovalPolicy.Decision decision) {
        return decision == null ? null
                : new cn.tolim.cuckoo4j.ai.CostApprovalPolicy.Decision(
                        decision.approved(), decision.reason());
    }
}
