package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;

import java.math.BigDecimal;

/**
 * Developer-supplied policy that decides whether a planned, billable generation may execute.
 *
 * <p>This is the LangChain4j-facing compatibility type. The same policy contract is shared through
 * {@link cn.tolim.cuckoo4j.ai.CostApprovalPolicy} for other agent frameworks.</p>
 */
@FunctionalInterface
public interface CostApprovalPolicy {

    Decision decide(GenerationPlan plan);

    record Decision(boolean approved, String reason) {

        public Decision {
            reason = reason == null ? "" : reason.trim();
        }

        public static Decision allow() {
            return new Decision(true, "");
        }

        public static Decision allow(String reason) {
            return new Decision(true, reason);
        }

        public static Decision deny() {
            return new Decision(false, "");
        }

        public static Decision deny(String reason) {
            return new Decision(false, reason);
        }
    }

    static CostApprovalPolicy allowAll() {
        var delegate = cn.tolim.cuckoo4j.ai.CostApprovalPolicy.allowAll();
        return plan -> adapt(delegate.decide(plan));
    }

    static CostApprovalPolicy freeOnly() {
        var delegate = cn.tolim.cuckoo4j.ai.CostApprovalPolicy.freeOnly();
        return plan -> adapt(delegate.decide(plan));
    }

    static CostApprovalPolicy upTo(BigDecimal maxAmount, String currency) {
        var delegate = cn.tolim.cuckoo4j.ai.CostApprovalPolicy.upTo(maxAmount, currency);
        return plan -> adapt(delegate.decide(plan));
    }

    private static Decision adapt(cn.tolim.cuckoo4j.ai.CostApprovalPolicy.Decision decision) {
        return new Decision(decision.approved(), decision.reason());
    }
}
