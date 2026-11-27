package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Default process runner using virtual threads to drain stdout and stderr concurrently.
 */
public final class ProcessCommandExecutor implements CommandExecutor {

    @Override
    public ExecutionResult execute(List<String> command, Duration timeout) {
        if (command == null || command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        long started = System.nanoTime();
        Process process;
        try {
            process = new ProcessBuilder(command).start();
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot start command " + command.getFirst(), exception);
        }

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> stdout = executor.submit(
                    () -> new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            Future<String> stderr = executor.submit(
                    () -> new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));

            boolean finished;
            try {
                finished = process.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                throw new MediaProcessingException("Interrupted while running " + command.getFirst(), exception);
            }

            if (!finished) {
                process.destroy();
                try {
                    if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    process.destroyForcibly();
                }
                throw new MediaProcessingException(
                        "Command timed out after " + timeout + ": " + String.join(" ", command));
            }

            String out = get(stdout);
            String err = get(stderr);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
            return new ExecutionResult(process.exitValue(), out, err, elapsed);
        }
    }

    private static String get(Future<String> future) {
        try {
            return future.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new MediaProcessingException("Interrupted while reading process output", exception);
        } catch (ExecutionException exception) {
            throw new MediaProcessingException("Cannot read process output", exception.getCause());
        }
    }
}