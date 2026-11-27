package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Developer-supplied policy that decides whether a planned, billable generation may execute.
 *
 * <p>{@link CuckooMediaTools} consults the policy immediately before
 * {@link cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline#execute(GenerationPlan)}.
 * Planning and assessment never consult it.</p>
 *
 * <p>The default policy of {@link CuckooMediaTools#CuckooMediaTools(
 * cn.tolim.cuckoo4j.contract.plan.PlanningEngine,
 * cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline)} is {@link #freeOnly()}: a plan with a
 * non-zero estimated actual cost is not executed unless the developer supplies a policy that
 * explicitly allows it. This keeps an accidentally exposed tool from spending money.</p>
 *
 * <p>A custom implementation can consult an external human approval state, for example:</p>
 * <pre>{@code
 * CostApprovalPolicy humanApproval = plan -> approvals.isApproved(plan.planId())
 *         ? CostApprovalPolicy.Decision.allow()
 *         : CostApprovalPolicy.Decision.deny("Awaiting human approval");
 * }</pre>
 *
 * <p>The decision is immutable. A denied plan produces an {@code approval-required} JSON error
 * that includes provider, model, baseline and actual cost, so a caller can record the request,
 * obtain approval through its own channel and call the same tool again.</p>
 */
@FunctionalInterface
public interface CostApprovalPolicy {

    /**
     * Decides whether a plan may execute.
     *
     * @param plan fully planned and priced request
     * @return the decision; {@code null} is treated as a denial by {@link CuckooMediaTools}
     */
    Decision decide(GenerationPlan plan);

    /**
     * Immutable outcome of an approval decision.
     *
     * @param approved whether execution is allowed
     * @param reason   developer-supplied reason; empty when none
     */
    record Decision(boolean approved, String reason) {

        public Decision {
            reason = reason == null ? "" : reason.trim();
        }

        /**
         * @return an approval without a reason
         */
        public static Decision allow() {
            return new Decision(true, "");
        }

        /**
         * @param reason developer-supplied approval note
         * @return an approval with a reason
         */
        public static Decision allow(String reason) {
            return new Decision(true, reason);
        }

        /**
         * @return a denial without a reason
         */
        public static Decision deny() {
            return new Decision(false, "");
        }

        /**
         * @param reason developer-supplied denial reason
         * @return a denial with a reason
         */
        public static Decision deny(String reason) {
            return new Decision(false, reason);
        }
    }

    /**
     * Allows every plan, including billable ones.
     *
     * @return a policy that always approves
     */
    static CostApprovalPolicy allowAll() {
        return plan -> Decision.allow();
    }

    /**
     * Allows only plans whose estimated actual cost is zero.
     *
     * @return a policy that denies any non-zero actual cost
     */
    static CostApprovalPolicy freeOnly() {
        return plan -> plan.cost().actual().signum() == 0
                ? Decision.allow()
                : Decision.deny("Estimated actual cost is non-zero");
    }

    /**
     * Allows plans whose estimated actual cost does not exceed a ceiling in a matching currency.
     *
     * @param maxAmount maximum approved actual cost, must not be negative
     * @param currency  ISO-like currency code expected from plans, must not be blank
     * @return a ceiling policy
     * @throws NullPointerException     when an argument is null
     * @throws IllegalArgumentException when the amount is negative or the currency is blank
     */
    static CostApprovalPolicy upTo(BigDecimal maxAmount, String currency) {
        Objects.requireNonNull(maxAmount, "maxAmount");
        Objects.requireNonNull(currency, "currency");
        if (maxAmount.signum() < 0) {
            throw new IllegalArgumentException("maxAmount must not be negative");
        }
        if (currency.isBlank()) {
            throw new IllegalArgumentException("currency must not be blank");
        }
        BigDecimal ceiling = maxAmount;
        String approvedCurrency = currency.trim();
        return plan -> {
            var cost = plan.cost();
            if (!approvedCurrency.equalsIgnoreCase(cost.currency())) {
                return Decision.deny("Plan currency " + cost.currency()
                        + " does not match approval currency " + approvedCurrency);
            }
            if (cost.actual().compareTo(ceiling) > 0) {
                return Decision.deny("Estimated actual cost "
                        + cost.actual().toPlainString() + " " + cost.currency()
                        + " exceeds the approval ceiling "
                        + ceiling.toPlainString() + " " + approvedCurrency);
            }
            return Decision.allow();
        };
    }
}
