package cn.tolim.cuckoo4j.media;

import java.time.Duration;
import java.util.List;

/**
 * Abstraction over external process execution. Tests can substitute a recording implementation
 * instead of running FFmpeg.
 */
@FunctionalInterface
public interface CommandExecutor {

    ExecutionResult execute(List<String> command, Duration timeout);
}