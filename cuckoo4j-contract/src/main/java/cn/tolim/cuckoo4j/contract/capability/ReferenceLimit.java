package cn.tolim.cuckoo4j.contract.capability;

import java.time.Duration;

/**
 * Limits on reference assets a model accepts in one request.
 */
public record ReferenceLimit(int images, int videos, Duration maxAudioDuration) {

    public ReferenceLimit {
        if (images < 0 || videos < 0) {
            throw new IllegalArgumentException("Reference counts must not be negative");
        }
        if (maxAudioDuration == null || maxAudioDuration.isNegative()) {
            throw new IllegalArgumentException("maxAudioDuration must not be negative");
        }
    }

    public static ReferenceLimit none() {
        return new ReferenceLimit(0, 0, Duration.ZERO);
    }

    public static ReferenceLimit images(int count) {
        return new ReferenceLimit(count, 0, Duration.ZERO);
    }

    public static ReferenceLimit imagesAndVideos(int images, int videos) {
        return new ReferenceLimit(images, videos, Duration.ZERO);
    }

    public boolean allowsImages(int count) {
        return count <= images;
    }

    public boolean allowsVideos(int count) {
        return count <= videos;
    }
}