package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Builds local media artifacts after a provider download.
 */
public final class ProviderFiles {

    private ProviderFiles() {
    }

    /**
     * @param file       local file
     * @param duration   generated duration, may be {@code null}
     * @param resolution generated resolution, may be {@code null}
     * @return a video artifact with no extra attributes
     */
    public static MediaArtifact video(Path file, Duration duration, Resolution resolution) {
        return video(file, duration, resolution, Map.of());
    }

    /**
     * @param file       local file
     * @param duration   generated duration, may be {@code null}
     * @param resolution generated resolution, may be {@code null}
     * @param attributes extra artifact attributes, for example a SHA-256 digest
     * @return a video artifact
     */
    public static MediaArtifact video(Path file, Duration duration, Resolution resolution,
                                      Map<String, String> attributes) {
        return new MediaArtifact(file.toAbsolutePath().toUri(), Modality.VIDEO, "video/mp4",
                Optional.ofNullable(duration), Optional.ofNullable(resolution),
                ArtifactFiles.size(file), attributes);
    }

    /**
     * @param file       local file
     * @param mimeType   artifact MIME type
     * @param resolution generated resolution, may be {@code null}
     * @return an image artifact with no extra attributes
     */
    public static MediaArtifact image(Path file, String mimeType, Resolution resolution) {
        return image(file, mimeType, resolution, Map.of());
    }

    /**
     * @param file       local file
     * @param mimeType   artifact MIME type
     * @param resolution generated resolution, may be {@code null}
     * @param attributes extra artifact attributes, for example a SHA-256 digest
     * @return an image artifact
     */
    public static MediaArtifact image(Path file, String mimeType, Resolution resolution,
                                      Map<String, String> attributes) {
        return new MediaArtifact(file.toAbsolutePath().toUri(), Modality.IMAGE, mimeType,
                Optional.empty(), Optional.ofNullable(resolution),
                ArtifactFiles.size(file), attributes);
    }

    /**
     * @param file     local file
     * @param mimeType artifact MIME type
     * @param duration generated duration, may be {@code null}
     * @return an audio artifact with no extra attributes
     */
    public static MediaArtifact audio(Path file, String mimeType, Duration duration) {
        return audio(file, mimeType, duration, Map.of());
    }

    /**
     * @param file       local file
     * @param mimeType   artifact MIME type
     * @param duration   generated duration, may be {@code null}
     * @param attributes extra artifact attributes, for example a SHA-256 digest
     * @return an audio artifact
     */
    public static MediaArtifact audio(Path file, String mimeType, Duration duration,
                                      Map<String, String> attributes) {
        return new MediaArtifact(file.toAbsolutePath().toUri(), Modality.AUDIO, mimeType,
                Optional.ofNullable(duration), Optional.empty(),
                ArtifactFiles.size(file), attributes);
    }
}