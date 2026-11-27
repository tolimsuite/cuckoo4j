package cn.tolim.cuckoo4j.media;

import java.time.Duration;

/**
 * Captured result of an external command.
 */
public record ExecutionResult(int exitCode, String stdout, String stderr, Duration duration) {

    public ExecutionResult {
        stdout = stdout == null ? "" : stdout;
        stderr = stderr == null ? "" : stderr;
        duration = duration == null ? Duration.ZERO : duration;
    }

    public boolean successful() {
        return exitCode == 0;
    }
}