package cn.tolim.cuckoo4j.langchain4j;

import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds the {@link CuckooAssistant} AI service.
 */
public final class CuckooAssistantFactory {

    private CuckooAssistantFactory() {
    }

    /**
     * Creates an assistant backed by a chat model and the cuckoo4j media tools.
     *
     * @param chatModel model that drives the conversation
     * @param mediaTools tools exposed to the model
     * @return an AI service proxy
     */
    public static CuckooAssistant create(ChatModel chatModel, CuckooMediaTools mediaTools) {
        return create(chatModel, mediaTools, null);
    }

    /**
     * Creates an assistant with a developer-supplied system prompt.
     *
     * @param chatModel     model that drives the conversation
     * @param mediaTools    tools exposed to the model
     * @param systemMessage system prompt, or {@code null}/blank to send none
     * @return an AI service proxy
     */
    public static CuckooAssistant create(
            ChatModel chatModel, CuckooMediaTools mediaTools, String systemMessage) {
        return create(chatModel, mediaTools, systemMessage, null, null,
                List.of(), List.of(), Set.of());
    }

    /**
     * Creates an assistant with developer-supplied chat memory, guardrails and an optional tool
     * whitelist. The library does not choose memory, guardrails or a whitelist by default.
     *
     * @param chatModel          model that drives the conversation
     * @param mediaTools         tools exposed to the model
     * @param systemMessage      system prompt, or {@code null}/blank to send none
     * @param chatMemory         single chat memory, or {@code null}
     * @param chatMemoryProvider memory provider for multiple memory ids, or {@code null}
     * @param inputGuardrails    input guardrails, may be empty
     * @param outputGuardrails   output guardrails, may be empty
     * @param allowedToolNames   tool names to expose; empty means all
     * @return an AI service proxy
     */
    public static CuckooAssistant create(
            ChatModel chatModel,
            CuckooMediaTools mediaTools,
            String systemMessage,
            ChatMemory chatMemory,
            ChatMemoryProvider chatMemoryProvider,
            List<InputGuardrail> inputGuardrails,
            List<OutputGuardrail> outputGuardrails,
            Set<String> allowedToolNames) {
        Objects.requireNonNull(chatModel, "chatModel");
        Objects.requireNonNull(mediaTools, "mediaTools");
        if (chatMemory != null && chatMemoryProvider != null) {
            throw new IllegalArgumentException(
                    "Configure either chatMemory or chatMemoryProvider, not both");
        }
        AiServices<CuckooAssistant> builder = AiServices.builder(CuckooAssistant.class)
                .chatModel(chatModel);
        if (allowedToolNames == null || allowedToolNames.isEmpty()) {
            builder.tools(mediaTools);
        } else {
            builder.tools(CuckooToolkit.filter(mediaTools, allowedToolNames));
        }
        if (systemMessage != null && !systemMessage.isBlank()) {
            builder.systemMessage(systemMessage);
        }
        if (chatMemoryProvider != null) {
            builder.chatMemoryProvider(chatMemoryProvider);
        } else if (chatMemory != null) {
            builder.chatMemory(chatMemory);
        }
        if (inputGuardrails != null && !inputGuardrails.isEmpty()) {
            builder.inputGuardrails(inputGuardrails);
        }
        if (outputGuardrails != null && !outputGuardrails.isEmpty()) {
            builder.outputGuardrails(outputGuardrails);
        }
        return builder.build();
    }
}