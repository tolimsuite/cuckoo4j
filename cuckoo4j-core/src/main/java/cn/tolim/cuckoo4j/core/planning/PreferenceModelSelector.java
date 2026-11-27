package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ModelSelector;
import cn.tolim.cuckoo4j.contract.plan.PlanningPreference;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Default selector implementing {@link PlanningPreference} from the request context.
 */
public final class PreferenceModelSelector implements ModelSelector {

    @Override
    public GenerationPlan select(MediaIntent intent, List<GenerationPlan> feasiblePlans) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(feasiblePlans, "feasiblePlans");
        if (feasiblePlans.isEmpty()) {
            throw new IllegalArgumentException("feasiblePlans must not be empty");
        }
        return feasiblePlans.stream()
                .min(comparator(intent.context()))
                .orElseThrow();
    }

    private static Comparator<GenerationPlan> comparator(RequestContext context) {
        String configured = context.attribute(RequestContext.PLANNING_PREFERENCE, "");
        PlanningPreference preference;
        try {
            preference = configured.isBlank()
                    ? PlanningPreference.COST_FIRST
                    : PlanningPreference.valueOf(configured.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new PlanningException(
                    "Unknown planning preference '" + configured + "'; expected one of "
                            + Arrays.toString(PlanningPreference.values()));
        }
        Comparator<GenerationPlan> cost = Comparator.comparing(plan -> plan.core().cost().actual());
        Comparator<GenerationPlan> exactness =
                Comparator.comparingInt(plan -> plan.core().constraints().overall().ordinal());
        Comparator<GenerationPlan> segments = Comparator.comparingInt(plan -> plan.segments().size());
        return switch (preference) {
            case COST_FIRST -> cost.thenComparing(exactness).thenComparing(segments);
            case EXACT_FIRST -> exactness.thenComparing(cost).thenComparing(segments);
            case FEWEST_SEGMENTS -> segments.thenComparing(cost).thenComparing(exactness);
            case BALANCED -> cost.thenComparing(exactness).thenComparing(segments);
        };
    }
}
