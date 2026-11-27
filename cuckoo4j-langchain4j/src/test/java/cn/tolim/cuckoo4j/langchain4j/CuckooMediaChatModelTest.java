package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooMediaChatModelTest {

    @TempDir
    Path temp;

    private DefaultPlanningEngine planner;
    private TestSupport.FakePipeline pipeline;
    private Function<String, MediaIntent> intentFactory;

    @BeforeEach
    void setUp() {
        planner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider())));
        pipeline = new TestSupport.FakePipeline(planner, temp.resolve("artifacts"));
        intentFactory = text -> new VideoIntent(
                RequestContext.of(text),
                Duration.ofSeconds(30),
                VideoFormat.widescreen720p(false));
    }

    @Test
    void plansThroughSuppliedIntentFactoryAndReportsStretch() {
        CuckooMediaChatModel model = new CuckooMediaChatModel(
                intentFactory, planner, pipeline, false);

        ChatResponse response = model.chat(ChatRequest.builder()
                .messages(UserMessage.from("A calm mountain lake at sunrise"))
                .build());

        assertEquals(CuckooMediaChatModel.MODEL_NAME, response.modelName());
        assertEquals(ModelProvider.OTHER, model.provider());
        assertTrue(response.aiMessage().text().contains("\"model\":\"video-15\""));
        assertTrue(response.aiMessage().text().contains("\"generatedDurationSeconds\":15.0"));
        assertTrue(response.aiMessage().text().contains("\"stretchFactor\":2.0"));
        assertTrue(response.aiMessage().text().contains("\"targetDurationSeconds\":30.0"));
        assertTrue(pipeline.executions().isEmpty());
    }

    @Test
    void executesPlanWhenExecuteIsTrue() {
        CuckooMediaChatModel model = new CuckooMediaChatModel(
                intentFactory, planner, pipeline, true);

        ChatResponse response = model.chat(ChatRequest.builder()
                .messages(UserMessage.from("A calm mountain lake at sunrise"))
                .build());

        assertEquals(1, pipeline.executions().size());
        Path artifact = temp.resolve("artifacts").resolve("artifact-1.mp4");
        assertTrue(response.aiMessage().text().contains(artifact.toUri().toString()));
        assertTrue(response.aiMessage().text().contains("\"providerTaskIds\":[\"fake-task-1\"]"));
        assertEquals(CuckooMediaChatModel.MODEL_NAME, response.modelName());
    }

    @Test
    void rejectsChatRequestWithoutUserMessage() {
        CuckooMediaChatModel model = new CuckooMediaChatModel(
                intentFactory, planner, pipeline, false);
        ChatRequest request = ChatRequest.builder()
                .messages(AiMessage.from("no user message"))
                .build();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> model.doChat(request));

        assertTrue(exception.getMessage().contains("UserMessage"));
    }

    @Test
    void rejectsMultimodalUserMessage() {
        CuckooMediaChatModel model = new CuckooMediaChatModel(
                intentFactory, planner, pipeline, false);
        UserMessage message = UserMessage.from(
                TextContent.from("describe"),
                ImageContent.from(temp.resolve("frame.png").toUri()));
        ChatRequest request = ChatRequest.builder().messages(message).build();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> model.doChat(request));

        assertTrue(exception.getMessage().contains("single text"));
    }

    @Test
    void rejectsBlankUserText() {
        CuckooMediaChatModel model = new CuckooMediaChatModel(
                intentFactory, planner, pipeline, false);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> model.chat("   "));

        assertTrue(exception.getMessage().contains("empty"));
    }

    @Test
    void rejectsNullIntentFromFactory() {
        CuckooMediaChatModel model = new CuckooMediaChatModel(
                text -> null, planner, pipeline, false);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> model.chat("A city"));

        assertTrue(exception.getMessage().contains("intent factory"));
    }
}