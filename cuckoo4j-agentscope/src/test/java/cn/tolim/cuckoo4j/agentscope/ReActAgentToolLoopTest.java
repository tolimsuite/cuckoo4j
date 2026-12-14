package cn.tolim.cuckoo4j.agentscope;

import cn.tolim.cuckoo4j.ai.CostApprovalPolicy;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.message.ContentBlock;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.message.ToolResultState;
import io.agentscope.core.message.ToolUseBlock;
import io.agentscope.core.model.ChatResponse;
import io.agentscope.core.model.ChatUsage;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.Model;
import io.agentscope.core.model.ToolSchema;
import io.agentscope.core.tool.Toolkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReActAgentToolLoopTest {

    private static final Map<String, Object> VIDEO_ARGUMENTS = Map.of(
            "prompt", "A calm mountain lake at sunrise",
            "target_seconds", 30,
            "aspect_ratio", "16:9",
            "resolution", "720p");

    @TempDir
    Path temp;

    @Test
    void reactLoopFeedsSuccessfulPlanAndDeniedGenerationBackToTheModel() {
        DefaultPlanningEngine planner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider())));
        TestSupport.FakePipeline pipeline =
                new TestSupport.FakePipeline(planner, temp.resolve("artifacts"));
        Toolkit toolkit = CuckooAgentScopeToolkit.create(
                new CuckooAgentScopeTools(planner, pipeline, CostApprovalPolicy.freeOnly()));
        ScriptedModel model = new ScriptedModel();

        ReActAgent agent = ReActAgent.builder()
                .name("cuckoo4j-test-agent")
                .sysPrompt("Use the provided tools and report the result.")
                .model(model)
                .toolkit(toolkit)
                .maxIters(6)
                .build();

        Msg response = agent.call(Msg.builder()
                        .role(MsgRole.USER)
                        .textContent("Plan and then generate a thirty second mountain video.")
                        .build())
                .block(Duration.ofSeconds(20));

        assertNotNull(response);
        assertEquals("final: plan succeeded and generation was denied", response.getTextContent());
        assertEquals(3, model.calls().size(), "expected plan, generate, and final model turns");
        assertTrue(model.toolSchemaNames().contains("cuckoo4j_plan_video"),
                model.toolSchemaNames().toString());
        assertTrue(model.toolSchemaNames().contains("cuckoo4j_generate_video"),
                model.toolSchemaNames().toString());

        List<ToolResultBlock> results = model.toolResults();
        ToolResultBlock planResult = find(results, "cuckoo4j_plan_video");
        assertEquals(ToolResultState.SUCCESS, planResult.getState());
        assertTrue(text(planResult).contains("\"planId\":\""), text(planResult));
        assertTrue(text(planResult).contains("\"provider\":\"fake\""), text(planResult));

        ToolResultBlock generateResult = find(results, "cuckoo4j_generate_video");
        assertEquals(ToolResultState.DENIED, generateResult.getState());
        assertTrue(text(generateResult).contains("\"code\":\"approval-required\""),
                text(generateResult));
        assertTrue(pipeline.executions().isEmpty(),
                "a denied generation must not reach the provider pipeline");

        ToolUseBlock generateCall = model.toolCalls().stream()
                .filter(call -> call.getName().equals("cuckoo4j_generate_video"))
                .findFirst()
                .orElseThrow();
        assertEquals(VIDEO_ARGUMENTS, generateCall.getInput());
        assertFalse(model.toolCalls().stream()
                        .anyMatch(call -> call.getName().equals("cuckoo4j_cost_report")),
                "the scripted loop should not call unrelated tools");
    }

    private static ToolResultBlock find(List<ToolResultBlock> results, String toolName) {
        return results.stream()
                .filter(result -> toolName.equals(result.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "No tool result for " + toolName + " in " + results));
    }

    private static String text(ToolResultBlock result) {
        return result.getOutput().stream()
                .filter(TextBlock.class::isInstance)
                .map(TextBlock.class::cast)
                .map(TextBlock::getText)
                .findFirst()
                .orElse("");
    }

    /**
     * Deterministic model that scripts one plan call, one denied generation call, then a final
     * answer once both tool results have been fed back by ReActAgent.
     */
    private static final class ScriptedModel implements Model {

        private final List<List<Msg>> calls = new ArrayList<>();
        private final List<ToolUseBlock> toolCalls = new ArrayList<>();
        private final List<ToolResultBlock> toolResults = new ArrayList<>();
        private final List<String> toolSchemaNames = new ArrayList<>();

        @Override
        public Flux<ChatResponse> stream(
                List<Msg> messages, List<ToolSchema> tools, GenerateOptions options) {
            calls.add(List.copyOf(messages));
            if (tools != null) {
                tools.stream().map(ToolSchema::getName).forEach(toolSchemaNames::add);
            }
            for (Msg message : messages) {
                toolResults.addAll(message.getContentBlocks(ToolResultBlock.class));
            }

            boolean planSucceeded = toolResults.stream().anyMatch(result ->
                    "cuckoo4j_plan_video".equals(result.getName())
                            && result.getState() == ToolResultState.SUCCESS);
            boolean generationDenied = toolResults.stream().anyMatch(result ->
                    "cuckoo4j_generate_video".equals(result.getName())
                            && result.getState() == ToolResultState.DENIED);
            boolean generationAttempted = toolCalls.stream()
                    .anyMatch(call -> "cuckoo4j_generate_video".equals(call.getName()));

            if (generationDenied) {
                return Flux.just(response(TextBlock.builder()
                        .text("final: plan succeeded and generation was denied")
                        .build()));
            }
            if (planSucceeded && !generationAttempted) {
                return Flux.just(response(toolCall(
                        "generate-call", "cuckoo4j_generate_video", VIDEO_ARGUMENTS)));
            }
            if (!planSucceeded) {
                return Flux.just(response(toolCall(
                        "plan-call", "cuckoo4j_plan_video", VIDEO_ARGUMENTS)));
            }
            return Flux.just(response(TextBlock.builder().text("final: no generation").build()));
        }

        @Override
        public String getModelName() {
            return "scripted-react-model";
        }

        private ChatResponse response(ContentBlock block) {
            return ChatResponse.builder()
                    .content(List.of(block))
                    .usage(new ChatUsage(1, 1, 0.0))
                    .finishReason("stop")
                    .build();
        }

        private ToolUseBlock toolCall(
                String id, String name, Map<String, Object> arguments) {
            ToolUseBlock call = new ToolUseBlock(id, name, arguments);
            toolCalls.add(call);
            return call;
        }

        List<List<Msg>> calls() {
            return List.copyOf(calls);
        }

        List<ToolUseBlock> toolCalls() {
            return List.copyOf(toolCalls);
        }

        List<ToolResultBlock> toolResults() {
            return List.copyOf(toolResults);
        }

        List<String> toolSchemaNames() {
            return List.copyOf(toolSchemaNames);
        }
    }
}
