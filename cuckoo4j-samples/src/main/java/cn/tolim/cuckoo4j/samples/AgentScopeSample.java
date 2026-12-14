package cn.tolim.cuckoo4j.samples;

import cn.tolim.cuckoo4j.agentscope.CuckooAgentScopeToolkit;
import cn.tolim.cuckoo4j.agentscope.CuckooAgentScopeTools;
import cn.tolim.cuckoo4j.core.Cuckoo4j;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;

/**
 * Compile-only AgentScope wiring example.
 *
 * <p>The application supplies the AgentScope model and system prompt. This class never calls a
 * model or provider; invoking the placeholder methods raises an exception by design.</p>
 */
public final class AgentScopeSample {

    private AgentScopeSample() {
    }

    /**
     * Builds a ReActAgent with cuckoo4j media tools.
     *
     * @param cuckoo application-assembled cuckoo4j facade
     * @return configured AgentScope agent
     */
    public static ReActAgent agent(Cuckoo4j cuckoo) {
        CuckooAgentScopeTools tools =
                new CuckooAgentScopeTools(cuckoo.planner(), cuckoo);
        Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);
        return ReActAgent.builder()
                .name("media-assistant")
                .sysPrompt(applicationSystemPrompt())
                .model(applicationModel())
                .toolkit(toolkit)
                .build();
    }

    /**
     * Placeholder for an application-owned AgentScope model.
     *
     * @return never returns in this compile-only sample
     */
    public static Model applicationModel() {
        throw new UnsupportedOperationException(
                "The application must construct its own AgentScope Model");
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
