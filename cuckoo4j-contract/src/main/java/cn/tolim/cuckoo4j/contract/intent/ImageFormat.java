package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;

import java.util.Objects;

/**
 * Requested image format and batch size.
 */
public record ImageFormat(AspectRatio aspectRatio, Resolution resolution, int count, String container) {

    public ImageFormat {
        Objects.requireNonNull(aspectRatio, "aspectRatio");
        Objects.requireNonNull(resolution, "resolution");
        container = container == null || container.isBlank() ? "png" : container.toLowerCase();
        if (count <= 0) {
            throw new IllegalArgumentException("count must be positive");
        }
    }

    public static ImageFormat single(AspectRatio aspectRatio, Resolution resolution) {
        return new ImageFormat(aspectRatio, resolution, 1, "png");
    }

    public static ImageFormat square1024(int count) {
        return new ImageFormat(AspectRatio.SQUARE, new Resolution(1024, 1024), count, "png");
    }

    public ImageFormat withCount(int newCount) {
        return new ImageFormat(aspectRatio, resolution, newCount, container);
    }

    public ImageFormat withResolution(Resolution newResolution) {
        return new ImageFormat(aspectRatio, newResolution, count, container);
    }
}