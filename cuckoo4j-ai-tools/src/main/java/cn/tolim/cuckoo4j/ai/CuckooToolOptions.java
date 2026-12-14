package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.CostBudget;
import cn.tolim.cuckoo4j.contract.intent.FitMode;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.ReferenceRole;
import cn.tolim.cuckoo4j.contract.plan.PlanningPreference;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Developer- or model-supplied options for cuckoo4j agent tools, parsed from a JSON object.
 *
 * <p>Options carry policy, not content: they never contain prompt text and this class never
 * creates prompt text. Prompts are always separate tool arguments. Every field is optional;
 * {@link #defaults()} applies no overrides.</p>
 *
 * <p>The JSON shape is:</p>
 * <pre>{@code
 * {
 *   "budget": {"maxCost": 1.50, "currency": "USD"},
 *   "compression": {  // "compressionPolicy" is accepted as an equivalent alias
 *
 *     "enabled": true,
 *     "promptCompression": true,
 *     "temporalStretch": true,
 *     "recursiveSplit": true,
 *     "resolutionDowngrade": true,
 *     "assetReduction": true,
 *     "audioDrop": false,
 *     "injectMotionCues": true,
 *     "maxSlowdownFactor": 2.0,
 *     "maxSpeedupFactor": 2.0,
 *     "maxSegments": 4,
 *     "promptBudgetCharacters": 800,
 *     "preserveNegativePrompt": true
 *   },
 *   "motionCues": ["slow pan to the right"],
 *   "mustKeepPhrases": ["mountain lake"],
 *   "references": [
 *     {"uri": "file:///tmp/frame.png", "role": "FIRST_FRAME", "mimeType": "image/png"}
 *   ],
 *   "preferredProvider": "provider-id",
 *   "preferredModel": "model-id",
 *   "fitMode": "cover",
 *   "detail": "summary"
 * }
 * }</pre>
 *
 * <p>Parsing is strict by design. Unknown fields are rejected so a typo in a cost ceiling, a
 * compression switch or a preference cannot be silently ignored. Reference URIs must be absolute
 * URIs with a scheme. Parsing a URI does not make it safe to read or upload, so tool adapters also
 * apply a {@link ReferenceAccessPolicy} and deny local references by default. Costs must be
 * non-negative decimals; reference roles must be names from {@link ReferenceRole}; {@code fitMode}
 * must be {@code cover} or {@code contain}. Compression fields that are not supplied take their
 * values from {@link CompressionPolicy#balanced()}. All violations raise
 * {@link IllegalArgumentException} with a field-specific message, which the tools return as an
 * {@code INVALID_ARGUMENT} JSON error.</p>
 *
 * <p>{@code detail} controls tool output and defaults to {@code summary}. Summary output omits
 * full prompt text, segments and local absolute paths; {@code detail} restores the complete view
 * for trusted developer workflows.</p>
 */
public record CuckooToolOptions(
        Optional<CostBudget> budget,
        Optional<CompressionPolicy> compressionPolicy,
        List<String> motionCues,
        List<String> mustKeepPhrases,
        List<MediaReference> references,
        Optional<String> preferredProvider,
        Optional<String> preferredModel,
        Optional<FitMode> fitMode,
        Optional<PlanningPreference> preference,
        ToolOutputDetail detail) {

    /**
     * Compact field guide embedded in agent tool descriptions.
     *
     * <p>It is a constant so annotations in framework adapters can include the field names without
     * requiring models to guess the policy JSON shape.</p>
     */
    public static final String JSON_HINT = "Options JSON object. Fields: "
            + "budget{maxCost,currency}, compression{enabled,promptCompression,temporalStretch,"
            + "recursiveSplit,resolutionDowngrade,assetReduction,audioDrop,injectMotionCues,"
            + "maxSlowdownFactor,maxSpeedupFactor,maxSegments,promptBudgetCharacters,"
            + "preserveNegativePrompt}, motionCues[], mustKeepPhrases[], "
            + "references[{uri,role,mimeType}], preferredProvider, preferredModel, fitMode, "
            + "preference, detail(summary|detail). Unknown fields are rejected. Blank means "
            + "defaults; summary is the default.";

    private static final Set<String> ROOT_FIELDS = Set.of(
            "budget", "compression", "compressionPolicy", "motionCues", "mustKeepPhrases",
            "references", "preferredProvider", "preferredModel", "fitMode", "preference",
            "detail");
    private static final Set<String> BUDGET_FIELDS = Set.of("maxCost", "currency");
    private static final Set<String> COMPRESSION_FIELDS = Set.of(
            "enabled", "promptCompression", "temporalStretch", "recursiveSplit",
            "resolutionDowngrade", "assetReduction", "audioDrop", "injectMotionCues",
            "maxSlowdownFactor", "maxSpeedupFactor", "maxSegments", "promptBudgetCharacters",
            "preserveNegativePrompt");
    private static final Set<String> REFERENCE_FIELDS = Set.of("uri", "role", "mimeType");

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    public CuckooToolOptions {
        budget = budget == null ? Optional.empty() : budget;
        compressionPolicy = compressionPolicy == null ? Optional.empty() : compressionPolicy;
        motionCues = motionCues == null ? List.of() : List.copyOf(motionCues);
        mustKeepPhrases = mustKeepPhrases == null ? List.of() : List.copyOf(mustKeepPhrases);
        references = references == null ? List.of() : List.copyOf(references);
        preferredProvider = preferredProvider == null ? Optional.empty() : preferredProvider;
        preferredModel = preferredModel == null ? Optional.empty() : preferredModel;
        fitMode = fitMode == null ? Optional.empty() : fitMode;
        preference = preference == null ? Optional.empty() : preference;
        detail = detail == null ? ToolOutputDetail.SUMMARY : detail;
    }

    /**
     * Compatibility constructor using summary output detail.
     *
     * @param budget            optional cost ceiling
     * @param compressionPolicy optional compression overrides
     * @param motionCues        developer-supplied temporal cues
     * @param mustKeepPhrases   phrases prompt compression must preserve
     * @param references        reference assets
     * @param preferredProvider optional provider preference
     * @param preferredModel    optional model preference
     * @param fitMode           optional fit mode
     * @param preference        optional planning preference
     */
    public CuckooToolOptions(
            Optional<CostBudget> budget,
            Optional<CompressionPolicy> compressionPolicy,
            List<String> motionCues,
            List<String> mustKeepPhrases,
            List<MediaReference> references,
            Optional<String> preferredProvider,
            Optional<String> preferredModel,
            Optional<FitMode> fitMode,
            Optional<PlanningPreference> preference) {
        this(budget, compressionPolicy, motionCues, mustKeepPhrases, references,
                preferredProvider, preferredModel, fitMode, preference,
                ToolOutputDetail.SUMMARY);
    }

    /**
     * Options that apply no overrides.
     *
     * @return empty options
     */
    public static CuckooToolOptions defaults() {
        return new CuckooToolOptions(Optional.empty(), Optional.empty(), List.of(), List.of(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                ToolOutputDetail.SUMMARY);
    }

    /**
     * Parses a developer- or LLM-supplied JSON object.
     *
     * <p>A {@code null}, blank or whitespace-only string returns {@link #defaults()}.</p>
     *
     * @param json JSON object with option fields
     * @return immutable parsed options
     * @throws IllegalArgumentException when the JSON is malformed, a field has the wrong type or
     *                                  value, or an unknown field is present
     */
    public static CuckooToolOptions parse(String json) {
        if (json == null || json.isBlank()) {
            return defaults();
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "Invalid options JSON: " + exception.getOriginalMessage());
        }
        if (root == null || root.isNull()) {
            return defaults();
        }
        requireObject(root, "options");
        rejectUnknown(root, "options", ROOT_FIELDS);

        Optional<CostBudget> budget = optionalObject(root, "budget", "options")
                .map(CuckooToolOptions::budget);
        Optional<JsonNode> compressionNode = optionalObject(root, "compression", "options");
        if (compressionNode.isPresent() && root.hasNonNull("compressionPolicy")) {
            throw new IllegalArgumentException(
                    "Specify either 'compression' or 'compressionPolicy', not both");
        }
        Optional<CompressionPolicy> compression = compressionNode
                .or(() -> optionalObject(root, "compressionPolicy", "options"))
                .map(CuckooToolOptions::compression);
        List<String> motionCues = stringList(root.get("motionCues"), "motionCues");
        List<String> mustKeepPhrases = stringList(root.get("mustKeepPhrases"), "mustKeepPhrases");
        List<MediaReference> references = references(root.get("references"));
        Optional<String> preferredProvider = optionalText(root, "preferredProvider", "options");
        Optional<String> preferredModel = optionalText(root, "preferredModel", "options");
        Optional<FitMode> fitMode = optionalText(root, "fitMode", "options").map(value ->
                parseFitMode(value, "fitMode"));
        Optional<PlanningPreference> preference = optionalText(root, "preference", "options")
                .map(value -> parsePreference(value, "preference"));
        ToolOutputDetail detail = optionalText(root, "detail", "options")
                .map(ToolOutputDetail::parse)
                .orElse(ToolOutputDetail.SUMMARY);

        return new CuckooToolOptions(budget, compression, motionCues, mustKeepPhrases,
                references, preferredProvider, preferredModel, fitMode, preference, detail);
    }

    /**
     * Applies these options to a request context without touching its prompt or negative prompt.
     *
     * <p>Absent optional fields and empty lists leave the corresponding base value unchanged.
     * Preferred provider, preferred model and fit mode are written as the documented
     * {@link RequestContext} attributes.</p>
     *
     * @param context base context built by the tool, must not be null
     * @return a new context with these options applied
     */
    public RequestContext applyTo(RequestContext context) {
        Objects.requireNonNull(context, "context");
        Map<String, String> attributes = new LinkedHashMap<>(context.attributes());
        preferredProvider.ifPresent(value ->
                attributes.put(RequestContext.PREFERRED_PROVIDER, value));
        preferredModel.ifPresent(value ->
                attributes.put(RequestContext.PREFERRED_MODEL, value));
        fitMode.ifPresent(value ->
                attributes.put(RequestContext.FIT_MODE, value.name().toLowerCase(Locale.ROOT)));
        preference.ifPresent(value ->
                attributes.put(RequestContext.PLANNING_PREFERENCE, value.name()));
        return new RequestContext(
                context.requestId(),
                context.prompt(),
                context.negativePrompt(),
                references.isEmpty() ? context.references() : references,
                mustKeepPhrases.isEmpty() ? context.mustKeepPhrases() : mustKeepPhrases,
                compressionPolicy.orElse(context.compressionPolicy()),
                budget.orElse(context.budget()),
                attributes,
                motionCues.isEmpty() ? context.motionCues() : motionCues);
    }

    private static CostBudget budget(JsonNode node) {
        rejectUnknown(node, "budget", BUDGET_FIELDS);
        BigDecimal maxCost = decimal(node, "maxCost", "budget");
        if (maxCost.signum() < 0) {
            throw new IllegalArgumentException("budget.maxCost must not be negative");
        }
        String currency = requiredText(node, "currency", "budget");
        return CostBudget.of(maxCost, currency);
    }

    private static CompressionPolicy compression(JsonNode node) {
        rejectUnknown(node, "compression", COMPRESSION_FIELDS);
        CompressionPolicy base = CompressionPolicy.balanced();
        return new CompressionPolicy(
                bool(node, "enabled", base.enabled(), "compression"),
                bool(node, "promptCompression", base.promptCompression(), "compression"),
                bool(node, "temporalStretch", base.temporalStretch(), "compression"),
                bool(node, "recursiveSplit", base.recursiveSplit(), "compression"),
                bool(node, "resolutionDowngrade", base.resolutionDowngrade(), "compression"),
                bool(node, "assetReduction", base.assetReduction(), "compression"),
                bool(node, "audioDrop", base.audioDrop(), "compression"),
                bool(node, "injectMotionCues", base.injectMotionCues(), "compression"),
                number(node, "maxSlowdownFactor", base.maxSlowdownFactor(), "compression"),
                number(node, "maxSpeedupFactor", base.maxSpeedupFactor(), "compression"),
                integer(node, "maxSegments", base.maxSegments(), "compression"),
                integer(node, "promptBudgetCharacters", base.promptBudgetCharacters(), "compression"),
                bool(node, "preserveNegativePrompt", base.preserveNegativePrompt(), "compression"));
    }

    private static List<MediaReference> references(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("references must be an array of objects");
        }
        List<MediaReference> references = new ArrayList<>(node.size());
        for (int index = 0; index < node.size(); index++) {
            references.add(reference(node.get(index), index));
        }
        return List.copyOf(references);
    }

    private static MediaReference reference(JsonNode node, int index) {
        String path = "references[" + index + "]";
        requireObject(node, path);
        rejectUnknown(node, path, REFERENCE_FIELDS);
        String rawUri = requiredText(node, "uri", path);
        URI uri;
        try {
            uri = new URI(rawUri);
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException(
                    path + ".uri is not a valid URI: " + rawUri);
        }
        if (!uri.isAbsolute() || uri.getScheme() == null || uri.getScheme().isBlank()) {
            throw new IllegalArgumentException(
                    path + ".uri must be an absolute URI with a scheme: " + rawUri);
        }
        ReferenceRole role = optionalText(node, "role", path)
                .map(value -> parseRole(value, path + ".role"))
                .orElse(ReferenceRole.OTHER);
        String mimeType = optionalText(node, "mimeType", path).orElse(null);
        return new MediaReference(null, uri, role, mimeType,
                Optional.empty(), Optional.empty(), Map.of());
    }

    private static PlanningPreference parsePreference(String value, String field) {
        String normalized = value.trim()
                .replace('-', '_')
                .replaceAll("([a-z])([A-Z])", "$1_$2")
                .toUpperCase(Locale.ROOT);
        try {
            return PlanningPreference.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(field + " has unknown value '" + value
                    + "'; expected one of " + Arrays.stream(PlanningPreference.values())
                    .map(Enum::name).toList());
        }
    }

    private static ReferenceRole parseRole(String value, String field) {
        String normalized = value.trim().toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        try {
            return ReferenceRole.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(field + " has unknown value '" + value
                    + "'; expected one of " + Arrays.stream(ReferenceRole.values())
                    .map(Enum::name).toList());
        }
    }

    private static FitMode parseFitMode(String value, String field) {
        try {
            return FitMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(field + " has unknown value '" + value
                    + "'; expected one of " + Arrays.stream(FitMode.values())
                    .map(Enum::name).toList());
        }
    }

    private static List<String> stringList(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException(field + " must be an array of strings");
        }
        List<String> values = new ArrayList<>(node.size());
        for (int index = 0; index < node.size(); index++) {
            JsonNode element = node.get(index);
            if (!element.isTextual()) {
                throw new IllegalArgumentException(
                        field + "[" + index + "] must be a string");
            }
            String value = element.textValue().trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException(
                        field + "[" + index + "] must not be blank");
            }
            values.add(value);
        }
        return List.copyOf(values);
    }

    private static Optional<JsonNode> optionalObject(JsonNode parent, String field, String path) {
        JsonNode node = parent.get(field);
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        requireObject(node, path + "." + field);
        return Optional.of(node);
    }

    private static Optional<String> optionalText(JsonNode parent, String field, String path) {
        JsonNode node = parent.get(field);
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        if (!node.isTextual()) {
            throw new IllegalArgumentException(path + "." + field + " must be a string");
        }
        String value = node.textValue().trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(path + "." + field + " must not be blank");
        }
        return Optional.of(value);
    }

    private static String requiredText(JsonNode parent, String field, String path) {
        return optionalText(parent, field, path).orElseThrow(() -> new IllegalArgumentException(
                path + "." + field + " is required"));
    }

    private static BigDecimal decimal(JsonNode parent, String field, String path) {
        JsonNode node = parent.get(field);
        if (node == null || node.isNull()) {
            throw new IllegalArgumentException(path + "." + field + " is required");
        }
        return decimalValue(node, path + "." + field);
    }

    private static BigDecimal decimalValue(JsonNode node, String field) {
        if (node.isNumber()) {
            return node.decimalValue();
        }
        if (node.isTextual()) {
            try {
                return new BigDecimal(node.textValue().trim());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(field + " must be a decimal: "
                        + node.textValue());
            }
        }
        throw new IllegalArgumentException(field + " must be a decimal");
    }

    private static boolean bool(JsonNode parent, String field, boolean fallback, String path) {
        JsonNode node = parent.get(field);
        if (node == null || node.isNull()) {
            return fallback;
        }
        if (!node.isBoolean()) {
            throw new IllegalArgumentException(path + "." + field + " must be true or false");
        }
        return node.booleanValue();
    }

    private static double number(JsonNode parent, String field, double fallback, String path) {
        JsonNode node = parent.get(field);
        if (node == null || node.isNull()) {
            return fallback;
        }
        BigDecimal value = decimalValue(node, path + "." + field);
        double result = value.doubleValue();
        if (!Double.isFinite(result)) {
            throw new IllegalArgumentException(path + "." + field + " must be finite");
        }
        return result;
    }

    private static int integer(JsonNode parent, String field, int fallback, String path) {
        JsonNode node = parent.get(field);
        if (node == null || node.isNull()) {
            return fallback;
        }
        BigDecimal value = decimalValue(node, path + "." + field);
        try {
            return value.intValueExact();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(path + "." + field + " must be an integer");
        }
    }

    private static void requireObject(JsonNode node, String path) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException(path + " must be a JSON object");
        }
    }

    private static void rejectUnknown(JsonNode object, String path, Set<String> allowed) {
        object.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) {
                throw new IllegalArgumentException(
                        "Unknown field '" + field + "' in " + path);
            }
        });
    }
}
