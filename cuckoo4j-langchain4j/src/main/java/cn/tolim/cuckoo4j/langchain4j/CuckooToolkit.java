package cn.tolim.cuckoo4j.langchain4j;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.service.tool.DefaultToolExecutor;
import dev.langchain4j.service.tool.ToolExecutor;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Developer-facing tool filtering helpers.
 *
 * <p>Applications can expose only a subset of an object's {@link Tool} methods to an AI service.
 * The library does not choose a default whitelist.</p>
 */
public final class CuckooToolkit {

    private CuckooToolkit() {
    }

    /**
     * @param tools object containing {@link Tool} annotated methods
     * @return every discoverable tool name
     */
    public static Set<String> toolNames(Object tools) {
        Set<String> names = new LinkedHashSet<>();
        specifications(tools).keySet().forEach(specification -> names.add(specification.name()));
        return Set.copyOf(names);
    }

    /**
     * Builds the LangChain4j tool map used by {@code AiServices.tools(Map)}.
     *
     * @param tools       object containing {@link Tool} annotated methods
     * @param allowed     allowed tool names; {@code null} or empty means all
     * @return specification-to-executor map
     * @throws IllegalArgumentException when a requested tool name does not exist
     */
    public static Map<ToolSpecification, ToolExecutor> filter(Object tools, Set<String> allowed) {
        Objects.requireNonNull(tools, "tools");
        Map<ToolSpecification, ToolExecutor> available = specifications(tools);
        if (allowed == null || allowed.isEmpty()) {
            return Map.copyOf(available);
        }
        Set<String> availableNames = new LinkedHashSet<>();
        available.keySet().forEach(specification -> availableNames.add(specification.name()));
        Set<String> requested = new LinkedHashSet<>();
        for (String name : allowed) {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException(
                        "Allowed tool names must not contain null or blank entries");
            }
            requested.add(name.trim());
        }
        Set<String> unknown = new LinkedHashSet<>(requested);
        unknown.removeAll(availableNames);
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Unknown tool name(s): " + unknown
                    + "; available: " + availableNames);
        }
        Map<ToolSpecification, ToolExecutor> filtered = new LinkedHashMap<>();
        available.forEach((specification, executor) -> {
            if (requested.contains(specification.name())) {
                filtered.put(specification, executor);
            }
        });
        return Map.copyOf(filtered);
    }

    private static Map<ToolSpecification, ToolExecutor> specifications(Object tools) {
        Map<ToolSpecification, ToolExecutor> specifications = new LinkedHashMap<>();
        for (Method method : tools.getClass().getMethods()) {
            if (method.getAnnotation(Tool.class) == null) {
                continue;
            }
            ToolSpecification specification = ToolSpecifications.toolSpecificationFrom(method);
            specifications.put(specification, new DefaultToolExecutor(tools, method));
        }
        if (specifications.isEmpty()) {
            throw new IllegalArgumentException("No @Tool methods found on " + tools.getClass().getName());
        }
        return specifications;
    }
}
