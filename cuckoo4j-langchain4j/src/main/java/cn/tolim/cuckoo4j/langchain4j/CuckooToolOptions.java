package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.CostBudget;
import cn.tolim.cuckoo4j.contract.intent.FitMode;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.plan.PlanningPreference;

import java.util.List;
import java.util.Optional;

/**
 * LangChain4j-facing compatibility facade for the shared cuckoo4j tool options.
 *
 * @see cn.tolim.cuckoo4j.ai.CuckooToolOptions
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
        cn.tolim.cuckoo4j.ai.ToolOutputDetail detail) {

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
        detail = detail == null
                ? cn.tolim.cuckoo4j.ai.ToolOutputDetail.SUMMARY : detail;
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
                cn.tolim.cuckoo4j.ai.ToolOutputDetail.SUMMARY);
    }

    public static CuckooToolOptions defaults() {
        return new CuckooToolOptions(Optional.empty(), Optional.empty(), List.of(), List.of(),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                cn.tolim.cuckoo4j.ai.ToolOutputDetail.SUMMARY);
    }

    public static CuckooToolOptions parse(String json) {
        return from(cn.tolim.cuckoo4j.ai.CuckooToolOptions.parse(json));
    }

    public RequestContext applyTo(RequestContext context) {
        return toShared().applyTo(context);
    }

    private cn.tolim.cuckoo4j.ai.CuckooToolOptions toShared() {
        return new cn.tolim.cuckoo4j.ai.CuckooToolOptions(
                budget, compressionPolicy, motionCues, mustKeepPhrases, references,
                preferredProvider, preferredModel, fitMode, preference, detail);
    }

    private static CuckooToolOptions from(cn.tolim.cuckoo4j.ai.CuckooToolOptions options) {
        return new CuckooToolOptions(
                options.budget(),
                options.compressionPolicy(),
                options.motionCues(),
                options.mustKeepPhrases(),
                options.references(),
                options.preferredProvider(),
                options.preferredModel(),
                options.fitMode(),
                options.preference(),
                options.detail());
    }
}
