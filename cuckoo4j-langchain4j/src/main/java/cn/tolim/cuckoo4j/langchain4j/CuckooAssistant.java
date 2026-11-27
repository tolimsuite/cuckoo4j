package cn.tolim.cuckoo4j.langchain4j;

import dev.langchain4j.service.UserMessage;

/**
 * LangChain4j AI service that answers media questions through {@link CuckooMediaTools}.
 *
 * <p>Build an implementation with {@link CuckooAssistantFactory}. System prompts are
 * developer-supplied and are intentionally not baked into the interface.</p>
 */
public interface CuckooAssistant {

    /**
     * Answers one user message using the configured chat model and media tools.
     *
     * @param userMessage the user's request
     * @return the assistant's answer
     */
    String answer(@UserMessage String userMessage);
}