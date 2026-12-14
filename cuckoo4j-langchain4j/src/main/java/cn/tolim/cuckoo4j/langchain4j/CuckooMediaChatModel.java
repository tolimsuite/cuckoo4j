package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.DefaultChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;

import java.util.Objects;
import java.util.function.Function;

/**
 * A deterministic {@link ChatModel} adapter that turns the last user text into a cuckoo4j intent.
 *
 * <p>This class is not a language model. It implements no reasoning, chooses no model by itself and
 * never calls an external LLM. Its purpose is to expose the cuckoo4j planner and pipeline through the
 * LangChain4j {@code ChatModel} contract, for example as the terminal model of a fixed media workflow
 * or as a test double. {@link #doChat(ChatRequest)} reads the last {@link UserMessage}, passes its
 * single text to the supplied intent factory, plans the intent, optionally executes it, and returns
 * the resulting JSON as a single {@link AiMessage}. Tool specifications and other chat parameters in
 * the request are ignored because this adapter performs no tool-calling loop of its own.</p>
 */
public final class CuckooMediaChatModel implements ChatModel {

    /** Model name reported on chat responses and default request parameters. */
    public static final String MODEL_NAME = "cuckoo4j-media";

    private final Function<String, MediaIntent> intentFactory;
    private final PlanningEngine planner;
    private final GenerationPipeline pipeline;
    private final boolean execute;

    /**
     * Creates the adapter.
     *
     * @param intentFactory maps user text to an intent, must not be null
     * @param planner       planning engine, must not be null
     * @param pipeline      generation pipeline used when {@code execute} is true, must not be null
     * @param execute       when true, execute the plan and return the pipeline result instead of
     *                      the plan
     */
    public CuckooMediaChatModel(
            Function<String, MediaIntent> intentFactory,
            PlanningEngine planner,
            GenerationPipeline pipeline,
            boolean execute) {
        this.intentFactory = Objects.requireNonNull(intentFactory, "intentFactory");
        this.planner = Objects.requireNonNull(planner, "planner");
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.execute = execute;
    }

    @Override
    public ChatResponse doChat(ChatRequest chatRequest) {
        Objects.requireNonNull(chatRequest, "chatRequest");
        UserMessage userMessage = UserMessage.findLast(chatRequest.messages()).orElseThrow(() ->
                new IllegalArgumentException(
                        "CuckooMediaChatModel requires at least one UserMessage in the chat request"));
        if (!userMessage.hasSingleText()) {
            throw new IllegalArgumentException(
                    "CuckooMediaChatModel supports only a UserMessage with a single text content");
        }
        String text = userMessage.singleText().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(
                    "CuckooMediaChatModel cannot plan an empty user message");
        }
        MediaIntent intent = intentFactory.apply(text);
        if (intent == null) {
            throw new IllegalArgumentException(
                    "CuckooMediaChatModel intent factory returned null for message: " + text);
        }
        GenerationPlan plan = planner.plan(intent);
        String payload;
        if (execute) {
            PipelineResult result = pipeline.execute(plan);
            payload = CuckooJson.toJson(
                    result, cn.tolim.cuckoo4j.ai.ToolOutputDetail.DETAIL);
        } else {
            payload = CuckooJson.toJson(
                    plan, cn.tolim.cuckoo4j.ai.ToolOutputDetail.DETAIL);
        }
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(payload))
                .modelName(MODEL_NAME)
                .build();
    }

    @Override
    public ChatRequestParameters defaultRequestParameters() {
        return DefaultChatRequestParameters.builder()
                .modelName(MODEL_NAME)
                .build();
    }

    @Override
    public ModelProvider provider() {
        return ModelProvider.OTHER;
    }
}
