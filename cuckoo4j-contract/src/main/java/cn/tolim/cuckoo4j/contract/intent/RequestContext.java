package cn.tolim.cuckoo4j.contract.intent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Fields shared by every modality request.
 *
 * <p>Recognized attributes include:</p>
 * <ul>
 *   <li>{@code cuckoo4j.preferredProvider} - restrict model selection to one provider</li>
 *   <li>{@code cuckoo4j.preferredModel} - pin a provider model</li>
 *   <li>{@code cuckoo4j.fitMode} - {@code cover} (crop) or {@code contain} (pad) when the target
 *       aspect ratio must be adapted</li>
 * </ul>
 *
 * <p>{@link #motionCues()} is always developer-supplied. cuckoo4j does not ship prompt text.</p>
 */
public record RequestContext(
        String requestId,
        String prompt,
        String negativePrompt,
        List<MediaReference> references,
        List<String> mustKeepPhrases,
        CompressionPolicy compressionPolicy,
        CostBudget budget,
        Map<String, String> attributes,
        List<String> motionCues) {

    public static final String PREFERRED_PROVIDER = "cuckoo4j.preferredProvider";
    public static final String PREFERRED_MODEL = "cuckoo4j.preferredModel";
    public static final String FIT_MODE = "cuckoo4j.fitMode";
    public static final String PLANNING_PREFERENCE = "cuckoo4j.planningPreference";

    public RequestContext {
        requestId = requestId == null || requestId.isBlank()
                ? UUID.randomUUID().toString()
                : requestId;
        prompt = prompt == null ? "" : prompt.trim();
        negativePrompt = negativePrompt == null ? "" : negativePrompt.trim();
        references = references == null ? List.of() : List.copyOf(references);
        mustKeepPhrases = mustKeepPhrases == null ? List.of() : List.copyOf(mustKeepPhrases);
        compressionPolicy = compressionPolicy == null ? CompressionPolicy.balanced() : compressionPolicy;
        budget = budget == null ? CostBudget.unlimited() : budget;
        attributes = attributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        motionCues = motionCues == null ? List.of() : List.copyOf(motionCues);
    }

    /**
     * Compatibility constructor for callers that do not customize temporal prompt cues.
     */
    public RequestContext(
            String requestId,
            String prompt,
            String negativePrompt,
            List<MediaReference> references,
            List<String> mustKeepPhrases,
            CompressionPolicy compressionPolicy,
            CostBudget budget,
            Map<String, String> attributes) {
        this(requestId, prompt, negativePrompt, references, mustKeepPhrases,
                compressionPolicy, budget, attributes, List.of());
    }

    public static RequestContext of(String prompt) {
        return new RequestContext(null, prompt, "", List.of(), List.of(),
                CompressionPolicy.balanced(), CostBudget.unlimited(), Map.of());
    }

    public static RequestContext of(String prompt, String negativePrompt) {
        return new RequestContext(null, prompt, negativePrompt, List.of(), List.of(),
                CompressionPolicy.balanced(), CostBudget.unlimited(), Map.of());
    }

    public String attribute(String key, String fallback) {
        return attributes.getOrDefault(key, fallback);
    }

    public RequestContext withReferences(List<MediaReference> newReferences) {
        return new RequestContext(requestId, prompt, negativePrompt, newReferences, mustKeepPhrases,
                compressionPolicy, budget, attributes, motionCues);
    }

    public RequestContext withCompressionPolicy(CompressionPolicy newPolicy) {
        return new RequestContext(requestId, prompt, negativePrompt, references, mustKeepPhrases,
                newPolicy, budget, attributes, motionCues);
    }

    public RequestContext withBudget(CostBudget newBudget) {
        return new RequestContext(requestId, prompt, negativePrompt, references, mustKeepPhrases,
                compressionPolicy, newBudget, attributes, motionCues);
    }

    public RequestContext withAttribute(String key, String value) {
        Objects.requireNonNull(key, "key");
        LinkedHashMap<String, String> copy = new LinkedHashMap<>(attributes);
        copy.put(key, value);
        return new RequestContext(requestId, prompt, negativePrompt, references, mustKeepPhrases,
                compressionPolicy, budget, copy, motionCues);
    }

    /**
     * Sets developer-supplied cues that may be appended when temporal compression is active.
     * cuckoo4j never supplies prompt text of its own.
     */
    public RequestContext withMotionCues(List<String> newMotionCues) {
        return new RequestContext(requestId, prompt, negativePrompt, references, mustKeepPhrases,
                compressionPolicy, budget, attributes, newMotionCues);
    }
}