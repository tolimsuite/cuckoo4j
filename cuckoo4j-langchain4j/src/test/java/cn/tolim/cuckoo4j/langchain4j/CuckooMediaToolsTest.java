package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.ai.ReferenceAccessPolicy;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooMediaToolsTest {

    @TempDir
    Path temp;

    private CuckooMediaTools tools;
    private DefaultPlanningEngine planner;
    private TestSupport.FakePipeline pipeline;

    @BeforeEach
    void setUp() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry(List.of(TestSupport.provider()));
        planner = new DefaultPlanningEngine(registry);
        pipeline = new TestSupport.FakePipeline(planner, temp.resolve("artifacts"));
        tools = new CuckooMediaTools(planner, pipeline, CostApprovalPolicy.allowAll());
    }

    @Test
    void planVideoReportsStretchCostAndDegradation() {
        String json = tools.planVideo("A calm mountain lake at sunrise", 30, "16:9", "720p");

        assertTrue(json.contains("\"provider\":\"fake\""), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertTrue(json.contains("\"planId\":\""), json);
        assertTrue(json.contains("\"targetDurationSeconds\":30.0"), json);
        assertTrue(json.contains("\"generatedDurationSeconds\":15.0"), json);
        assertTrue(json.contains("\"stretchFactor\":2.0"), json);
        assertTrue(json.contains("\"cost\":{"), json);
        assertTrue(json.contains("\"actual\":"), json);
        assertTrue(json.contains("DURATION_STRETCHED"), json);
        assertTrue(json.contains("\"segmentCount\":1"), json);
        assertFalse(json.contains("\"segments\":["), json);
        assertFalse(json.contains("A calm mountain lake at sunrise"), json);
        assertTrue(json.contains("\"constraintState\":\"ADJUSTABLE\""), json);
        assertFalse(json.contains("apiKey"), json);
        assertFalse(json.contains("api_key"), json);
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void assessVideoReportsFeasibility() {
        String json = tools.assessVideo("A calm mountain lake", 30, "16:9", "1080p");

        assertTrue(json.contains("\"feasible\":true"), json);
        assertTrue(json.contains("\"modality\":\"VIDEO\""), json);
        assertTrue(json.contains("\"provider\":\"fake\""), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertTrue(json.contains("\"constraintState\":\"ADJUSTABLE\""), json);
    }

    @Test
    void generateVideoExecutesPlanAndHidesAbsolutePathsByDefault() {
        String json = tools.generateVideo("A calm mountain lake", 30, "16:9", "720p");

        assertEquals(1, pipeline.executions().size());
        Path artifact = temp.resolve("artifacts").resolve("artifact-1.mp4");
        assertTrue(json.contains("\"fileName\":\"artifact-1.mp4\""), json);
        assertTrue(json.contains("\"location\":\"file:artifact-1.mp4\""), json);
        assertFalse(json.contains(artifact.toUri().toString()), json);
        assertFalse(json.contains("\"path\":\"" + artifact + "\""), json);
        assertTrue(json.contains("\"providerTaskIds\":[\"fake-task-1\"]"), json);
        assertTrue(json.contains("\"cost\":{"), json);
        assertTrue(json.contains("\"mimeType\":\"video/mp4\""), json);
    }

    @Test
    void plansAudioAndImageThroughTheSameTools() {
        String audio = tools.planAudio("A calm narration about the sea", 30, "voice-1");
        assertTrue(audio.contains("\"model\":\"audio-15\""), audio);
        assertTrue(audio.contains("\"stretchFactor\":2.0"), audio);
        assertTrue(audio.contains("\"voiceId\":\"voice-1\""), audio);
        assertTrue(audio.contains("\"sampleRate\":24000"), audio);

        String image = tools.planImage("A silver city poster", 3, "1:1");
        assertTrue(image.contains("\"model\":\"image-1024\""), image);
        assertTrue(image.contains("\"targetCount\":3"), image);
        assertTrue(image.contains("\"batchSizes\":[2,1]"), image);
        assertTrue(image.contains("\"aspectRatio\":\"1:1\""), image);
    }

    @Test
    void capabilitiesAndCostReportAreJson() {
        String capabilities = tools.capabilities();
        assertTrue(capabilities.contains("\"models\":["), capabilities);
        assertTrue(capabilities.contains("\"provider\":\"fake\""), capabilities);
        assertTrue(capabilities.contains("\"modalities\":[\"VIDEO\"]"), capabilities);
        assertTrue(capabilities.contains("\"modalities\":[\"AUDIO\"]"), capabilities);
        assertTrue(capabilities.contains("\"modalities\":[\"IMAGE\"]"), capabilities);
        assertTrue(capabilities.contains("\"durationSeconds\":{\"min\":1.0,\"max\":15.0,\"step\":1.0}"),
                capabilities);

        String report = tools.costReport();
        assertTrue(report.contains("\"entries\":0"), report);
        assertTrue(report.contains("\"totals\":[]"), report);
    }

    @Test
    void invalidArgumentsReturnJsonErrors() {
        String blankPrompt = tools.planVideo("   ", 30, "16:9", "720p");
        assertTrue(blankPrompt.contains("\"error\":true"), blankPrompt);
        assertTrue(blankPrompt.contains("\"code\":\"INVALID_ARGUMENT\""), blankPrompt);

        String badRatio = tools.planImage("A poster", 1, "not-a-ratio");
        assertTrue(badRatio.contains("\"error\":true"), badRatio);
        assertTrue(badRatio.contains("\"code\":\"INVALID_ARGUMENT\""), badRatio);
    }

    @Test
    void infeasibleRequestReturnsNoCapableModelError() {
        String json = tools.planVideo("A very long documentary", 300, "16:9", "720p");

        assertTrue(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"code\":\"NO_CAPABLE_MODEL\""), json);
        assertTrue(json.contains("\"details\":["), json);
    }

    @Test
    void planVideoWithOptionsHonorsBudgetCompressionCuesAndReferences() {
        String frame = "https://example.test/frame.png";
        String prompt = "A calm mountain lake at sunrise, with golden light over the water, "
                + "distant snowy peaks, mirror reflections, drifting mist and a slow cinematic camera.";
        String options = """
                {
                  "budget": {"maxCost": 50.00, "currency": "USD"},
                  "compression": {"promptBudgetCharacters": 120},
                  "motionCues": ["slow pan across the lake"],
                  "mustKeepPhrases": ["mountain lake"],
                  "references": [{"uri": "%s", "role": "FIRST_FRAME", "mimeType": "image/png"}],
                  "preferredProvider": "fake",
                  "preferredModel": "video-15",
                  "detail": "detail"
                }
                """.formatted(frame);

        String json = tools.planVideoWithOptions(prompt, 30, "16:9", "720p", options);

        assertFalse(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertTrue(json.contains("\"truncated\":true"), json);
        assertTrue(json.contains("\"injectedCues\":[\"slow pan across the lake\"]"), json);
        assertTrue(json.contains("\"role\":\"FIRST_FRAME\""), json);
        assertTrue(json.contains(frame), json);
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void localReferencesRequireExplicitAccessPolicy() {
        String options = "{\"references\":[{\"uri\":\"file:///tmp/private.png\"}]}";

        String denied = tools.planImageWithOptions("A poster", 1, "1:1", options);

        assertTrue(denied.contains("\"code\":\"INVALID_ARGUMENT\""), denied);
        assertTrue(denied.contains("http or https"), denied);

        CuckooMediaTools trusted = new CuckooMediaTools(
                planner, pipeline, CostApprovalPolicy.allowAll(),
                ReferenceAccessPolicy.allowAll());
        String allowed = trusted.planImageWithOptions("A poster", 1, "1:1", options);
        assertFalse(allowed.contains("\"error\":true"), allowed);
    }

    @Test
    void planVideoWithOptionsEnforcesCompressionPolicy() {
        String json = tools.planVideoWithOptions("A calm mountain lake", 30, "16:9", "720p",
                "{\"compression\":{\"enabled\":false}}");

        assertTrue(json.contains("\"error\":true"), json);
        assertTrue(json.contains("recursive splitting is disabled"), json);
    }

    @Test
    void planVideoWithOptionsEnforcesBudget() {
        String json = tools.planVideoWithOptions("A calm mountain lake", 30, "16:9", "720p",
                "{\"budget\":{\"maxCost\":0.01,\"currency\":\"USD\"}}");

        assertTrue(json.contains("\"error\":true"), json);
        assertTrue(json.contains("exceeds the request budget"), json);
    }

    @Test
    void invalidOptionsReturnInvalidArgumentJson() {
        String json = tools.planVideoWithOptions("A calm mountain lake", 30, "16:9", "720p",
                "{\"references\":[{\"uri\":\"frame.png\"}]}");

        assertTrue(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"code\":\"INVALID_ARGUMENT\""), json);
        assertTrue(json.contains("absolute URI"), json);

        String role = tools.planImageWithOptions("A poster", 1, "1:1",
                "{\"references\":[{\"uri\":\"file:///tmp/a.png\",\"role\":\"hero\"}]}");
        assertTrue(role.contains("\"code\":\"INVALID_ARGUMENT\""), role);
        assertTrue(role.contains("unknown value 'hero'"), role);

        String cost = tools.planImageWithOptions("A poster", 1, "1:1",
                "{\"budget\":{\"maxCost\":-1,\"currency\":\"USD\"}}");
        assertTrue(cost.contains("\"code\":\"INVALID_ARGUMENT\""), cost);
        assertTrue(cost.contains("must not be negative"), cost);

        String unknown = tools.planImageWithOptions("A poster", 1, "1:1", "{\"surprise\":true}");
        assertTrue(unknown.contains("\"code\":\"INVALID_ARGUMENT\""), unknown);
        assertTrue(unknown.contains("Unknown field 'surprise'"), unknown);
    }

    @Test
    void planVectorUsesCsvTextsAndOptions() {
        String json = tools.planVector("one, two, three", 128, "cosine",
                "{\"budget\":{\"maxCost\":5,\"currency\":\"USD\"},"
                        + "\"preferredModel\":\"vector-128\"}");

        assertFalse(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"model\":\"vector-128\""), json);
        assertTrue(json.contains("\"dimensions\":128"), json);
        assertTrue(json.contains("\"metric\":\"COSINE\""), json);
        assertTrue(json.contains("\"textCount\":3"), json);
        assertTrue(json.contains("\"batchSizes\":[2,1]"), json);
    }

    @Test
    void planVectorKeepsStructuredTextsSeparate() {
        String json = tools.planVector(List.of("Hello, world", "second text"), 128, "cosine", "{}");

        assertFalse(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"textCount\":2"), json);
        assertTrue(json.contains("\"batchSizes\":[2]"), json);
    }

    @Test
    void marksOptionalLangChain4jParametersAsOptional() throws NoSuchMethodException {
        Method method = CuckooMediaTools.class.getMethod(
                "planVideo", String.class, int.class, String.class, String.class);

        ToolSpecification specification = ToolSpecifications.toolSpecificationFrom(method);

        assertEquals(List.of("prompt", "targetSeconds"),
                specification.parameters().required());

        Method withOptions = CuckooMediaTools.class.getMethod(
                "planVideoWithOptions", String.class, int.class, String.class, String.class,
                String.class);
        String schema = ToolSpecifications.toolSpecificationFrom(withOptions)
                .parameters().toString();
        assertTrue(schema.contains("maxCost"), schema);
    }

    @Test
    void assessesAudioImageAndVector() {
        String audio = tools.assessAudio("A calm narration about the sea", 30, "voice-1", "{}");
        assertFalse(audio.contains("\"error\":true"), audio);
        assertTrue(audio.contains("\"modality\":\"AUDIO\""), audio);
        assertTrue(audio.contains("\"model\":\"audio-15\""), audio);
        assertTrue(audio.contains("\"feasible\":true"), audio);

        String image = tools.assessImage("A silver city poster", 3, "1:1", "{}");
        assertFalse(image.contains("\"error\":true"), image);
        assertTrue(image.contains("\"modality\":\"IMAGE\""), image);
        assertTrue(image.contains("\"model\":\"image-1024\""), image);
        assertTrue(image.contains("\"feasible\":true"), image);

        String vector = tools.assessVector("one, two", 128, "cosine", "{}");
        assertFalse(vector.contains("\"error\":true"), vector);
        assertTrue(vector.contains("\"modality\":\"VECTOR\""), vector);
        assertTrue(vector.contains("\"model\":\"vector-128\""), vector);
        assertTrue(vector.contains("\"feasible\":true"), vector);
    }

    @Test
    void defaultConstructorDeniesPaidGeneration() {
        CuckooMediaTools safeTools = new CuckooMediaTools(planner, pipeline);

        String json = safeTools.generateVideo("A calm mountain lake", 30, "16:9", "720p");

        assertTrue(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"code\":\"approval-required\""), json);
        assertTrue(json.contains("\"provider\":\"fake\""), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertTrue(json.contains("\"baseline\":"), json);
        assertTrue(json.contains("\"actual\":"), json);
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void deniedAdvancedGenerationDoesNotExecuteAndReportsCost() {
        CuckooMediaTools denied = new CuckooMediaTools(planner, pipeline,
                plan -> CostApprovalPolicy.Decision.deny("Awaiting human approval"));

        String json = denied.generateVideoWithOptions("A calm mountain lake", 30, "16:9", "720p",
                "{\"preferredModel\":\"video-15\"}");

        assertTrue(json.contains("\"code\":\"approval-required\""), json);
        assertTrue(json.contains("\"tool\":\"generateVideoWithOptions\""), json);
        assertTrue(json.contains("\"modality\":\"VIDEO\""), json);
        assertTrue(json.contains("\"provider\":\"fake\""), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertTrue(json.contains("\"currency\":\"USD\""), json);
        assertTrue(json.contains("\"baseline\":"), json);
        assertTrue(json.contains("\"actual\":"), json);
        assertTrue(json.contains("Awaiting human approval"), json);
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void planningAndAssessmentStillWorkUnderDenyAll() {
        CuckooMediaTools denied = new CuckooMediaTools(planner, pipeline,
                plan -> CostApprovalPolicy.Decision.deny());

        String plan = denied.planVideo("A calm mountain lake", 30, "16:9", "720p");
        String assessment = denied.assessAudio("A calm narration", 30, "voice-1", "{}");
        String vector = denied.planVector("one, two", 128, "cosine", "{}");

        assertFalse(plan.contains("\"error\":true"), plan);
        assertTrue(plan.contains("\"model\":\"video-15\""), plan);
        assertFalse(assessment.contains("\"error\":true"), assessment);
        assertTrue(assessment.contains("\"feasible\":true"), assessment);
        assertFalse(vector.contains("\"error\":true"), vector);
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void allowedAdvancedGenerationExecutes() {
        String json = tools.generateVideoWithOptions("A calm mountain lake", 30, "16:9", "720p",
                "{\"budget\":{\"maxCost\":50,\"currency\":\"USD\"}}");

        assertFalse(json.contains("\"error\":true"), json);
        assertEquals(1, pipeline.executions().size());
        assertTrue(json.contains("\"providerTaskIds\":[\"fake-task-1\"]"), json);

        String audio = tools.generateAudioWithOptions("A calm narration", 15, "voice-1", "{}");
        assertFalse(audio.contains("\"error\":true"), audio);
        assertTrue(audio.contains("\"mimeType\":\"audio/wav\""), audio);

        String image = tools.generateImageWithOptions("A silver city poster", 2, "1:1", "{}");
        assertFalse(image.contains("\"error\":true"), image);
        assertTrue(image.contains("\"mimeType\":\"image/png\""), image);
        assertEquals(3, pipeline.executions().size());
    }

    @Test
    void executePlanUsesStoredPlanAndRequestKey() {
        String planJson = tools.planImage("A silver city poster", 1, "1:1");
        String planId = planId(planJson);

        String first = tools.executePlan(planId, "order-77");
        String replay = tools.executePlan(planId, "order-77");

        assertEquals(first, replay);
        assertEquals(1, pipeline.executions().size());
        assertEquals(planId, pipeline.executions().getFirst().planId());

        String missing = tools.executePlan(planId);
        assertTrue(missing.contains("\"code\":\"PLAN_NOT_FOUND\""), missing);
    }

    @Test
    void detailOptionRestoresAbsoluteArtifactPath() {
        String json = tools.generateImageWithOptions(
                "A silver city poster", 1, "1:1", "{\"detail\":\"detail\"}");
        Path artifact = temp.resolve("artifacts").resolve("artifact-1.png");

        assertTrue(json.contains("\"path\":\"" + artifact + "\""), json);
        assertTrue(json.contains(artifact.toUri().toString()), json);
    }

    @Test
    void requestKeyIsOptionalInTheToolSchema() throws NoSuchMethodException {
        Method method = CuckooMediaTools.class.getMethod(
                "generateVideo", String.class, int.class, String.class, String.class,
                String.class);

        ToolSpecification specification = ToolSpecifications.toolSpecificationFrom(method);

        assertEquals(List.of("prompt", "targetSeconds"),
                specification.parameters().required());
        assertTrue(specification.parameters().toString().contains("requestKey"),
                specification.parameters().toString());
    }

    private static String planId(String json) {
        Matcher matcher = Pattern.compile("\"planId\":\"([^\"]+)\"").matcher(json);
        assertTrue(matcher.find(), json);
        return matcher.group(1);
    }
}
