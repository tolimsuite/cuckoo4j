package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Prepares and executes FFmpeg commands.
 */
public final class FfmpegCommandExecutor {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);

    private final Path ffmpeg;
    private final CommandExecutor executor;
    private final Duration defaultTimeout;

    public FfmpegCommandExecutor(Path ffmpeg, CommandExecutor executor, Duration defaultTimeout) {
        this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.defaultTimeout = Objects.requireNonNull(defaultTimeout, "defaultTimeout");
        if (defaultTimeout.isNegative() || defaultTimeout.isZero()) {
            throw new IllegalArgumentException("defaultTimeout must be positive");
        }
    }

    public FfmpegCommandExecutor(Path ffmpeg, CommandExecutor executor) {
        this(ffmpeg, executor, DEFAULT_TIMEOUT);
    }

    public static FfmpegCommandExecutor create() {
        return new FfmpegCommandExecutor(FfmpegLocator.locate(), new ProcessCommandExecutor());
    }

    public static FfmpegCommandExecutor create(Path ffmpeg) {
        return new FfmpegCommandExecutor(ffmpeg, new ProcessCommandExecutor());
    }

    public Path ffmpegPath() {
        return ffmpeg;
    }

    public Duration defaultTimeout() {
        return defaultTimeout;
    }

    public List<String> command(List<String> arguments) {
        List<String> command = new ArrayList<>(arguments.size() + 5);
        command.add(ffmpeg.toString());
        command.add("-hide_banner");
        command.add("-nostdin");
        command.add("-y");
        command.addAll(arguments);
        return List.copyOf(command);
    }

    public ExecutionResult run(List<String> arguments) {
        return run(arguments, defaultTimeout);
    }

    public ExecutionResult run(List<String> arguments, Duration timeout) {
        Objects.requireNonNull(arguments, "arguments");
        return executor.execute(command(arguments), timeout);
    }

    /**
     * Runs FFmpeg and throws a {@link MediaProcessingException} when the exit code is non-zero.
     */
    public ExecutionResult execute(List<String> arguments, Duration timeout) {
        ExecutionResult result = run(arguments, timeout);
        if (!result.successful()) {
            String message = result.stderr().isBlank() ? result.stdout() : result.stderr();
            throw new MediaProcessingException(
                    "FFmpeg failed with exit code " + result.exitCode() + ": " + abbreviate(message));
        }
        return result;
    }

    public ExecutionResult execute(List<String> arguments) {
        return execute(arguments, defaultTimeout);
    }

    private static String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 2000 ? value : value.substring(0, 2000) + "...";
    }
}