package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate;
import cn.tolim.cuckoo4j.contract.plan.CostEstimate.CostLine;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapabilityValueTest {

    @Test
    void aspectRatioIsNormalizedAndParsed() {
        assertEquals(AspectRatio.WIDESCREEN_16_9, new AspectRatio(1920, 1080));
        assertEquals(AspectRatio.WIDESCREEN_16_9, AspectRatio.parse("16:9"));
        assertEquals(AspectRatio.PORTRAIT_9_16, AspectRatio.parse("9x16"));
        assertEquals("16:9", AspectRatio.WIDESCREEN_16_9.asString());
        assertEquals(new Resolution(1024, 576),
                AspectRatio.WIDESCREEN_16_9.resolveWithin(new Resolution(1024, 1024)));
    }

    @Test
    void resolutionAndDurationRangeGuardTheirInputs() {
        assertEquals(new Resolution(1280, 720), Resolution.parse("1280x720"));
        assertThrows(IllegalArgumentException.class, () -> new Resolution(0, 100));

        DurationRange range = DurationRange.ofSeconds(4, 15);
        assertEquals(Duration.ofSeconds(15), range.snapUp(Duration.ofMillis(14_400)));
        assertEquals(Duration.ofSeconds(4), range.snapDown(Duration.ofSeconds(1)));
        assertTrue(range.contains(Duration.ofSeconds(10)));
        assertFalse(range.contains(Duration.ofSeconds(16)));
        assertEquals(Duration.ofSeconds(15), range.clamp(Duration.ofSeconds(30)));
        assertThrows(IllegalArgumentException.class, () -> DurationRange.ofSeconds(20, 10));
    }

    @Test
    void modelCapabilitiesValidateModalityMapping() {
        VideoCapability video = VideoCapability.standard(
                DurationRange.ofSeconds(4, 15),
                java.util.Set.of(AspectRatio.WIDESCREEN_16_9),
                java.util.Set.of(Resolution.HD_720),
                java.util.Set.of(VideoCapability.Feature.TEXT_TO_VIDEO),
                0, 0, Duration.ZERO);
        ModelCapabilities model = ModelCapabilities.video("p", "m", video,
                CostProfile.of("USD", Map.of(CostUnit.GENERATED_SECOND, new BigDecimal("0.1"))));

        assertTrue(model.supports(Modality.VIDEO));
        assertFalse(model.supports(Modality.IMAGE));
        assertEquals(video, model.video().orElseThrow());
        assertEquals("p/m", model.key());
        assertThrows(IllegalArgumentException.class, () -> new ModelCapabilities(
                "p", "m", "m",
                Map.of(Modality.VIDEO, (ModalityCapability) new AudioCapability(
                        DurationRange.ofSeconds(1, 2),
                        java.util.Set.of(24_000), 1, java.util.Set.of("wav"),
                        java.util.Set.of(AudioCapability.Feature.TEXT_TO_SPEECH), 100)),
                CostProfile.free("USD"), Map.of()));
    }

    @Test
    void costEstimateReportsSavingsAndValidatesAmounts() {
        CostEstimate estimate = new CostEstimate("USD",
                new BigDecimal("3.10"), new BigDecimal("1.55"),
                List.of(new CostLine("requests", CostUnit.REQUEST,
                        BigDecimal.ONE, new BigDecimal("0.05"), new BigDecimal("0.05"))));

        assertEquals(new BigDecimal("1.550000"), estimate.savings());
        assertEquals(new BigDecimal("0.5000"), estimate.savingsRatio());
        assertTrue(estimate.savings().signum() > 0);
        assertThrows(IllegalArgumentException.class,
                () -> new CostEstimate("USD", new BigDecimal("-1"), BigDecimal.ZERO, List.of()));
    }

    @Test
    void requestContextProvidesSafeDefaultsAndPreferredKeys() {
        RequestContext context = RequestContext.of("prompt")
                .withAttribute(RequestContext.PREFERRED_MODEL, "model-a");
        VideoIntent intent = new VideoIntent(context, Duration.ofSeconds(5),
                VideoFormat.widescreen720p(false));

        assertFalse(context.requestId().isBlank());
        assertEquals("model-a", intent.context().attribute(RequestContext.PREFERRED_MODEL, ""));
        assertTrue(intent.context().budget().isUnlimited());
        assertThrows(IllegalArgumentException.class,
                () -> VideoIntent.of("x", 0, VideoFormat.widescreen720p(false)));
    }
}