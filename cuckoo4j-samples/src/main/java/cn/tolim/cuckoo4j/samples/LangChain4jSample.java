package cn.tolim.cuckoo4j.samples;

import cn.tolim.cuckoo4j.core.Cuckoo4j;
import cn.tolim.cuckoo4j.langchain4j.CuckooAssistant;
import cn.tolim.cuckoo4j.langchain4j.CuckooAssistantFactory;
import cn.tolim.cuckoo4j.langchain4j.CuckooMediaTools;
import dev.langchain4j.model.chat.ChatModel;

/**
 * Compile-only LangChain4j wiring example.
 *
 * <p>The application supplies the chat model and system prompt. This class never calls a model or
 * provider; invoking the placeholder methods raises an exception by design.</p>
 */
public final class LangChain4jSample {

    private LangChain4jSample() {
    }

    /**
     * Builds a LangChain4j assistant with cuckoo4j media tools.
     *
     * @param cuckoo application-assembled cuckoo4j facade
     * @return assistant proxy for the application-supplied chat model
     */
    public static CuckooAssistant assistant(Cuckoo4j cuckoo) {
        CuckooMediaTools tools = new CuckooMediaTools(cuckoo.planner(), cuckoo);
        return CuckooAssistantFactory.create(
                applicationChatModel(), tools, applicationSystemPrompt());
    }

    /**
     * Placeholder for an application-owned LangChain4j chat model.
     *
     * @return never returns in this compile-only sample
     */
    public static ChatModel applicationChatModel() {
        throw new UnsupportedOperationException(
                "The application must construct its own LangChain4j ChatModel");
    }

    /**
     * Placeholder for an application-owned system prompt.
     *
     * @return never returns in this compile-only sample
     */
    public static String applicationSystemPrompt() {
        throw new UnsupportedOperationException(
                "The application must supply its own system prompt");
    }
}
