package cn.tolim.cuckoo4j.langchain4j;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.service.tool.ToolExecutor;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooToolkitTest {

    @Test
    void discoversAndFiltersDeveloperTools() {
        SampleTools tools = new SampleTools();

        assertEquals(Set.of("planSomething", "generateSomething"), CuckooToolkit.toolNames(tools));

        Map<ToolSpecification, ToolExecutor> filtered =
                CuckooToolkit.filter(tools, Set.of("planSomething"));
        assertEquals(1, filtered.size());
        assertEquals("planSomething", filtered.keySet().iterator().next().name());
    }

    @Test
    void emptyWhitelistExposesEveryTool() {
        SampleTools tools = new SampleTools();

        assertEquals(2, CuckooToolkit.filter(tools, Set.of()).size());
        assertEquals(2, CuckooToolkit.filter(tools, null).size());
    }

    @Test
    void unknownToolNameIsRejected() {
        SampleTools tools = new SampleTools();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolkit.filter(tools, Set.of("doesNotExist")));
        assertTrue(exception.getMessage().contains("doesNotExist"));
    }

    @Test
    void blankToolNameIsRejected() {
        SampleTools tools = new SampleTools();

        assertThrows(IllegalArgumentException.class,
                () -> CuckooToolkit.filter(tools, Set.of(" ")));
    }

    static class SampleTools {

        @Tool("Plan a generic operation")
        public String planSomething() {
            return "planned";
        }

        @Tool("Generate a generic operation")
        public String generateSomething() {
            return "generated";
        }
    }
}
