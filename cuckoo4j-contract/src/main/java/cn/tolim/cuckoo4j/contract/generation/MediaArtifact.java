package cn.tolim.cuckoo4j.contract.generation;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.Resolution;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A generated media file or reachable provider URL.
 */
public record MediaArtifact(
        URI location,
        Modality modality,
        String mimeType,
        Optional<Duration> duration,
        Optional<Resolution> resolution,
        long sizeBytes,
        Map<String, String> attributes) {

    public MediaArtifact {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(modality, "modality");
        mimeType = mimeType == null || mimeType.isBlank() ? "application/octet-stream" : mimeType;
        duration = duration == null ? Optional.empty() : duration;
        resolution = resolution == null ? Optional.empty() : resolution;
        duration.ifPresent(value -> {
            if (value.isNegative()) {
                throw new IllegalArgumentException("Artifact duration must not be negative");
            }
        });
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative");
        }
        attributes = attributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    public static MediaArtifact video(URI location, Duration duration, Resolution resolution, long size) {
        return new MediaArtifact(location, Modality.VIDEO, "video/mp4",
                Optional.ofNullable(duration), Optional.ofNullable(resolution), size, Map.of());
    }

    public static MediaArtifact audio(URI location, Duration duration, String mimeType, long size) {
        return new MediaArtifact(location, Modality.AUDIO, mimeType,
                Optional.ofNullable(duration), Optional.empty(), size, Map.of());
    }

    public static MediaArtifact image(URI location, Resolution resolution, String mimeType, long size) {
        return new MediaArtifact(location, Modality.IMAGE, mimeType,
                Optional.empty(), Optional.ofNullable(resolution), size, Map.of());
    }

    public static MediaArtifact file(Path path, Modality modality, String mimeType,
                                     Duration duration, Resolution resolution, long size) {
        return new MediaArtifact(path.toAbsolutePath().toUri(), modality, mimeType,
                Optional.ofNullable(duration), Optional.ofNullable(resolution), size, Map.of());
    }

    public boolean isLocalFile() {
        return "file".equalsIgnoreCase(location.getScheme());
    }

    public Path localPath() {
        if (!isLocalFile()) {
            throw new IllegalStateException("Artifact is not a local file: " + location);
        }
        return Path.of(location);
    }
}