package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.error.NoCapableModelException;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.CostBudget;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.AudioGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ConstraintState;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ImageGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningAssessment;
import cn.tolim.cuckoo4j.contract.plan.PlanningPreference;
import cn.tolim.cuckoo4j.contract.plan.VectorGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.VideoGenerationPlan;
import cn.tolim.cuckoo4j.core.TestModels;
import cn.tolim.cuckoo4j.core.prompt.HeuristicPromptCompressor;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultPlanningEngineTest {

    private DefaultPlanningEngine engine(DefaultProviderRegistry registry) {
        return new DefaultPlanningEngine(registry);
    }

    @Test
    void thirtySecondVideoUsesCheaperStretchPlan() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.video("test", "v15", 15, false)));
        DefaultPlanningEngine engine = engine(registry);
        RequestContext context = RequestContext.of("A starship bridge under attack")
                .withMotionCues(List.of("developer motion cue"));
        VideoIntent intent = new VideoIntent(context, java.time.Duration.ofSeconds(30),
                VideoFormat.widescreen720p(false));

        VideoGenerationPlan plan = assertInstanceOf(VideoGenerationPlan.class, engine.plan(intent));

        assertEquals(1, plan.segments().size());
        assertEquals(30, plan.targetDuration().toSeconds());
        assertEquals(15, plan.segments().getFirst().generatedDuration().toSeconds());
        assertEquals(2.0, plan.segments().getFirst().stretchFactor(), 1e-9);
        assertEquals(ConstraintState.ADJUSTABLE, plan.core().constraints().overall());
        assertTrue(plan.cost().baseline().compareTo(plan.cost().actual()) > 0);
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.DURATION_STRETCHED));
        assertTrue(plan.core().prompt().compressedPrompt().contains("developer motion cue"));
        assertEquals(0, plan.core().cost().savingsRatio().compareTo(new BigDecimal("0.5000")));
    }

    @Test
    void plannerDoesNotInventPromptText() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.video("test", "v15", 15, false)));
        VideoIntent intent = VideoIntent.of("A starship bridge under attack", 30,
                VideoFormat.widescreen720p(false));

        VideoGenerationPlan plan = assertInstanceOf(VideoGenerationPlan.class,
                engine(registry).plan(intent));

        assertEquals("A starship bridge under attack", plan.core().prompt().compressedPrompt());
        assertTrue(plan.core().prompt().injectedCues().isEmpty());
        assertTrue(plan.degradations().stream()
                .noneMatch(degradation -> degradation.type() == Degradation.Type.MOTION_CUES_INJECTED));
    }

    @Test
    void exactPolicyRejectsLongVideo() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.video("test", "v15", 15, false)));
        RequestContext context = RequestContext.of("city")
                .withCompressionPolicy(CompressionPolicy.exactOnly());
        VideoIntent intent = new VideoIntent(context, java.time.Duration.ofSeconds(30),
                VideoFormat.widescreen720p(false));

        NoCapableModelException exception = assertThrows(NoCapableModelException.class,
                () -> engine(registry).plan(intent));

        assertTrue(exception.getMessage().contains("Cannot fit"));
    }

    @Test
    void cheapestFeasibleModelWins() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("cheap",
                TestModels.video("cheap", "v15", 15, false)));
        CostProfile expensiveProfile = new CostProfile("USD", Map.of(
                CostUnit.GENERATED_SECOND, new BigDecimal("1.00"),
                CostUnit.REQUEST, new BigDecimal("1.00")));
        registry.register(TestModels.provider("expensive",
                TestModels.video("expensive", "v15", 15, false, expensiveProfile)));
        VideoIntent intent = VideoIntent.of("city", 30, VideoFormat.widescreen720p(false));

        GenerationPlan plan = engine(registry).plan(intent);

        assertEquals("cheap", plan.providerId());
    }

    @Test
    void developerModelSelectorCanOverrideDefaultChoice() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("cheap",
                TestModels.video("cheap", "v15", 15, false)));
        CostProfile expensiveProfile = new CostProfile("USD", Map.of(
                CostUnit.GENERATED_SECOND, new BigDecimal("1.00"),
                CostUnit.REQUEST, new BigDecimal("1.00")));
        registry.register(TestModels.provider("expensive",
                TestModels.video("expensive", "v15", 15, false, expensiveProfile)));
        DefaultPlanningEngine engine = new DefaultPlanningEngine(
                registry,
                new HeuristicPromptCompressor(),
                new ConstraintAnalyzer(),
                new FormatSolver(),
                new TemporalCompressionSolver(),
                new PlanCostEstimator(),
                new AssetHarmonizer(),
                (intent, plans) -> plans.stream()
                        .max(java.util.Comparator.comparing(plan -> plan.cost().actual()))
                        .orElseThrow());

        GenerationPlan plan = engine.plan(VideoIntent.of(
                "city", 30, VideoFormat.widescreen720p(false)));

        assertEquals("expensive", plan.providerId());
    }

    @Test
    void exactFirstPrefersNonStretchedPlanOverCheaperAdjustment() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("cheap",
                TestModels.video("cheap", "v15", 15, false)));
        CostProfile expensiveProfile = new CostProfile("USD", Map.of(
                CostUnit.GENERATED_SECOND, new BigDecimal("1.00"),
                CostUnit.REQUEST, new BigDecimal("1.00")));
        registry.register(TestModels.provider("exact",
                TestModels.video("exact", "v30", 30, false, expensiveProfile)));
        RequestContext context = RequestContext.of("city")
                .withAttribute(RequestContext.PLANNING_PREFERENCE,
                        PlanningPreference.EXACT_FIRST.name());

        GenerationPlan plan = engine(registry).plan(new VideoIntent(
                context, java.time.Duration.ofSeconds(30), VideoFormat.widescreen720p(false)));

        assertEquals("exact", plan.providerId());
        assertEquals(ConstraintState.EXACT, plan.core().constraints().overall());
    }

    @Test
    void fewestSegmentsPreferencePrefersOneLongGeneratedClip() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("cheap",
                TestModels.video("cheap", "v15", 15, false)));
        CostProfile expensiveProfile = new CostProfile("USD", Map.of(
                CostUnit.GENERATED_SECOND, new BigDecimal("1.00"),
                CostUnit.REQUEST, new BigDecimal("1.00")));
        registry.register(TestModels.provider("single",
                TestModels.video("single", "v30", 30, false, expensiveProfile)));
        RequestContext context = RequestContext.of("city")
                .withAttribute(RequestContext.PLANNING_PREFERENCE,
                        PlanningPreference.FEWEST_SEGMENTS.name());

        GenerationPlan plan = engine(registry).plan(new VideoIntent(
                context, java.time.Duration.ofSeconds(40), VideoFormat.widescreen720p(false)));

        assertEquals("single", plan.providerId());
        assertEquals(1, plan.segments().size());
    }

    @Test
    void preferredProviderPinsSelection() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("cheap",
                TestModels.video("cheap", "v15", 15, false)));
        CostProfile expensiveProfile = new CostProfile("USD", Map.of(
                CostUnit.GENERATED_SECOND, new BigDecimal("1.00"),
                CostUnit.REQUEST, new BigDecimal("1.00")));
        registry.register(TestModels.provider("expensive",
                TestModels.video("expensive", "v15", 15, false, expensiveProfile)));
        RequestContext context = RequestContext.of("city")
                .withAttribute(RequestContext.PREFERRED_PROVIDER, "expensive");

        GenerationPlan plan = engine(registry).plan(new VideoIntent(
                context, java.time.Duration.ofSeconds(30), VideoFormat.widescreen720p(false)));

        assertEquals("expensive", plan.providerId());
    }

    @Test
    void sixtySecondAudioCanBeSingleStretchedSegment() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.audio("test", "a30", 30)));
        AudioIntent intent = AudioIntent.of(
                "A calm narration about distant oceans and slow ships.", 60,
                AudioFormat.wav(24_000));

        AudioGenerationPlan plan = assertInstanceOf(AudioGenerationPlan.class, engine(registry).plan(intent));

        assertEquals(1, plan.segments().size());
        assertEquals(30, plan.segments().getFirst().generatedDuration().toSeconds());
        assertEquals(2.0, plan.segments().getFirst().stretchFactor(), 1e-9);
        assertEquals(60, plan.targetDuration().toSeconds());
    }

    @Test
    void longSpeechTextIsSplitAcrossSegments() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.audio("test", "a30", 30)));
        String text = "A calm narration about distant oceans and slow ships. ".repeat(30);
        AudioIntent intent = AudioIntent.of(text, 30, AudioFormat.wav(24_000));

        AudioGenerationPlan plan = assertInstanceOf(AudioGenerationPlan.class, engine(registry).plan(intent));

        assertEquals(2, plan.segments().size());
        assertTrue(plan.segments().stream().allMatch(segment -> segment.prompt().length() <= 1000));
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.TEXT_SPLIT));
    }

    @Test
    void imageCountIsSplitIntoProviderBatches() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.image("test", "image")));
        ImageIntent intent = ImageIntent.of("poster", ImageFormat.square1024(5));

        ImageGenerationPlan plan = assertInstanceOf(ImageGenerationPlan.class, engine(registry).plan(intent));

        assertEquals(List.of(2, 2, 1), plan.batchSizes());
        assertEquals(3, plan.segments().size());
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.BATCH_SPLIT));
    }

    @Test
    void vectorRequestsAreSplitAndKeepQueryMode() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.vector("test", "vec")));
        VectorIntent intent = new VectorIntent(RequestContext.of(""),
                List.of("one", "two", "three", "four", "five"),
                256, DistanceMetric.COSINE, true);

        VectorGenerationPlan plan = assertInstanceOf(VectorGenerationPlan.class, engine(registry).plan(intent));

        assertEquals(List.of(2, 2, 1), plan.batchSizes());
        assertTrue(plan.query());
        assertEquals(5, plan.texts().size());
    }

    @Test
    void costCeilingRejectsAllModels() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.video("test", "v15", 15, false)));
        RequestContext context = RequestContext.of("city")
                .withBudget(CostBudget.of("0.01", "USD"));
        VideoIntent intent = new VideoIntent(context, java.time.Duration.ofSeconds(30),
                VideoFormat.widescreen720p(false));

        NoCapableModelException exception = assertThrows(NoCapableModelException.class,
                () -> engine(registry).plan(intent));

        assertTrue(exception.getMessage().contains("exceeds the request budget"));
    }

    @Test
    void promptBudgetCompressesSegmentsButKeepsCostAuditable() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.video("test", "v15", 15, false)));
        String prompt = "A detailed cinematic scene with many characters. ".repeat(30);
        RequestContext context = RequestContext.of(prompt)
                .withCompressionPolicy(CompressionPolicy.balanced()
                        .withPromptBudgetCharacters(100));
        VideoIntent intent = new VideoIntent(context, java.time.Duration.ofSeconds(10),
                VideoFormat.widescreen720p(false));

        VideoGenerationPlan plan = assertInstanceOf(VideoGenerationPlan.class, engine(registry).plan(intent));

        assertTrue(plan.core().prompt().compressedPrompt().length() <= 100);
        assertTrue(plan.segments().getFirst().prompt().length() <= 100);
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.PROMPT_COMPRESSED));
        assertFalse(plan.core().cost().actual().signum() == 0 && plan.core().cost().baseline().signum() == 0);
    }

    @Test
    void assessmentListsFeasibleAndInfeasibleModels() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("test", TestModels.video("test", "v15", 15, false)));
        VideoIntent intent = VideoIntent.of("city", 30, VideoFormat.widescreen720p(false));

        PlanningAssessment assessment = engine(registry).assess(intent);

        assertEquals(1, assessment.models().size());
        assertTrue(assessment.feasible());
        assertEquals(1, assessment.feasibleModels().size());
        assertTrue(assessment.models().getFirst().constraints().supported());
    }
}