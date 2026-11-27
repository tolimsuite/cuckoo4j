package cn.tolim.cuckoo4j.media;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * File and artifact helpers for media processors.
 */
public final class MediaFiles {

    private MediaFiles() {
    }

    public static Path allocate(Path directory, String prefix, String extension) {
        try {
            Files.createDirectories(directory);
            String safePrefix = prefix == null || prefix.isBlank() ? "media" : sanitize(prefix);
            String safeExtension = extension == null || extension.isBlank() ? "bin" : sanitize(extension);
            return directory.resolve(safePrefix + "-" + UUID.randomUUID().toString().substring(0, 12)
                    + "." + safeExtension);
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot create media directory " + directory, exception);
        }
    }

    public static Path ensureParent(Path target) {
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) {
            try {
                Files.createDirectories(parent);
            } catch (IOException exception) {
                throw new MediaProcessingException("Cannot create directory " + parent, exception);
            }
        }
        return target;
    }

    public static Path requireLocalFile(URI source) {
        if (source == null || !"file".equalsIgnoreCase(source.getScheme())) {
            throw new MediaProcessingException("Expected a local file URI, got " + source);
        }
        Path path = Path.of(source);
        if (!Files.isRegularFile(path)) {
            throw new MediaProcessingException("Source file does not exist: " + path);
        }
        return path;
    }

    public static String extensionOf(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot + 1 < name.length() ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "bin";
    }

    public static MediaArtifact video(Path file, Duration duration, Resolution resolution) {
        return new MediaArtifact(file.toAbsolutePath().toUri(), Modality.VIDEO, "video/mp4",
                Optional.ofNullable(duration), Optional.ofNullable(resolution),
                size(file), Map.of());
    }

    public static MediaArtifact audio(Path file, Duration duration, String container) {
        String mime = switch (container == null ? "" : container.toLowerCase(Locale.ROOT)) {
            case "mp3" -> "audio/mpeg";
            case "m4a", "mp4" -> "audio/mp4";
            case "wav" -> "audio/wav";
            default -> "audio/" + (container == null ? "octet-stream" : container);
        };
        return new MediaArtifact(file.toAbsolutePath().toUri(), Modality.AUDIO, mime,
                Optional.ofNullable(duration), Optional.empty(), size(file), Map.of());
    }

    public static MediaArtifact image(Path file) {
        String extension = extensionOf(file);
        String mime = switch (extension) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            case "gif" -> "image/gif";
            default -> "image/png";
        };
        return new MediaArtifact(file.toAbsolutePath().toUri(), Modality.IMAGE, mime,
                Optional.empty(), Optional.empty(), size(file), Map.of());
    }

    public static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException exception) {
            return 0L;
        }
    }

    public static String sanitize(String value) {
        return value.replaceAll("[^A-Za-z0-9._-]", "-");
    }
}