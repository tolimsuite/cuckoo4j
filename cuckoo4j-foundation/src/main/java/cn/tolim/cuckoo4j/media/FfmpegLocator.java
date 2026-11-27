package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Locates the FFmpeg executable.
 *
 * <p>Resolution order: system property {@code cuckoo4j.ffmpeg}, environment variable
 * {@code CUCKOO4J_FFMPEG}, then {@code ffmpeg} on {@code PATH}.</p>
 */
public final class FfmpegLocator {

    public static final String SYSTEM_PROPERTY = "cuckoo4j.ffmpeg";
    public static final String ENVIRONMENT_VARIABLE = "CUCKOO4J_FFMPEG";

    private FfmpegLocator() {
    }

    public static Path locate() {
        return find().orElseThrow(() -> new MediaProcessingException(
                "FFmpeg was not found. Install ffmpeg or set -D" + SYSTEM_PROPERTY
                        + "=/path/to/ffmpeg or " + ENVIRONMENT_VARIABLE + "=/path/to/ffmpeg."));
    }

    public static Optional<Path> find() {
        String configured = System.getProperty(SYSTEM_PROPERTY);
        if (configured == null || configured.isBlank()) {
            configured = System.getenv(ENVIRONMENT_VARIABLE);
        }
        if (configured != null && !configured.isBlank()) {
            Path path = Path.of(configured);
            return isExecutable(path) ? Optional.of(path.toAbsolutePath()) : Optional.empty();
        }
        String pathEnvironment = System.getenv("PATH");
        if (pathEnvironment == null || pathEnvironment.isBlank()) {
            return Optional.empty();
        }
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
                .contains("win") ? "ffmpeg.exe" : "ffmpeg";
        List<String> candidates = new ArrayList<>(List.of(pathEnvironment.split(File.pathSeparator)));
        for (String directory : candidates) {
            if (directory.isBlank()) {
                continue;
            }
            Path candidate = Path.of(directory, executable);
            if (isExecutable(candidate)) {
                return Optional.of(candidate.toAbsolutePath());
            }
        }
        return Optional.empty();
    }

    public static boolean isAvailable() {
        return find().isPresent();
    }

    private static boolean isExecutable(Path path) {
        return Files.isRegularFile(path) && Files.isExecutable(path);
    }
}