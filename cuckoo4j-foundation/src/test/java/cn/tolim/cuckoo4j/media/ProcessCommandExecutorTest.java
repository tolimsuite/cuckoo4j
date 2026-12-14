package cn.tolim.cuckoo4j.media;

import org.junit.jupiter.api.Test;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessCommandExecutorTest {

    @Test
    void rejectsNonPositiveOutputLimit() {
        assertThrows(IllegalArgumentException.class, () -> new ProcessCommandExecutor(0));
    }

    @Test
    void boundsFloodedOutputAndKeepsTheTail() throws Exception {
        int limit = 64 * 1024;
        String java = Path.of(System.getProperty("java.home"), "bin",
                isWindows() ? "java.exe" : "java").toString();
        String classpath = Path.of(OutputFlood.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toString();

        ExecutionResult result = new ProcessCommandExecutor(limit).execute(
                List.of(java, "-cp", classpath, OutputFlood.class.getName()),
                Duration.ofSeconds(10));

        assertEquals(0, result.exitCode());
        assertTrue(result.stdout().startsWith("[output truncated; showing last " + limit),
                result.stdout().substring(0, Math.min(120, result.stdout().length())));
        assertTrue(result.stdout().endsWith("END\n"), result.stdout());
        assertTrue(result.stderr().isEmpty(), result.stderr());
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().startsWith("windows");
    }

    /**
     * Child process fixture that produces more output than the test limit.
     */
    public static final class OutputFlood {

        private OutputFlood() {
        }

        public static void main(String[] args) throws Exception {
            try (BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(System.out, StandardCharsets.UTF_8))) {
                String line = "x".repeat(1023) + "\n";
                for (int index = 0; index < 256; index++) {
                    writer.write(line);
                }
                writer.write("END\n");
            }
        }
    }
}
