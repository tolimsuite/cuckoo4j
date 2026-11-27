package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooAssistantTest {

    @TempDir
    Path temp;

    private CuckooMediaTools tools;

    @BeforeEach
    void setUp() {
        DefaultPlanningEngine planner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider())));
        TestSupport.FakePipeline pipeline =
                new TestSupport.FakePipeline(planner, temp.resolve("artifacts"));
        tools = new CuckooMediaTools(planner, pipeline);
    }

    @Test
    void answersWithAPlainChatModel() {
        EchoChatModel model = new EchoChatModel("Hello from the fake model");
        CuckooAssistant assistant = CuckooAssistantFactory.create(model, tools);

        String answer = assistant.answer("Hello");

        assertEquals("Hello from the fake model", answer);
        assertEquals(1, model.requests.size());
        List<ChatMessage> messages = model.requests.getFirst().messages();
        assertTrue(messages.stream().noneMatch(SystemMessage.class::isInstance));
        UserMessage userMessage = messages.stream()
                .filter(UserMessage.class::isInstance)
                .map(UserMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals("Hello", userMessage.singleText());
    }

    @Test
    void passesDeveloperSuppliedSystemMessage() {
        EchoChatModel model = new EchoChatModel("ok");
        CuckooAssistant assistant = CuckooAssistantFactory.create(model, tools,
                "You are a custom media planner.");

        assertEquals("ok", assistant.answer("Hello"));
        SystemMessage systemMessage = model.requests.getFirst().messages().stream()
                .filter(SystemMessage.class::isInstance)
                .map(SystemMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals("You are a custom media planner.", systemMessage.text());
    }

    @Test
    void executesToolCallRoundTrip() {
        ToolCallingChatModel model = new ToolCallingChatModel();
        CuckooAssistant assistant = CuckooAssistantFactory.create(model, tools);

        String answer = assistant.answer("Plan a 30 second video of a calm lake");

        assertEquals("The plan uses video-15.", answer);
        assertEquals(2, model.requests.size());
        List<String> toolNames = model.requests.getFirst().toolSpecifications().stream()
                .map(ToolSpecification::name)
                .toList();
        assertTrue(toolNames.contains("planVideo"), toolNames.toString());
        assertTrue(toolNames.contains("assessVideo"), toolNames.toString());
        assertTrue(toolNames.contains("capabilities"), toolNames.toString());

        ChatRequest followUp = model.requests.get(1);
        ToolExecutionResultMessage toolResult = followUp.messages().stream()
                .filter(ToolExecutionResultMessage.class::isInstance)
                .map(ToolExecutionResultMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertEquals("planVideo", toolResult.toolName());
        assertTrue(toolResult.text().contains("\"provider\":\"fake\""), toolResult.text());
        assertTrue(toolResult.text().contains("\"model\":\"video-15\""), toolResult.text());
        assertTrue(toolResult.text().contains("\"stretchFactor\":2.0"), toolResult.text());
        assertTrue(toolResult.text().contains("DURATION_STRETCHED"), toolResult.text());
    }

    @Test
    void exposesOnlyDeveloperWhitelistedTools() {
        ToolCallingChatModel model = new ToolCallingChatModel();
        CuckooAssistant assistant = CuckooAssistantFactory.create(
                model, tools, null, null, null, List.of(), List.of(), Set.of("planVideo"));

        assertEquals("The plan uses video-15.", assistant.answer("Plan a video"));

        Set<String> toolNames = model.requests.getFirst().toolSpecifications().stream()
                .map(ToolSpecification::name)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("planVideo"), toolNames);
    }

    @Test
    void rejectsUnknownWhitelistedTool() {
        EchoChatModel model = new EchoChatModel("unused");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> CuckooAssistantFactory.create(
                        model, tools, null, null, null, List.of(), List.of(),
                        Set.of("doesNotExist")));
        assertTrue(exception.getMessage().contains("doesNotExist"));
    }

    @Test
    void rejectsNullCollaborators() {
        EchoChatModel model = new EchoChatModel("unused");

        assertThrows(NullPointerException.class, () -> CuckooAssistantFactory.create(null, tools));
        assertThrows(NullPointerException.class, () -> CuckooAssistantFactory.create(model, null));
        assertThrows(NullPointerException.class, () -> new CuckooMediaTools(null, null));
        assertThrows(NullPointerException.class,
                () -> new CuckooMediaChatModel(null, null, null, false));
    }

    private static final class EchoChatModel implements ChatModel {

        private final String answer;
        private final List<ChatRequest> requests = new ArrayList<>();

        private EchoChatModel(String answer) {
            this.answer = answer;
        }

        @Override
        public ChatResponse doChat(ChatRequest chatRequest) {
            requests.add(chatRequest);
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from(answer))
                    .build();
        }
    }

    private static final class ToolCallingChatModel implements ChatModel {

        private final List<ChatRequest> requests = new ArrayList<>();

        @Override
        public ChatResponse doChat(ChatRequest chatRequest) {
            requests.add(chatRequest);
            if (requests.size() == 1) {
                ToolExecutionRequest request = ToolExecutionRequest.builder()
                        .id("call-1")
                        .name("planVideo")
                        .arguments("{\"prompt\":\"A calm lake\",\"targetSeconds\":30,"
                                + "\"aspectRatio\":\"16:9\",\"resolution\":\"720p\"}")
                        .build();
                return ChatResponse.builder()
                        .aiMessage(AiMessage.from(request))
                        .build();
            }
            assertInstanceOf(ToolExecutionResultMessage.class, chatRequest.messages().getLast());
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from("The plan uses video-15."))
                    .build();
        }
    }
}