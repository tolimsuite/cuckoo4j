package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CostApprovalPolicyTest {

    private GenerationPlan billablePlan;

    @BeforeEach
    void setUp() {
        DefaultPlanningEngine planner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider())));
        billablePlan = planner.plan(new VideoIntent(
                RequestContext.of("A calm mountain lake"),
                Duration.ofSeconds(30),
                VideoFormat.widescreen720p(false)));
    }

    @Test
    void allowAllApprovesBillablePlan() {
        assertTrue(CostApprovalPolicy.allowAll().decide(billablePlan).approved());
    }

    @Test
    void freeOnlyDeniesBillablePlan() {
        CostApprovalPolicy.Decision decision = CostApprovalPolicy.freeOnly().decide(billablePlan);

        assertFalse(decision.approved());
        assertTrue(decision.reason().contains("non-zero"), decision.reason());
    }

    @Test
    void freeOnlyApprovesZeroCostPlan() {
        ModelCapabilities paid = TestSupport.video();
        ModelCapabilities free = new ModelCapabilities(paid.providerId(), paid.modelId(),
                paid.displayName(), paid.capabilities(), CostProfile.free("USD"), paid.attributes());
        DefaultPlanningEngine freePlanner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider(free))));
        GenerationPlan freePlan = freePlanner.plan(new VideoIntent(
                RequestContext.of("A calm mountain lake"),
                Duration.ofSeconds(15),
                VideoFormat.widescreen720p(false)));

        assertEquals(0, freePlan.cost().actual().signum());
        assertTrue(CostApprovalPolicy.freeOnly().decide(freePlan).approved());
    }

    @Test
    void upToApprovesPlanAtOrBelowCeiling() {
        assertTrue(CostApprovalPolicy.upTo(new BigDecimal("2.00"), "USD")
                .decide(billablePlan).approved());
        assertTrue(CostApprovalPolicy.upTo(billablePlan.cost().actual(), "USD")
                .decide(billablePlan).approved());
    }

    @Test
    void upToDeniesPlanAboveCeilingAndCurrencyMismatch() {
        CostApprovalPolicy.Decision tooExpensive = CostApprovalPolicy
                .upTo(new BigDecimal("1.00"), "USD").decide(billablePlan);
        assertFalse(tooExpensive.approved());
        assertTrue(tooExpensive.reason().contains("exceeds the approval ceiling"),
                tooExpensive.reason());

        CostApprovalPolicy.Decision wrongCurrency = CostApprovalPolicy
                .upTo(new BigDecimal("10.00"), "EUR").decide(billablePlan);
        assertFalse(wrongCurrency.approved());
        assertTrue(wrongCurrency.reason().contains("currency"), wrongCurrency.reason());
    }

    @Test
    void customPolicyCanConsultExternalApprovalState() {
        AtomicBoolean approved = new AtomicBoolean(false);
        CostApprovalPolicy policy = plan -> approved.get()
                ? CostApprovalPolicy.Decision.allow()
                : CostApprovalPolicy.Decision.deny("Awaiting human approval");

        assertFalse(policy.decide(billablePlan).approved());
        approved.set(true);
        assertTrue(policy.decide(billablePlan).approved());
    }

    @Test
    void upToRejectsInvalidArguments() {
        assertThrows(NullPointerException.class,
                () -> CostApprovalPolicy.upTo(null, "USD"));
        assertThrows(NullPointerException.class,
                () -> CostApprovalPolicy.upTo(BigDecimal.ONE, null));
        assertThrows(IllegalArgumentException.class,
                () -> CostApprovalPolicy.upTo(new BigDecimal("-0.01"), "USD"));
        assertThrows(IllegalArgumentException.class,
                () -> CostApprovalPolicy.upTo(BigDecimal.ONE, " "));
    }
}
