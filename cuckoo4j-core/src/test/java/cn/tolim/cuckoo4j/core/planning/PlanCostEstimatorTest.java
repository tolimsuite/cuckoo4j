package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;
import cn.tolim.cuckoo4j.contract.plan.GenerationSegment;
import cn.tolim.cuckoo4j.contract.plan.PromptPlan;
import cn.tolim.cuckoo4j.core.TestModels;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanCostEstimatorTest {

    private final PlanCostEstimator estimator = new PlanCostEstimator();

    @Test
    void thirtySecondBaselineUsesTwoCallsAndActualUsesOne() {
        ModelCapabilities model = TestModels.video("test", "video-15", 15, false);
        VideoIntent intent = VideoIntent.of("A city at night", 30, VideoFormat.widescreen720p(false));
        List<GenerationSegment> segments = List.of(new GenerationSegment(
                0, "video", "A city at night", Duration.ofSeconds(30),
                Duration.ofSeconds(15), 2.0, List.of(), Map.of()));

        CostEstimate estimate = estimator.actual(intent, model, segments);

        assertEquals(new BigDecimal("3.100000"), estimate.baseline());
        assertEquals(new BigDecimal("1.550000"), estimate.actual());
        assertTrue(estimate.savings().compareTo(new BigDecimal("1.5")) > 0);
        assertEquals(new BigDecimal("0.5000"), estimate.savingsRatio());
        assertTrue(estimate.lines().stream()
                .anyMatch(line -> line.unit() == CostUnit.GENERATED_SECOND));
    }

    @Test
    void promptCompressionReducesTokenCostWhenRated() {
        CostProfile profile = new CostProfile("USD", Map.of(
                CostUnit.REQUEST, new BigDecimal("0.01"),
                CostUnit.THOUSAND_TOKENS, new BigDecimal("1.00")));
        ModelCapabilities model = new ModelCapabilities(
                "test", "token-video", "token-video",
                TestModels.video("test", "base", 15, false).capabilities(),
                profile, Map.of());
        VideoIntent intent = new VideoIntent(
                RequestContext.of("A very long prompt ".repeat(50)),
                Duration.ofSeconds(10),
                VideoFormat.widescreen720p(false));
        PromptPlan prompt = new PromptPlan(
                "A very long prompt ".repeat(50),
                "A short prompt",
                "", 0.1, List.of(), true, 950, 14);
        GenerationSegment segment = new GenerationSegment(
                0, "video", prompt.compressedPrompt(), Duration.ofSeconds(10),
                Duration.ofSeconds(10), 1.0, List.of(), Map.of());

        CostEstimate estimate = estimator.actual(intent, model, List.of(segment));

        assertTrue(estimate.baseline().compareTo(estimate.actual()) > 0);
    }

    @Test
    void zeroRatesProduceZeroCost() {
        ModelCapabilities model = new ModelCapabilities(
                "test", "free", "free",
                TestModels.video("test", "base", 15, false).capabilities(),
                CostProfile.free("USD"), Map.of());
        VideoIntent intent = VideoIntent.of("free", 10, VideoFormat.widescreen720p(false));

        CostEstimate estimate = estimator.baseline(intent, model);

        assertEquals(0, estimate.baseline().signum());
        assertEquals(0, estimate.actual().signum());
    }
}