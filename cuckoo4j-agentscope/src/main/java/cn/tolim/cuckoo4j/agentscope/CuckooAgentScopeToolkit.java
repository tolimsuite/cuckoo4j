package cn.tolim.cuckoo4j.agentscope;

import io.agentscope.core.tool.Toolkit;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Creates or extends an AgentScope {@link Toolkit} with cuckoo4j media tools.
 */
public final class CuckooAgentScopeToolkit {

    private CuckooAgentScopeToolkit() {
    }

    /**
     * Creates a toolkit containing every cuckoo4j tool.
     *
     * @param tools tool instance
     * @return a new toolkit
     */
    public static Toolkit create(CuckooAgentScopeTools tools) {
        return create(tools, Set.of());
    }

    /**
     * Creates a toolkit containing only the allowed cuckoo4j tools.
     *
     * <p>A {@code null} or empty allowlist exposes every tool. Unknown names fail fast so a typo
     * cannot silently broaden or narrow the agent's capabilities.</p>
     *
     * @param tools             tool instance
     * @param allowedToolNames  tool names to expose; empty means all
     * @return a new toolkit
     */
    public static Toolkit create(CuckooAgentScopeTools tools, Set<String> allowedToolNames) {
        return register(new Toolkit(), tools, allowedToolNames);
    }

    /**
     * Registers cuckoo4j tools in an existing toolkit.
     *
     * @param toolkit           destination toolkit
     * @param tools             tool instance
     * @return the same toolkit
     */
    public static Toolkit register(Toolkit toolkit, CuckooAgentScopeTools tools) {
        return register(toolkit, tools, Set.of());
    }

    /**
     * Registers only the allowed cuckoo4j tools in an existing toolkit.
     *
     * @param toolkit          destination toolkit
     * @param tools            tool instance
     * @param allowedToolNames tool names to expose; empty means all
     * @return the same toolkit
     */
    public static Toolkit register(
            Toolkit toolkit, CuckooAgentScopeTools tools, Set<String> allowedToolNames) {
        Objects.requireNonNull(toolkit, "toolkit");
        Objects.requireNonNull(tools, "tools");
        Set<String> requested = normalized(allowedToolNames);
        if (requested.isEmpty()) {
            toolkit.registerTool(tools);
            return toolkit;
        }

        Set<String> unknown = new LinkedHashSet<>(requested);
        unknown.removeAll(CuckooAgentScopeTools.toolNames());
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Unknown cuckoo4j tool name(s): " + unknown
                    + "; available: " + CuckooAgentScopeTools.toolNames());
        }

        Toolkit staging = new Toolkit();
        staging.registerTool(tools);
        for (String name : CuckooAgentScopeTools.toolNames()) {
            if (requested.contains(name)) {
                toolkit.registerAgentTool(staging.getTool(name));
            }
        }
        return toolkit;
    }

    private static Set<String> normalized(Set<String> names) {
        if (names == null || names.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException(
                        "Allowed tool names must not contain null or blank entries");
            }
            normalized.add(name.trim());
        }
        return Set.copyOf(normalized);
    }
}
