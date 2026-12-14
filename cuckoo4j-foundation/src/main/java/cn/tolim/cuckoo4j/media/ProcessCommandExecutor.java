package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;

import java.io.IOException;
import java.io.InputStream;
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

    /** Default maximum number of bytes retained from each output stream, 8 MiB. */
    public static final int DEFAULT_MAX_OUTPUT_BYTES = 8 * 1024 * 1024;

    private final int maxOutputBytes;

    /**
     * Creates an executor retaining up to {@value #DEFAULT_MAX_OUTPUT_BYTES} bytes from each stream.
     */
    public ProcessCommandExecutor() {
        this(DEFAULT_MAX_OUTPUT_BYTES);
    }

    /**
     * Creates an executor with a bounded in-memory capture for stdout and stderr.
     *
     * <p>When a stream exceeds the limit, its excess is drained and discarded so the child process
     * cannot block. The returned text contains a truncation marker followed by the tail of the
     * stream, which is normally where FFmpeg places the actionable error.</p>
     *
     * @param maxOutputBytes positive maximum retained bytes per stream
     */
    public ProcessCommandExecutor(int maxOutputBytes) {
        if (maxOutputBytes <= 0) {
            throw new IllegalArgumentException("maxOutputBytes must be positive");
        }
        this.maxOutputBytes = maxOutputBytes;
    }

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
                    () -> readBounded(process.getInputStream(), maxOutputBytes));
            Future<String> stderr = executor.submit(
                    () -> readBounded(process.getErrorStream(), maxOutputBytes));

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

    private static String readBounded(InputStream input, int limit) {
        byte[] ring = new byte[limit];
        byte[] buffer = new byte[8192];
        int retained = 0;
        int writeAt = 0;
        long total = 0;
        try (input) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                int offset = 0;
                while (offset < read) {
                    int length = Math.min(read - offset, limit - writeAt);
                    System.arraycopy(buffer, offset, ring, writeAt, length);
                    offset += length;
                    writeAt = (writeAt + length) % limit;
                }
                retained = (int) Math.min(limit, (long) retained + read);
            }
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot read process output", exception);
        }

        byte[] captured;
        if (retained == limit) {
            captured = new byte[limit];
            System.arraycopy(ring, writeAt, captured, 0, limit - writeAt);
            System.arraycopy(ring, 0, captured, limit - writeAt, writeAt);
        } else {
            captured = new byte[retained];
            System.arraycopy(ring, 0, captured, 0, retained);
        }
        String text = new String(captured, StandardCharsets.UTF_8);
        if (total <= limit) {
            return text;
        }
        return "[output truncated; showing last " + limit + " of " + total
                + " bytes]\n" + text;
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
