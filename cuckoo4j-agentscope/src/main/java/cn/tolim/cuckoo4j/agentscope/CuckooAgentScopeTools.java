package cn.tolim.cuckoo4j.agentscope;

import cn.tolim.cuckoo4j.ai.CostApprovalPolicy;
import cn.tolim.cuckoo4j.ai.CuckooJson;
import cn.tolim.cuckoo4j.ai.CuckooMediaOperations;
import cn.tolim.cuckoo4j.ai.CuckooToolOptions;
import cn.tolim.cuckoo4j.ai.PlanStore;
import cn.tolim.cuckoo4j.ai.ReferenceAccessPolicy;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * AgentScope tools for planning, assessing and generating cuckoo4j media.
 *
 * <p>Register an instance with {@link io.agentscope.core.tool.Toolkit#registerTool(Object)} or use
 * {@link CuckooAgentScopeToolkit#create(CuckooAgentScopeTools)}. All tools return compact JSON and
 * convert invalid arguments and normalized cuckoo4j failures into JSON error objects instead of
 * aborting the agent loop.</p>
 *
 * <p>Generation tools consult a {@link CostApprovalPolicy} after planning and before calling a
 * provider. The two-argument constructor uses {@link CostApprovalPolicy#freeOnly()}, so a paid plan
 * is denied unless the developer supplies an explicit policy. Planning, assessment, capability and
 * cost-report tools are never gated.</p>
 *
 * <p>References supplied through options JSON are checked by a {@link ReferenceAccessPolicy}.
 * The default {@link ReferenceAccessPolicy#remoteOnly()} rejects local/custom schemes and literal
 * non-public addresses before provider execution. Applications must opt in explicitly when an
 * agent may read local files or reach private infrastructure.</p>
 *
 * <p>All generation tools are marked {@code concurrencySafe = false} so one model response cannot
 * start parallel billable calls, and {@code timeoutManaged = true} so provider timeouts govern.
 * Successful calls use {@link ToolResultState#SUCCESS}, approval denials use
 * {@link ToolResultState#DENIED}, and all other normalized errors use
 * {@link ToolResultState#ERROR}.</p>
 *
 * <p>Tool output defaults to a redacted summary without full prompts, segments or local absolute
 * paths. Planning stores plans that can be executed through {@code cuckoo4j_execute_plan}, and
 * generation tools accept an optional {@code request_key} for process-local at-most-once
 * retries.</p>
 */
public final class CuckooAgentScopeTools {

    private final CuckooMediaOperations operations;

    /**
     * Creates tools with the safe default approval policy.
     *
     * @param planner  planning engine
     * @param pipeline generation pipeline
     */
    public CuckooAgentScopeTools(PlanningEngine planner, GenerationPipeline pipeline) {
        this(planner, pipeline, CostApprovalPolicy.freeOnly(),
                ReferenceAccessPolicy.remoteOnly());
    }

    /**
     * Creates tools with an explicit approval policy.
     *
     * @param planner        planning engine
     * @param pipeline       generation pipeline
     * @param approvalPolicy policy consulted before billable provider execution
     */
    public CuckooAgentScopeTools(
            PlanningEngine planner, GenerationPipeline pipeline, CostApprovalPolicy approvalPolicy) {
        this(planner, pipeline, approvalPolicy, ReferenceAccessPolicy.remoteOnly());
    }

    /**
     * Creates tools with explicit cost and reference access policies.
     *
     * @param planner               planning engine
     * @param pipeline              generation pipeline
     * @param approvalPolicy        policy consulted before billable provider execution
     * @param referenceAccessPolicy policy applied to references supplied in options JSON
     */
    public CuckooAgentScopeTools(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy) {
        this(new CuckooMediaOperations(planner, pipeline, approvalPolicy, referenceAccessPolicy));
    }

    /**
     * Creates tools with an explicit plan store.
     *
     * @param planner               planning engine
     * @param pipeline              generation pipeline
     * @param approvalPolicy        policy consulted before billable provider execution
     * @param referenceAccessPolicy policy applied to references supplied in options JSON
     * @param planStore             short-lived store for plans executed by id
     */
    public CuckooAgentScopeTools(
            PlanningEngine planner,
            GenerationPipeline pipeline,
            CostApprovalPolicy approvalPolicy,
            ReferenceAccessPolicy referenceAccessPolicy,
            PlanStore planStore) {
        this(new CuckooMediaOperations(
                planner, pipeline, approvalPolicy, referenceAccessPolicy, planStore));
    }

    CuckooAgentScopeTools(CuckooMediaOperations operations) {
        this.operations = Objects.requireNonNull(operations, "operations");
    }

    @Tool(
            name = "cuckoo4j_plan_video",
            description = "Plan a video without generating it. Returns provider/model, durations, "
                    + "stretch factor, segment count, constraints, cost and degradations as JSON.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planVideo(
            @ToolParam(name = "prompt", description = "What the video should show")
                    String prompt,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "aspect_ratio",
                    description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "resolution",
                    description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false)
                    String resolution) {
        return result(operations.planVideo(prompt, targetSeconds, aspectRatio, resolution));
    }

    @Tool(
            name = "cuckoo4j_plan_video_with_options",
            description = "Plan a video with a budget, compression policy, motion cues, references "
                    + "and provider/model preferences supplied as an options JSON object.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planVideoWithOptions(
            @ToolParam(name = "prompt", description = "What the video should show")
                    String prompt,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "aspect_ratio",
                    description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "resolution",
                    description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false)
                    String resolution,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.planVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_plan_audio",
            description = "Plan text-to-speech without generating it. Returns provider/model, "
                    + "durations, stretch factor, segment count, constraints, cost and degradations.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planAudio(
            @ToolParam(name = "text", description = "Text to speak") String text,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "voice_id",
                    description = "Provider voice identifier; blank uses the provider default",
                    required = false)
                    String voiceId) {
        return result(operations.planAudio(text, targetSeconds, voiceId));
    }

    @Tool(
            name = "cuckoo4j_plan_audio_with_options",
            description = "Plan text-to-speech with an options JSON object containing budget, "
                    + "compression policy, references and provider/model preferences.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planAudioWithOptions(
            @ToolParam(name = "text", description = "Text to speak") String text,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "voice_id",
                    description = "Provider voice identifier; blank uses the provider default",
                    required = false)
                    String voiceId,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.planAudioWithOptions(
                text, targetSeconds, voiceId, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_plan_image",
            description = "Plan image generation without generating it. Returns provider/model, "
                    + "batches, constraints, cost and degradations as JSON.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planImage(
            @ToolParam(name = "prompt", description = "What the images should show")
                    String prompt,
            @ToolParam(name = "count", description = "Number of images") int count,
            @ToolParam(name = "aspect_ratio",
                    description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false)
                    String aspectRatio) {
        return result(operations.planImage(prompt, count, aspectRatio));
    }

    @Tool(
            name = "cuckoo4j_plan_image_with_options",
            description = "Plan image generation with an options JSON object containing budget, "
                    + "compression policy, references and provider/model preferences.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planImageWithOptions(
            @ToolParam(name = "prompt", description = "What the images should show")
                    String prompt,
            @ToolParam(name = "count", description = "Number of images") int count,
            @ToolParam(name = "aspect_ratio",
                    description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.planImageWithOptions(
                prompt, count, aspectRatio, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_plan_vector",
            description = "Plan text embeddings without generating them. Accepts an array of "
                    + "texts, dimensions, a distance metric and an options JSON object.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock planVector(
            @ToolParam(name = "texts",
                    description = "Texts to embed; each array element is one independent text")
                    List<String> texts,
            @ToolParam(name = "dimensions", description = "Requested embedding dimensions")
                    int dimensions,
            @ToolParam(name = "metric", description = "Distance metric such as cosine or euclidean")
                    String metric,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.planVector(texts, dimensions, metric, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_assess_video",
            description = "Assess every registered video model against a request without choosing "
                    + "one. Returns feasibility, constraints and costs as JSON.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock assessVideo(
            @ToolParam(name = "prompt", description = "What the video should show")
                    String prompt,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "aspect_ratio",
                    description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "resolution",
                    description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false)
                    String resolution) {
        return result(operations.assessVideo(
                prompt, targetSeconds, aspectRatio, resolution));
    }

    @Tool(
            name = "cuckoo4j_assess_audio",
            description = "Assess every registered audio model against a speech request without "
                    + "choosing one. Returns feasibility, constraints and costs as JSON.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock assessAudio(
            @ToolParam(name = "text", description = "Text to speak") String text,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "voice_id",
                    description = "Provider voice identifier; blank uses the provider default",
                    required = false)
                    String voiceId,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.assessAudio(
                text, targetSeconds, voiceId, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_assess_image",
            description = "Assess every registered image model against a request without choosing "
                    + "one. Returns feasibility, constraints and costs as JSON.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock assessImage(
            @ToolParam(name = "prompt", description = "What the images should show")
                    String prompt,
            @ToolParam(name = "count", description = "Number of images") int count,
            @ToolParam(name = "aspect_ratio",
                    description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.assessImage(
                prompt, count, aspectRatio, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_assess_vector",
            description = "Assess every registered embedding model against a request without "
                    + "choosing one. Returns feasibility, constraints and costs as JSON.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock assessVector(
            @ToolParam(name = "texts",
                    description = "Texts to embed; each array element is one independent text")
                    List<String> texts,
            @ToolParam(name = "dimensions", description = "Requested embedding dimensions")
                    int dimensions,
            @ToolParam(name = "metric", description = "Distance metric such as cosine or euclidean")
                    String metric,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson) {
        return result(operations.assessVector(
                texts, dimensions, metric, optionsJson));
    }

    @Tool(
            name = "cuckoo4j_generate_video",
            description = "Generate a video. This calls the configured provider and may be slow or "
                    + "billable. Set request_key to make retries replay the first outcome instead "
                    + "of billing twice. Returns artifact metadata, cost and provider task ids.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock generateVideo(
            @ToolParam(name = "prompt", description = "What the video should show")
                    String prompt,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "aspect_ratio",
                    description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "resolution",
                    description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false)
                    String resolution,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.generateVideo(
                prompt, targetSeconds, aspectRatio, resolution, requestKey));
    }

    /**
     * Source-compatible generation overload without an idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   display aspect ratio
     * @param resolution    output resolution
     * @return tool result
     */
    public ToolResultBlock generateVideo(
            String prompt, int targetSeconds, String aspectRatio, String resolution) {
        return generateVideo(prompt, targetSeconds, aspectRatio, resolution, null);
    }

    @Tool(
            name = "cuckoo4j_generate_video_with_options",
            description = "Generate a video using an options JSON object. This may be slow or "
                    + "billable and requires the configured cost approval policy.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock generateVideoWithOptions(
            @ToolParam(name = "prompt", description = "What the video should show")
                    String prompt,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "aspect_ratio",
                    description = "Display aspect ratio such as 16:9; blank means 16:9",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "resolution",
                    description = "720p, 1080p or WIDTHxHEIGHT; blank means 720p",
                    required = false)
                    String resolution,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.generateVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson, requestKey));
    }

    /**
     * Source-compatible options overload without an idempotency key.
     *
     * @param prompt        what the video should show
     * @param targetSeconds requested final duration in seconds
     * @param aspectRatio   display aspect ratio
     * @param resolution    output resolution
     * @param optionsJson   options JSON
     * @return tool result
     */
    public ToolResultBlock generateVideoWithOptions(
            String prompt,
            int targetSeconds,
            String aspectRatio,
            String resolution,
            String optionsJson) {
        return generateVideoWithOptions(
                prompt, targetSeconds, aspectRatio, resolution, optionsJson, null);
    }

    @Tool(
            name = "cuckoo4j_generate_audio",
            description = "Generate speech from text. This calls the configured provider and may "
                    + "be billable. Returns artifact metadata, cost and provider task ids as JSON.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock generateAudio(
            @ToolParam(name = "text", description = "Text to speak") String text,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "voice_id",
                    description = "Provider voice identifier; blank uses the provider default",
                    required = false)
                    String voiceId,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.generateAudio(text, targetSeconds, voiceId, requestKey));
    }

    /**
     * Source-compatible generation overload without an idempotency key.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       voice identifier
     * @return tool result
     */
    public ToolResultBlock generateAudio(String text, int targetSeconds, String voiceId) {
        return generateAudio(text, targetSeconds, voiceId, null);
    }

    @Tool(
            name = "cuckoo4j_generate_audio_with_options",
            description = "Generate speech using an options JSON object. This may be billable and "
                    + "requires the configured cost approval policy.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock generateAudioWithOptions(
            @ToolParam(name = "text", description = "Text to speak") String text,
            @ToolParam(name = "target_seconds", description = "Requested final duration in seconds")
                    int targetSeconds,
            @ToolParam(name = "voice_id",
                    description = "Provider voice identifier; blank uses the provider default",
                    required = false)
                    String voiceId,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.generateAudioWithOptions(
                text, targetSeconds, voiceId, optionsJson, requestKey));
    }

    /**
     * Source-compatible options overload without an idempotency key.
     *
     * @param text          text to speak
     * @param targetSeconds requested final duration in seconds
     * @param voiceId       voice identifier
     * @param optionsJson   options JSON
     * @return tool result
     */
    public ToolResultBlock generateAudioWithOptions(
            String text, int targetSeconds, String voiceId, String optionsJson) {
        return generateAudioWithOptions(text, targetSeconds, voiceId, optionsJson, null);
    }

    @Tool(
            name = "cuckoo4j_generate_image",
            description = "Generate images. This calls the configured provider and may be billable. "
                    + "Returns artifact metadata, cost and provider task ids as JSON.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock generateImage(
            @ToolParam(name = "prompt", description = "What the images should show")
                    String prompt,
            @ToolParam(name = "count", description = "Number of images") int count,
            @ToolParam(name = "aspect_ratio",
                    description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.generateImage(prompt, count, aspectRatio, requestKey));
    }

    /**
     * Source-compatible generation overload without an idempotency key.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio aspect ratio
     * @return tool result
     */
    public ToolResultBlock generateImage(String prompt, int count, String aspectRatio) {
        return generateImage(prompt, count, aspectRatio, null);
    }

    @Tool(
            name = "cuckoo4j_generate_image_with_options",
            description = "Generate images using an options JSON object. This may be billable and "
                    + "requires the configured cost approval policy.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock generateImageWithOptions(
            @ToolParam(name = "prompt", description = "What the images should show")
                    String prompt,
            @ToolParam(name = "count", description = "Number of images") int count,
            @ToolParam(name = "aspect_ratio",
                    description = "Aspect ratio such as 1:1 or 16:9; blank means square",
                    required = false)
                    String aspectRatio,
            @ToolParam(name = "options_json",
                    description = CuckooToolOptions.JSON_HINT,
                    required = false)
                    String optionsJson,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.generateImageWithOptions(
                prompt, count, aspectRatio, optionsJson, requestKey));
    }

    /**
     * Source-compatible options overload without an idempotency key.
     *
     * @param prompt      what the images should show
     * @param count       number of images
     * @param aspectRatio aspect ratio
     * @param optionsJson options JSON
     * @return tool result
     */
    public ToolResultBlock generateImageWithOptions(
            String prompt, int count, String aspectRatio, String optionsJson) {
        return generateImageWithOptions(prompt, count, aspectRatio, optionsJson, null);
    }

    @Tool(
            name = "cuckoo4j_execute_plan",
            description = "Execute a previously planned cuckoo4j request by plan id. The current "
                    + "cost approval policy is applied to the exact stored plan. Use request_key "
                    + "for safe retries.",
            concurrencySafe = false,
            timeoutManaged = true)
    public ToolResultBlock executePlan(
            @ToolParam(name = "plan_id",
                    description = "Plan identifier returned by a planning or generation tool")
                    String planId,
            @ToolParam(name = "request_key",
                    description = "Optional idempotency key for safe retries",
                    required = false)
                    String requestKey) {
        return result(operations.executePlan(planId, requestKey));
    }

    /**
     * Source-compatible plan execution overload without an idempotency key.
     *
     * @param planId plan identifier
     * @return tool result
     */
    public ToolResultBlock executePlan(String planId) {
        return executePlan(planId, null);
    }

    @Tool(
            name = "cuckoo4j_capabilities",
            description = "List every registered provider model with modalities, formats, limits "
                    + "and prices.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock capabilities() {
        return result(operations.capabilities());
    }

    @Tool(
            name = "cuckoo4j_cost_report",
            description = "Report aggregated baseline and actual cost totals from the pipeline "
                    + "ledger.",
            readOnly = true,
            concurrencySafe = true)
    public ToolResultBlock costReport() {
        return result(operations.costReport());
    }

    /**
     * Returns every tool name exposed by this class.
     *
     * @return immutable, alphabetically ordered tool names
     */
    public static Set<String> toolNames() {
        Set<String> names = new TreeSet<>();
        for (Method method : CuckooAgentScopeTools.class.getDeclaredMethods()) {
            Tool tool = method.getAnnotation(Tool.class);
            if (tool != null) {
                names.add(tool.name().isBlank() ? method.getName() : tool.name());
            }
        }
        return Collections.unmodifiableSet(names);
    }

    private static ToolResultBlock result(String json) {
        ToolResultState state;
        if (!CuckooJson.isError(json)) {
            state = ToolResultState.SUCCESS;
        } else if ("approval-required".equals(CuckooJson.errorCode(json))) {
            state = ToolResultState.DENIED;
        } else {
            state = ToolResultState.ERROR;
        }
        return ToolResultBlock.text(json).withState(state);
    }
}
