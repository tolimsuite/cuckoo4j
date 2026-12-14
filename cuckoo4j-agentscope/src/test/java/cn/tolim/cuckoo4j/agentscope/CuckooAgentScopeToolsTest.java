package cn.tolim.cuckoo4j.agentscope;

import cn.tolim.cuckoo4j.ai.CostApprovalPolicy;
import cn.tolim.cuckoo4j.ai.ReferenceAccessPolicy;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolCallParam;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.core.tool.ToolkitConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooAgentScopeToolsTest {

    private static final Set<String> EXPECTED_TOOLS = Set.of(
            "cuckoo4j_plan_video",
            "cuckoo4j_plan_video_with_options",
            "cuckoo4j_plan_audio",
            "cuckoo4j_plan_audio_with_options",
            "cuckoo4j_plan_image",
            "cuckoo4j_plan_image_with_options",
            "cuckoo4j_plan_vector",
            "cuckoo4j_assess_video",
            "cuckoo4j_assess_audio",
            "cuckoo4j_assess_image",
            "cuckoo4j_assess_vector",
            "cuckoo4j_generate_video",
            "cuckoo4j_generate_video_with_options",
            "cuckoo4j_generate_audio",
            "cuckoo4j_generate_audio_with_options",
            "cuckoo4j_generate_image",
            "cuckoo4j_generate_image_with_options",
            "cuckoo4j_execute_plan",
            "cuckoo4j_capabilities",
            "cuckoo4j_cost_report");

    @TempDir
    Path temp;

    private DefaultPlanningEngine planner;
    private TestSupport.FakePipeline pipeline;
    private CuckooAgentScopeTools tools;

    @BeforeEach
    void setUp() {
        planner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider())));
        pipeline = new TestSupport.FakePipeline(planner, temp.resolve("artifacts"));
        tools = new CuckooAgentScopeTools(planner, pipeline, CostApprovalPolicy.allowAll());
    }

    @Test
    void registersEveryToolAsAgentScopeNativeTool() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

        assertEquals(EXPECTED_TOOLS, CuckooAgentScopeTools.toolNames());
        assertTrue(toolkit.getToolNames().containsAll(EXPECTED_TOOLS),
                toolkit.getToolNames().toString());
    }

    @Test
    void exposesParameterSchemasAndReadOnlyMetadata() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);
        ToolSchema planSchema = toolkit.getToolSchemas().stream()
                .filter(schema -> schema.getName().equals("cuckoo4j_plan_video"))
                .findFirst()
                .orElseThrow();

        String schema = planSchema.getParameters().toString();
        assertTrue(schema.contains("prompt"), schema);
        assertTrue(schema.contains("target_seconds"), schema);
        assertTrue(schema.contains("aspect_ratio"), schema);
        assertTrue(schema.contains("resolution"), schema);
        assertTrue(toolkit.getTool("cuckoo4j_plan_video").isReadOnly());
        assertTrue(toolkit.getTool("cuckoo4j_capabilities").isReadOnly());
        assertFalse(toolkit.getTool("cuckoo4j_generate_video").isReadOnly());

        ToolSchema optionsSchema = toolkit.getToolSchemas().stream()
                .filter(candidate -> candidate.getName()
                        .equals("cuckoo4j_generate_video_with_options"))
                .findFirst()
                .orElseThrow();
        String optionsParameters = optionsSchema.getParameters().toString();
        assertTrue(optionsParameters.contains("maxCost"), optionsParameters);
    }

    @Test
    void marksOptionalParametersAndGenerationExecutionMetadata()
            throws ReflectiveOperationException {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);
        ToolSchema planSchema = toolkit.getToolSchemas().stream()
                .filter(schema -> schema.getName().equals("cuckoo4j_plan_video"))
                .findFirst()
                .orElseThrow();

        assertEquals(java.util.List.of("prompt", "target_seconds"),
                planSchema.getParameters().get("required"));

        assertGenerationMetadata("generateVideo",
                String.class, int.class, String.class, String.class, String.class);
        assertGenerationMetadata("generateVideoWithOptions",
                String.class, int.class, String.class, String.class, String.class, String.class);
        assertGenerationMetadata("generateAudio",
                String.class, int.class, String.class, String.class);
        assertGenerationMetadata("generateAudioWithOptions",
                String.class, int.class, String.class, String.class, String.class);
        assertGenerationMetadata("generateImage",
                String.class, int.class, String.class, String.class);
        assertGenerationMetadata("generateImageWithOptions",
                String.class, int.class, String.class, String.class, String.class);
        assertGenerationMetadata("executePlan", String.class, String.class);
    }

    @Test
    void invokesPlanToolThroughAgentScope() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

        String json = callTool(toolkit, "cuckoo4j_plan_video", Map.of(
                "prompt", "A calm mountain lake at sunrise",
                "target_seconds", 30,
                "aspect_ratio", "16:9",
                "resolution", "720p"));

        assertTrue(json.contains("\"provider\":\"fake\""), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertTrue(json.contains("\"planId\":\""), json);
        assertTrue(json.contains("\"generatedDurationSeconds\":15.0"), json);
        assertTrue(json.contains("\"stretchFactor\":2.0"), json);
        assertTrue(json.contains("\"cost\":{"), json);
        assertTrue(json.contains("DURATION_STRETCHED"), json);
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void filtersToolsAndRejectsUnknownNames() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools,
                Set.of("cuckoo4j_plan_video", "cuckoo4j_capabilities"));

        assertEquals(Set.of("cuckoo4j_plan_video", "cuckoo4j_capabilities"),
                toolkit.getToolNames());
        assertThrows(IllegalArgumentException.class,
                () -> CuckooAgentScopeToolkit.create(tools, Set.of("does_not_exist")));
        assertThrows(IllegalArgumentException.class,
                () -> CuckooAgentScopeToolkit.create(tools, Set.of(" ")));
    }

    @Test
    void allowlistDoesNotDependOnToolDeletion() {
        Toolkit toolkit = new Toolkit(ToolkitConfig.builder()
                .allowToolDeletion(false)
                .build());

        CuckooAgentScopeToolkit.register(toolkit, tools,
                Set.of("cuckoo4j_plan_video", "cuckoo4j_capabilities"));

        assertEquals(Set.of("cuckoo4j_plan_video", "cuckoo4j_capabilities"),
                toolkit.getToolNames());
    }

    @Test
    void defaultPolicyDeniesBillableGeneration() {
        CuckooAgentScopeTools safeTools = new CuckooAgentScopeTools(planner, pipeline);
        Toolkit toolkit = CuckooAgentScopeToolkit.create(safeTools);

        ToolResultBlock result = callToolResult(toolkit, "cuckoo4j_generate_video", Map.of(
                "prompt", "A calm mountain lake at sunrise",
                "target_seconds", 30,
                "aspect_ratio", "16:9",
                "resolution", "720p"));
        String json = text(result);

        assertTrue(json.contains("\"code\":\"approval-required\""), json);
        assertTrue(json.contains("\"provider\":\"fake\""), json);
        assertTrue(json.contains("\"model\":\"video-15\""), json);
        assertEquals(ToolResultState.DENIED, result.getState());
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void approvedGenerationExecutesAndReturnsArtifact() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

        String json = callTool(toolkit, "cuckoo4j_generate_video", Map.of(
                "prompt", "A calm mountain lake at sunrise",
                "target_seconds", 30,
                "aspect_ratio", "16:9",
                "resolution", "720p"));

        assertEquals(1, pipeline.executions().size());
        assertTrue(json.contains("\"providerTaskIds\":[\"fake-task-1\"]"), json);
        assertTrue(json.contains("\"mimeType\":\"video/mp4\""), json);
        assertTrue(json.contains("\"fileName\":\"artifact-1.mp4\""), json);
        assertFalse(json.contains("\"path\":"), json);
    }

    @Test
    void executePlanUsesTheExactStoredPlanAndPreventsReplay() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);
        String planJson = callTool(toolkit, "cuckoo4j_plan_image", Map.of(
                "prompt", "A silver city poster",
                "count", 1,
                "aspect_ratio", "1:1"));
        String planId = planId(planJson);

        String first = callTool(toolkit, "cuckoo4j_execute_plan", Map.of(
                "plan_id", planId,
                "request_key", "agent-order-1"));
        String replay = callTool(toolkit, "cuckoo4j_execute_plan", Map.of(
                "plan_id", planId,
                "request_key", "agent-order-1"));

        assertEquals(first, replay);
        assertEquals(1, pipeline.executions().size());
        assertEquals(planId, pipeline.executions().getFirst().planId());
        assertFalse(first.contains("\"error\":true"), first);

        ToolResultBlock missing = callToolResult(toolkit, "cuckoo4j_execute_plan", Map.of(
                "plan_id", planId));
        assertTrue(text(missing).contains("\"code\":\"PLAN_NOT_FOUND\""), text(missing));
        assertEquals(ToolResultState.ERROR, missing.getState());
    }

    @Test
    void invalidArgumentsBecomeJsonErrors() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

        ToolResultBlock result = callToolResult(toolkit, "cuckoo4j_plan_video", Map.of(
                "prompt", "   ",
                "target_seconds", 30,
                "aspect_ratio", "16:9",
                "resolution", "720p"));
        String json = text(result);

        assertTrue(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"code\":\"INVALID_ARGUMENT\""), json);
        assertTrue(json.contains("prompt must not be blank"), json);
        assertEquals(ToolResultState.ERROR, result.getState());
    }

    @Test
    void localReferencesRequireExplicitAccessPolicy() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);
        String options = """
                {"references":[{"uri":"file:///tmp/private.png"}]}
                """;

        String denied = callTool(toolkit, "cuckoo4j_plan_image_with_options", Map.of(
                "prompt", "A silver city poster",
                "count", 1,
                "aspect_ratio", "1:1",
                "options_json", options));
        assertTrue(denied.contains("\"code\":\"INVALID_ARGUMENT\""), denied);
        assertTrue(denied.contains("http or https"), denied);

        CuckooAgentScopeTools trusted = new CuckooAgentScopeTools(
                planner, pipeline, CostApprovalPolicy.allowAll(),
                ReferenceAccessPolicy.allowAll());
        String allowed = callTool(CuckooAgentScopeToolkit.create(trusted),
                "cuckoo4j_plan_image_with_options", Map.of(
                        "prompt", "A silver city poster",
                        "count", 1,
                        "aspect_ratio", "1:1",
                        "options_json", options));
        assertFalse(allowed.contains("\"error\":true"), allowed);
    }

    @Test
    void vectorTextsStayIndividuallyAddressable() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

        String json = callTool(toolkit, "cuckoo4j_plan_vector", Map.of(
                "texts", List.of("Hello, world", "second text"),
                "dimensions", 128,
                "metric", "cosine"));

        assertFalse(json.contains("\"error\":true"), json);
        assertTrue(json.contains("\"textCount\":2"), json);
        assertTrue(json.contains("\"batchSizes\":[2]"), json);
    }

    @Test
    void capabilitiesAndCostReportAreAvailableWithoutProviderCalls() {
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

        String capabilities = callTool(toolkit, "cuckoo4j_capabilities", Map.of());
        String report = callTool(toolkit, "cuckoo4j_cost_report", Map.of());

        assertTrue(capabilities.contains("\"models\":["), capabilities);
        assertTrue(capabilities.contains("\"provider\":\"fake\""), capabilities);
        assertTrue(report.contains("\"entries\":0"), report);
        assertTrue(report.contains("\"totals\":[]"), report);
    }

    private static String callTool(Toolkit toolkit, String name, Map<String, Object> input) {
        return text(callToolResult(toolkit, name, input));
    }

    private static String text(ToolResultBlock result) {
        assertNotNull(result.getOutput(), "tool output");
        assertFalse(result.getOutput().isEmpty(), "tool output");
        return ((TextBlock) result.getOutput().getFirst()).getText();
    }

    private static ToolResultBlock callToolResult(
            Toolkit toolkit, String name, Map<String, Object> input) {
        ToolUseBlock call = ToolUseBlock.builder()
                .id("call-" + name)
                .name(name)
                .input(input)
                .build();
        ToolResultBlock result = toolkit.getTool(name)
                .callAsync(ToolCallParam.builder().toolUseBlock(call).input(input).build())
                .block(Duration.ofSeconds(10));
        assertNotNull(result, "tool result");
        return result;
    }

    private static String planId(String json) {
        Matcher matcher = Pattern.compile("\"planId\":\"([^\"]+)\"").matcher(json);
        assertTrue(matcher.find(), json);
        return matcher.group(1);
    }

    private static void assertGenerationMetadata(String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Tool annotation = CuckooAgentScopeTools.class
                .getMethod(name, parameters)
                .getAnnotation(Tool.class);
        assertNotNull(annotation);
        assertFalse(annotation.concurrencySafe(), name);
        assertTrue(annotation.timeoutManaged(), name);
    }
}
