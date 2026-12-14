package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.ModalityCapability;
import cn.tolim.cuckoo4j.contract.capability.ReferenceLimit;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VectorCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.AudioGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ConstraintFinding;
import cn.tolim.cuckoo4j.contract.plan.ConstraintReport;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.GenerationSegment;
import cn.tolim.cuckoo4j.contract.plan.ImageGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ModelAssessment;
import cn.tolim.cuckoo4j.contract.plan.PlanningAssessment;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.contract.plan.PromptPlan;
import cn.tolim.cuckoo4j.contract.plan.VectorGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.VideoGenerationPlan;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic, compact JSON views of cuckoo4j plans and results.
 *
 * <p>The serializer builds ordinary maps instead of reflecting over contract records. That keeps
 * {@link java.util.Optional} fields out of the JSON, fixes field order, and avoids leaking
 * provider credentials: only the normalized contract data is written.</p>
 *
 * <p>Public overloads default to {@link ToolOutputDetail#SUMMARY}, which omits prompt text,
 * prompt segments, vector input text and absolute local paths. Use
 * {@link ToolOutputDetail#DETAIL} only for trusted developer-facing output.</p>
 */
public final class CuckooJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final ObjectWriter WRITER = MAPPER
            .writer()
            .with(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN);

    private CuckooJson() {
    }

    /**
     * Serializes a generation plan using the redacted summary view.
     *
     * @param plan plan to serialize
     * @return compact JSON
     */
    public static String toJson(GenerationPlan plan) {
        return toJson(plan, ToolOutputDetail.SUMMARY);
    }

    /**
     * Serializes a generation plan at the requested detail level.
     *
     * @param plan   plan to serialize
     * @param detail output detail; {@code null} means summary
     * @return compact JSON
     */
    public static String toJson(GenerationPlan plan, ToolOutputDetail detail) {
        Objects.requireNonNull(plan, "plan");
        return write(detail(detail) == ToolOutputDetail.DETAIL
                ? planJson(plan)
                : planSummaryJson(plan));
    }

    /**
     * Returns whether a tool result JSON object carries {@code "error": true}.
     *
     * @param json serialized tool result; may be {@code null} or malformed
     * @return true only for a syntactically valid error object
     */
    public static boolean isError(String json) {
        return errorObject(json) != null;
    }

    /**
     * Returns the stable error code from a tool result JSON object.
     *
     * @param json serialized tool result; may be {@code null} or malformed
     * @return the non-blank {@code code} value, or {@code null} when the JSON is not an error
     */
    public static String errorCode(String json) {
        JsonNode root = errorObject(json);
        if (root == null) {
            return null;
        }
        String code = root.path("code").asText("");
        return code.isBlank() ? null : code;
    }

    private static JsonNode errorObject(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            return root != null && root.path("error").asBoolean(false) ? root : null;
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    /**
     * Serializes a planning assessment using the redacted summary view.
     *
     * @param assessment assessment to serialize
     * @return compact JSON
     */
    public static String toJson(PlanningAssessment assessment) {
        return toJson(assessment, ToolOutputDetail.SUMMARY);
    }

    /**
     * Serializes a planning assessment at the requested detail level.
     *
     * @param assessment assessment to serialize
     * @param detail     output detail; {@code null} means summary
     * @return compact JSON
     */
    public static String toJson(PlanningAssessment assessment, ToolOutputDetail detail) {
        Objects.requireNonNull(assessment, "assessment");
        return write(detail(detail) == ToolOutputDetail.DETAIL
                ? assessmentJson(assessment)
                : assessmentSummaryJson(assessment));
    }

    private static Map<String, Object> assessmentJson(PlanningAssessment assessment) {
        Map<String, Object> root = map();
        root.put("modality", assessment.intent().modality().name());
        root.put("feasible", assessment.feasible());
        root.put("request", intentJson(assessment.intent()));
        root.put("models", assessment.models().stream().map(CuckooJson::modelAssessmentJson).toList());
        return root;
    }

    private static Map<String, Object> intentJson(MediaIntent intent) {
        Map<String, Object> root = map();
        root.put("modality", intent.modality().name());
        root.put("prompt", intent.prompt());
        root.put("negativePrompt", intent.context().negativePrompt());
        switch (intent) {
            case VideoIntent video -> {
                root.put("targetDurationSeconds", seconds(video.targetDuration()));
                root.put("format", videoFormatJson(video.format()));
            }
            case AudioIntent audio -> {
                root.put("targetDurationSeconds", seconds(audio.targetDuration()));
                root.put("format", audioFormatJson(audio.format()));
            }
            case ImageIntent image -> root.put("format", imageFormatJson(image.format()));
            case VectorIntent vector -> {
                root.put("textCount", vector.texts().size());
                root.put("dimensions", vector.dimensions());
                root.put("metric", vector.metric().name());
            }
        }
        return root;
    }

    private static Map<String, Object> intentSummaryJson(MediaIntent intent) {
        Map<String, Object> root = map();
        root.put("modality", intent.modality().name());
        root.put("promptCharacters", intent.prompt().length());
        root.put("negativePromptCharacters", intent.context().negativePrompt().length());
        root.put("referenceCount", intent.context().references().size());
        switch (intent) {
            case VideoIntent video -> {
                root.put("targetDurationSeconds", seconds(video.targetDuration()));
                root.put("format", videoFormatJson(video.format()));
            }
            case AudioIntent audio -> {
                root.put("targetDurationSeconds", seconds(audio.targetDuration()));
                root.put("format", audioFormatJson(audio.format()));
            }
            case ImageIntent image -> root.put("format", imageFormatJson(image.format()));
            case VectorIntent vector -> {
                root.put("textCount", vector.texts().size());
                root.put("dimensions", vector.dimensions());
                root.put("metric", vector.metric().name());
            }
        }
        return root;
    }

    private static Map<String, Object> assessmentSummaryJson(PlanningAssessment assessment) {
        Map<String, Object> root = map();
        root.put("modality", assessment.intent().modality().name());
        root.put("feasible", assessment.feasible());
        root.put("request", intentSummaryJson(assessment.intent()));
        root.put("models", assessment.models().stream()
                .map(CuckooJson::modelAssessmentJson).toList());
        return root;
    }

    /**
     * Serializes an executed pipeline result using the redacted summary view.
     *
     * @param result result to serialize
     * @return compact JSON
     */
    public static String toJson(PipelineResult result) {
        return toJson(result, ToolOutputDetail.SUMMARY);
    }

    /**
     * Serializes an executed pipeline result at the requested detail level.
     *
     * @param result result to serialize
     * @param detail output detail; {@code null} means summary
     * @return compact JSON
     */
    public static String toJson(PipelineResult result, ToolOutputDetail detail) {
        Objects.requireNonNull(result, "result");
        return write(detail(detail) == ToolOutputDetail.DETAIL
                ? resultJson(result)
                : resultSummaryJson(result));
    }

    private static Map<String, Object> resultJson(PipelineResult result) {
        GenerationPlan plan = result.plan();
        Map<String, Object> root = map();
        planHeaderJson(plan, root);
        root.put("artifacts", result.artifacts().stream().map(CuckooJson::artifactJson).toList());
        root.put("vectors", result.vectors().stream()
                .map(vector -> {
                    Map<String, Object> value = map();
                    value.put("text", vector.text());
                    value.put("dimensions", vector.dimensions());
                    return value;
                })
                .toList());
        root.put("usage", usageJson(result.usage()));
        root.put("providerTaskIds", result.providerTaskIds());
        root.put("cost", costJson(plan.cost()));
        root.put("degradations", result.degradations().stream().map(CuckooJson::degradationJson).toList());
        return root;
    }

    private static Map<String, Object> resultSummaryJson(PipelineResult result) {
        GenerationPlan plan = result.plan();
        Map<String, Object> root = map();
        planHeaderJson(plan, root);
        root.put("artifacts", result.artifacts().stream()
                .map(CuckooJson::artifactSummaryJson).toList());
        root.put("vectors", result.vectors().stream()
                .map(vector -> {
                    Map<String, Object> value = map();
                    value.put("textCharacters", vector.text().length());
                    value.put("dimensions", vector.dimensions());
                    return value;
                })
                .toList());
        root.put("usage", usageJson(result.usage()));
        root.put("providerTaskIds", result.providerTaskIds());
        root.put("cost", costJson(plan.cost()));
        root.put("degradations", result.degradations().stream()
                .map(CuckooJson::degradationJson).toList());
        return root;
    }

    /**
     * Serializes a cost report.
     *
     * @param report report to serialize
     * @return compact JSON
     */
    public static String toJson(CostReport report) {
        Objects.requireNonNull(report, "report");
        Map<String, Object> root = map();
        root.put("entries", report.entries());
        List<Map<String, Object>> totals = new ArrayList<>();
        report.totals().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    Map<String, Object> total = map();
                    total.put("currency", entry.getValue().currency());
                    total.put("baseline", entry.getValue().baseline());
                    total.put("actual", entry.getValue().actual());
                    total.put("savings", entry.getValue().savings());
                    total.put("savingsRatio", entry.getValue().savingsRatio());
                    totals.add(total);
                });
        root.put("totals", totals);
        return write(root);
    }

    /**
     * Serializes every model known to a capability registry.
     *
     * @param registry registry to inspect
     * @return compact JSON
     */
    public static String toJson(CapabilityRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        Map<String, Object> root = map();
        List<Map<String, Object>> models = new ArrayList<>();
        for (ModelCapabilities model : registry.all()) {
            models.add(modelCapabilitiesJson(model));
        }
        root.put("models", models);
        return write(root);
    }

    /**
     * Builds the deterministic JSON error returned when a cost approval policy denies a plan.
     *
     * <p>The object contains {@code tool}, {@code code} ({@code approval-required}),
     * {@code provider}, {@code model} and the full {@code cost} estimate including
     * {@code baseline} and {@code actual}. The plan has not been executed.</p>
     *
     * @param tool   tool name
     * @param plan   denied plan
     * @param reason developer-policy reason, may be blank
     * @return compact JSON
     */
    public static String approvalRequired(String tool, GenerationPlan plan, String reason) {
        Objects.requireNonNull(plan, "plan");
        String message = "Plan requires cost approval before execution";
        if (reason != null && !reason.isBlank()) {
            message = message + ": " + reason.trim();
        }
        Map<String, Object> root = map();
        root.put("error", true);
        root.put("tool", tool == null ? "" : tool);
        root.put("code", "approval-required");
        root.put("message", message);
        root.put("planId", plan.planId());
        root.put("modality", plan.modality().name());
        root.put("provider", plan.providerId());
        root.put("model", plan.modelId());
        root.put("currency", plan.cost().currency());
        root.put("baseline", plan.cost().baseline());
        root.put("actual", plan.cost().actual());
        root.put("cost", costJson(plan.cost()));
        return write(root);
    }

    /**
     * Builds a compact JSON error object suitable for a tool result.
     *
     * @param tool    tool name
     * @param code    stable error code
     * @param message human-readable message
     * @return compact JSON
     */
    public static String error(String tool, String code, String message) {
        return error(tool, code, message, List.of());
    }

    /**
     * Builds a compact JSON error object with additional detail lines.
     *
     * @param tool    tool name
     * @param code    stable error code
     * @param message human-readable message
     * @param details additional explanatory lines
     * @return compact JSON
     */
    public static String error(String tool, String code, String message, List<String> details) {
        Map<String, Object> root = map();
        root.put("error", true);
        root.put("tool", tool == null ? "" : tool);
        root.put("code", code == null ? "" : code);
        root.put("message", message == null ? "" : message);
        if (details != null && !details.isEmpty()) {
            root.put("details", List.copyOf(details));
        }
        return write(root);
    }

    private static Map<String, Object> planSummaryJson(GenerationPlan plan) {
        Map<String, Object> root = map();
        planHeaderJson(plan, root);

        switch (plan) {
            case VideoGenerationPlan video -> {
                root.put("generatedFormat", videoFormatJson(video.generatedFormat()));
                root.put("targetFormat", videoFormatJson(video.targetFormat()));
            }
            case AudioGenerationPlan audio -> {
                root.put("generatedFormat", audioFormatJson(audio.generatedFormat()));
                root.put("targetFormat", audioFormatJson(audio.targetFormat()));
            }
            case ImageGenerationPlan image -> {
                root.put("targetCount", image.targetFormat().count());
                root.put("batchSizes", image.batchSizes());
                root.put("generatedFormat", imageFormatJson(image.generatedFormat()));
                root.put("targetFormat", imageFormatJson(image.targetFormat()));
            }
            case VectorGenerationPlan vector -> {
                root.put("dimensions", vector.dimensions());
                root.put("metric", vector.metric().name());
                root.put("textCount", vector.texts().size());
                root.put("batchSizes", vector.batchSizes());
            }
        }

        constraintJson(plan.core().constraints(), root);
        root.put("promptCharacters", plan.core().prompt().originalPrompt().length());
        root.put("prompt", promptSummaryJson(plan.core().prompt()));
        root.put("segmentCount", plan.segments().size());
        root.put("referenceCount", plan.segments().stream()
                .mapToInt(segment -> segment.references().size()).sum());
        root.put("postProcessingCount", plan.postProcessing().size());
        root.put("cost", costJson(plan.cost()));
        root.put("degradations", plan.degradations().stream()
                .map(CuckooJson::degradationJson).toList());
        root.put("attributeKeys", plan.core().attributes().keySet().stream()
                .sorted().toList());
        return root;
    }

    private static void planHeaderJson(GenerationPlan plan, Map<String, Object> root) {
        root.put("planId", plan.planId());
        root.put("modality", plan.modality().name());
        root.put("provider", plan.providerId());
        root.put("model", plan.modelId());
        if (plan instanceof VideoGenerationPlan || plan instanceof AudioGenerationPlan) {
            root.put("targetDurationSeconds", seconds(plan.targetDuration()));
            root.put("generatedDurationSeconds", seconds(generatedDuration(plan)));
            root.put("stretchFactor", plan.stretchFactor());
        }
    }

    private static Map<String, Object> planJson(GenerationPlan plan) {
        Map<String, Object> root = map();
        planHeaderJson(plan, root);

        switch (plan) {
            case VideoGenerationPlan video -> {
                root.put("generatedFormat", videoFormatJson(video.generatedFormat()));
                root.put("targetFormat", videoFormatJson(video.targetFormat()));
            }
            case AudioGenerationPlan audio -> {
                root.put("generatedFormat", audioFormatJson(audio.generatedFormat()));
                root.put("targetFormat", audioFormatJson(audio.targetFormat()));
            }
            case ImageGenerationPlan image -> {
                root.put("targetCount", image.targetFormat().count());
                root.put("batchSizes", image.batchSizes());
                root.put("generatedFormat", imageFormatJson(image.generatedFormat()));
                root.put("targetFormat", imageFormatJson(image.targetFormat()));
            }
            case VectorGenerationPlan vector -> {
                root.put("dimensions", vector.dimensions());
                root.put("metric", vector.metric().name());
                root.put("query", vector.query());
                root.put("textCount", vector.texts().size());
                root.put("batchSizes", vector.batchSizes());
            }
        }

        constraintJson(plan.core().constraints(), root);
        root.put("prompt", promptJson(plan.core().prompt()));
        root.put("segments", plan.segments().stream().map(CuckooJson::segmentJson).toList());
        root.put("postProcessing", plan.postProcessing().stream()
                .map(CuckooJson::operationJson).toList());
        root.put("cost", costJson(plan.cost()));
        root.put("degradations", plan.degradations().stream()
                .map(CuckooJson::degradationJson).toList());
        root.put("attributes", sortedMap(plan.core().attributes()));
        return root;
    }

    private static void constraintJson(ConstraintReport constraints, Map<String, Object> root) {
        root.put("constraintState", constraints.overall().name());
        root.put("constraints", constraints.findings().stream()
                .map(CuckooJson::findingJson).toList());
    }

    private static Map<String, Object> modelAssessmentJson(ModelAssessment assessment) {
        Map<String, Object> root = map();
        root.put("provider", assessment.model().providerId());
        root.put("model", assessment.model().modelId());
        root.put("displayName", assessment.model().displayName());
        root.put("modalities", assessment.model().capabilities().keySet().stream()
                .map(Modality::name).toList());
        root.put("feasible", assessment.feasible());
        root.put("constraintState", assessment.constraints().overall().name());
        root.put("constraints", assessment.constraints().findings().stream()
                .map(CuckooJson::findingJson).toList());
        root.put("cost", costJson(assessment.estimate()));
        return root;
    }

    private static Map<String, Object> modelCapabilitiesJson(ModelCapabilities model) {
        Map<String, Object> root = map();
        root.put("provider", model.providerId());
        root.put("model", model.modelId());
        root.put("displayName", model.displayName());
        root.put("modalities", model.capabilities().keySet().stream()
                .map(Modality::name).toList());
        for (Map.Entry<Modality, ModalityCapability> entry : model.capabilities().entrySet()) {
            switch (entry.getValue()) {
                case VideoCapability video -> root.put("video", videoCapabilityJson(video));
                case AudioCapability audio -> root.put("audio", audioCapabilityJson(audio));
                case ImageCapability image -> root.put("image", imageCapabilityJson(image));
                case VectorCapability vector -> root.put("vector", vectorCapabilityJson(vector));
            }
        }
        root.put("cost", costProfileJson(model.costProfile()));
        root.put("attributes", sortedMap(model.attributes()));
        return root;
    }

    private static Map<String, Object> videoCapabilityJson(VideoCapability capability) {
        Map<String, Object> root = map();
        root.put("durationSeconds", durationRangeJson(capability.durationRange()));
        root.put("aspectRatios", capability.aspectRatios().stream()
                .map(ratio -> ratio.asString()).sorted().toList());
        root.put("resolutions", capability.resolutions().stream()
                .map(Resolution::toString).sorted().toList());
        root.put("features", sortedEnums(capability.features()));
        root.put("referenceLimit", referenceLimitJson(capability.referenceLimit()));
        root.put("frameRates", sortedIntegers(capability.frameRates()));
        root.put("containers", sortedStrings(capability.containers()));
        return root;
    }

    private static Map<String, Object> audioCapabilityJson(AudioCapability capability) {
        Map<String, Object> root = map();
        root.put("durationSeconds", durationRangeJson(capability.durationRange()));
        root.put("sampleRates", sortedIntegers(capability.sampleRates()));
        root.put("maxChannels", capability.maxChannels());
        root.put("formats", sortedStrings(capability.formats()));
        root.put("features", sortedEnums(capability.features()));
        root.put("maxCharacters", capability.maxCharacters());
        return root;
    }

    private static Map<String, Object> imageCapabilityJson(ImageCapability capability) {
        Map<String, Object> root = map();
        root.put("aspectRatios", capability.aspectRatios().stream()
                .map(ratio -> ratio.asString()).sorted().toList());
        root.put("maxResolution", capability.maxResolution().toString());
        root.put("maxBatchSize", capability.maxBatchSize());
        root.put("maxReferenceImages", capability.maxReferenceImages());
        root.put("formats", sortedStrings(capability.formats()));
        root.put("features", sortedEnums(capability.features()));
        return root;
    }

    private static Map<String, Object> vectorCapabilityJson(VectorCapability capability) {
        Map<String, Object> root = map();
        root.put("dimensions", sortedIntegers(capability.dimensions()));
        root.put("metrics", sortedEnums(capability.metrics()));
        root.put("maxBatchSize", capability.maxBatchSize());
        root.put("maxInputTokens", capability.maxInputTokens());
        root.put("features", sortedEnums(capability.features()));
        return root;
    }

    private static Map<String, Object> durationRangeJson(DurationRange range) {
        Map<String, Object> root = map();
        root.put("min", seconds(range.min()));
        root.put("max", seconds(range.max()));
        root.put("step", seconds(range.step()));
        return root;
    }

    private static Map<String, Object> referenceLimitJson(ReferenceLimit limit) {
        Map<String, Object> root = map();
        root.put("images", limit.images());
        root.put("videos", limit.videos());
        root.put("maxAudioSeconds", seconds(limit.maxAudioDuration()));
        return root;
    }

    private static Map<String, Object> costProfileJson(CostProfile profile) {
        Map<String, Object> root = map();
        root.put("currency", profile.currency());
        List<Map<String, Object>> rates = new ArrayList<>();
        for (Map.Entry<CostUnit, BigDecimal> entry : profile.rates().entrySet()) {
            Map<String, Object> rate = map();
            rate.put("unit", entry.getKey().name());
            rate.put("rate", entry.getValue());
            rates.add(rate);
        }
        root.put("rates", rates);
        return root;
    }

    private static Map<String, Object> segmentJson(GenerationSegment segment) {
        Map<String, Object> root = map();
        root.put("index", segment.index());
        root.put("label", segment.label());
        root.put("prompt", segment.prompt());
        if (segment.hasDuration()) {
            root.put("requestedSeconds", seconds(segment.requestedDuration()));
            root.put("generatedSeconds", seconds(segment.generatedDuration()));
            root.put("stretchFactor", segment.stretchFactor());
        }
        root.put("references", segment.references().stream()
                .map(CuckooJson::referenceJson).toList());
        root.put("parameters", sortedMap(segment.providerParameters()));
        return root;
    }

    private static Map<String, Object> referenceJson(MediaReference reference) {
        Map<String, Object> root = map();
        root.put("id", reference.id());
        root.put("role", reference.role().name());
        root.put("location", reference.location().toString());
        root.put("mimeType", reference.mimeType());
        reference.duration().ifPresent(value -> root.put("durationSeconds", seconds(value)));
        reference.resolution().ifPresent(value -> root.put("resolution", value.toString()));
        return root;
    }

    private static Map<String, Object> promptJson(PromptPlan prompt) {
        Map<String, Object> root = map();
        root.put("original", prompt.originalPrompt());
        root.put("compressed", prompt.compressedPrompt());
        root.put("negative", prompt.negativePrompt());
        root.put("compressionRatio", prompt.compressionRatio());
        root.put("injectedCues", prompt.injectedCues());
        root.put("truncated", prompt.truncated());
        root.put("originalCharacters", prompt.originalCharacters());
        root.put("compressedCharacters", prompt.compressedCharacters());
        return root;
    }

    private static Map<String, Object> promptSummaryJson(PromptPlan prompt) {
        Map<String, Object> root = map();
        root.put("compressionRatio", prompt.compressionRatio());
        root.put("injectedCueCount", prompt.injectedCues().size());
        root.put("truncated", prompt.truncated());
        root.put("originalCharacters", prompt.originalCharacters());
        root.put("compressedCharacters", prompt.compressedCharacters());
        root.put("negativePromptCharacters", prompt.negativePrompt() == null
                ? 0 : prompt.negativePrompt().length());
        return root;
    }

    private static Map<String, Object> findingJson(ConstraintFinding finding) {
        Map<String, Object> root = map();
        root.put("kind", finding.kind().name());
        root.put("state", finding.state().name());
        root.put("message", finding.message());
        root.put("requested", finding.requested());
        root.put("actual", finding.actual());
        root.put("remediation", finding.remediation());
        return root;
    }

    private static Map<String, Object> costJson(CostEstimate estimate) {
        Map<String, Object> root = map();
        root.put("currency", estimate.currency());
        root.put("baseline", estimate.baseline());
        root.put("actual", estimate.actual());
        root.put("savings", estimate.savings());
        root.put("savingsRatio", estimate.savingsRatio());
        root.put("lines", estimate.lines().stream()
                .map(line -> {
                    Map<String, Object> value = map();
                    value.put("label", line.label());
                    value.put("unit", line.unit().name());
                    value.put("quantity", line.quantity());
                    value.put("unitPrice", line.unitPrice());
                    value.put("amount", line.amount());
                    return value;
                })
                .toList());
        return root;
    }

    private static Map<String, Object> degradationJson(Degradation degradation) {
        Map<String, Object> root = map();
        root.put("type", degradation.type().name());
        root.put("message", degradation.message());
        root.put("before", degradation.before());
        root.put("after", degradation.after());
        return root;
    }

    private static Map<String, Object> artifactJson(MediaArtifact artifact) {
        Map<String, Object> root = map();
        root.put("location", artifact.location().toString());
        if (artifact.isLocalFile()) {
            root.put("path", artifact.localPath().toString());
        }
        root.put("modality", artifact.modality().name());
        root.put("mimeType", artifact.mimeType());
        artifact.duration().ifPresent(value -> root.put("durationSeconds", seconds(value)));
        artifact.resolution().ifPresent(value -> root.put("resolution", value.toString()));
        root.put("sizeBytes", artifact.sizeBytes());
        if (!artifact.attributes().isEmpty()) {
            root.put("attributes", sortedMap(artifact.attributes()));
        }
        return root;
    }

    private static Map<String, Object> artifactSummaryJson(MediaArtifact artifact) {
        Map<String, Object> root = map();
        if (artifact.isLocalFile()) {
            String fileName = artifact.localPath().getFileName().toString();
            root.put("location", "file:" + fileName);
            root.put("fileName", fileName);
            root.put("localFile", true);
        } else {
            root.put("location", artifact.location().toString());
        }
        root.put("modality", artifact.modality().name());
        root.put("mimeType", artifact.mimeType());
        artifact.duration().ifPresent(value -> root.put("durationSeconds", seconds(value)));
        artifact.resolution().ifPresent(value -> root.put("resolution", value.toString()));
        root.put("sizeBytes", artifact.sizeBytes());
        return root;
    }

    private static Map<String, Object> usageJson(GenerationUsage usage) {
        Map<String, Object> root = map();
        root.put("generatedDurationSeconds", seconds(usage.generatedDuration()));
        root.put("generatedImages", usage.generatedImages());
        root.put("inputTokens", usage.inputTokens());
        root.put("outputTokens", usage.outputTokens());
        root.put("characters", usage.characters());
        root.put("inputAudioDurationSeconds", seconds(usage.inputAudioDuration()));
        return root;
    }

    private static Map<String, Object> videoFormatJson(VideoFormat format) {
        Map<String, Object> root = map();
        root.put("aspectRatio", format.aspectRatio().asString());
        root.put("resolution", format.resolution().toString());
        root.put("fps", format.framesPerSecond());
        root.put("includeAudio", format.includeAudio());
        root.put("container", format.container());
        return root;
    }

    private static Map<String, Object> audioFormatJson(AudioFormat format) {
        Map<String, Object> root = map();
        root.put("container", format.container());
        root.put("sampleRate", format.sampleRate());
        root.put("channels", format.channels());
        root.put("voiceId", format.voiceId());
        root.put("emotion", format.emotion());
        root.put("speed", format.speed());
        return root;
    }

    private static Map<String, Object> imageFormatJson(ImageFormat format) {
        Map<String, Object> root = map();
        root.put("aspectRatio", format.aspectRatio().asString());
        root.put("resolution", format.resolution().toString());
        root.put("count", format.count());
        root.put("container", format.container());
        return root;
    }

    private static Map<String, Object> operationJson(PostProcessOperation operation) {
        Map<String, Object> root = map();
        switch (operation) {
            case PostProcessOperation.Retime retime -> {
                root.put("type", "Retime");
                root.put("factor", retime.factor());
            }
            case PostProcessOperation.Trim trim -> {
                root.put("type", "Trim");
                root.put("startSeconds", seconds(trim.start()));
                root.put("durationSeconds", seconds(trim.duration()));
            }
            case PostProcessOperation.SetFrameRate frameRate -> {
                root.put("type", "SetFrameRate");
                root.put("fps", frameRate.framesPerSecond());
            }
            case PostProcessOperation.Scale scale -> {
                root.put("type", "Scale");
                root.put("resolution", scale.resolution().toString());
            }
            case PostProcessOperation.Crop crop -> {
                root.put("type", "Crop");
                root.put("aspectRatio", crop.aspectRatio().asString());
            }
            case PostProcessOperation.Pad pad -> {
                root.put("type", "Pad");
                root.put("aspectRatio", pad.aspectRatio().asString());
                root.put("color", pad.color());
            }
            case PostProcessOperation.MuxAudio mux -> {
                root.put("type", "MuxAudio");
                root.put("audio", mux.audio().toString());
                root.put("stretchFactor", mux.stretchFactor());
                root.put("normalizeLoudness", mux.normalizeLoudness());
                root.put("replaceOriginalAudio", mux.replaceOriginalAudio());
            }
            case PostProcessOperation.NormalizeLoudness loudness -> {
                root.put("type", "NormalizeLoudness");
                root.put("targetLufs", loudness.targetLufs());
            }
            case PostProcessOperation.ResampleAudio resample -> {
                root.put("type", "ResampleAudio");
                root.put("sampleRate", resample.sampleRate());
                root.put("channels", resample.channels());
            }
            case PostProcessOperation.ResizeImage resize -> {
                root.put("type", "ResizeImage");
                root.put("width", resize.width());
                root.put("height", resize.height());
            }
            case PostProcessOperation.CropImage crop -> {
                root.put("type", "CropImage");
                root.put("aspectRatio", crop.aspectRatio().asString());
            }
            case PostProcessOperation.ToneMap toneMap -> {
                root.put("type", "ToneMap");
                root.put("targetPrimaries", toneMap.targetPrimaries());
                root.put("targetTransfer", toneMap.targetTransfer());
                root.put("targetMatrix", toneMap.targetMatrix());
                root.put("peakNits", toneMap.peakNits());
            }
            case PostProcessOperation.SetVariableFrameRate vfr -> {
                root.put("type", "SetVariableFrameRate");
                root.put("enabled", vfr.enabled());
            }
            case PostProcessOperation.BurnSubtitles subtitles -> {
                root.put("type", "BurnSubtitles");
                root.put("subtitles", subtitles.subtitles().toString());
                root.put("language", subtitles.language());
                root.put("burnIn", subtitles.burnIn());
            }
            case PostProcessOperation.Crossfade crossfade -> {
                root.put("type", "Crossfade");
                root.put("durationSeconds", seconds(crossfade.duration()));
            }
            case PostProcessOperation.MotionInterpolation interpolation -> {
                root.put("type", "MotionInterpolation");
                root.put("algorithm", interpolation.algorithm());
                root.put("targetFramesPerSecond", interpolation.targetFramesPerSecond());
            }
            case PostProcessOperation.RubberbandRetime rubberband -> {
                root.put("type", "RubberbandRetime");
                root.put("factor", rubberband.factor());
            }
            case PostProcessOperation.RemoveSilence silence -> {
                root.put("type", "RemoveSilence");
                root.put("thresholdDb", silence.thresholdDb());
                root.put("minimumSilenceSeconds", seconds(silence.minimumSilence()));
            }
            case PostProcessOperation.TruePeakLimit peak -> {
                root.put("type", "TruePeakLimit");
                root.put("dbtp", peak.dbtp());
            }
            case PostProcessOperation.TruePeakLimitOversampled peak -> {
                root.put("type", "TruePeakLimitOversampled");
                root.put("dbtp", peak.dbtp());
                root.put("oversampleRate", peak.oversampleRate());
                root.put("outputSampleRate", peak.outputSampleRate());
            }
            case PostProcessOperation.ChannelLayout layout -> {
                root.put("type", "ChannelLayout");
                root.put("layout", layout.layout());
            }
            case PostProcessOperation.AutoOrient ignored -> {
                root.put("type", "AutoOrient");
            }
            case PostProcessOperation.ApplyIccProfile icc -> {
                root.put("type", "ApplyIccProfile");
                root.put("profile", icc.profile().toString());
                root.put("renderingIntent", icc.renderingIntent());
            }
            case PostProcessOperation.SmartCrop smartCrop -> {
                root.put("type", "SmartCrop");
                root.put("aspectRatio", smartCrop.aspectRatio().asString());
                root.put("resolution", smartCrop.targetResolution().toString());
                root.put("focus", smartCrop.focus());
            }
            case PostProcessOperation.PadImage pad -> {
                root.put("type", "PadImage");
                root.put("aspectRatio", pad.aspectRatio().asString());
                root.put("color", pad.color());
            }
        }
        return root;
    }

    private static Duration generatedDuration(GenerationPlan plan) {
        return switch (plan) {
            case VideoGenerationPlan video -> video.generatedDuration();
            case AudioGenerationPlan audio -> audio.generatedDuration();
            case ImageGenerationPlan image -> Duration.ZERO;
            case VectorGenerationPlan vector -> Duration.ZERO;
        };
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }

    private static Map<String, String> sortedMap(Map<String, String> values) {
        Map<String, String> ordered = new LinkedHashMap<>();
        values.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));
        return ordered;
    }

    private static List<String> sortedStrings(Collection<String> values) {
        return values.stream().sorted().toList();
    }

    private static List<String> sortedEnums(Collection<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).sorted().toList();
    }

    private static List<Integer> sortedIntegers(Collection<Integer> values) {
        return values.stream().sorted().toList();
    }

    private static Map<String, Object> map() {
        return new LinkedHashMap<>();
    }

    private static ToolOutputDetail detail(ToolOutputDetail detail) {
        return detail == null ? ToolOutputDetail.SUMMARY : detail;
    }

    private static String write(Object value) {
        try {
            return WRITER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize cuckoo4j JSON", exception);
        }
    }
}
