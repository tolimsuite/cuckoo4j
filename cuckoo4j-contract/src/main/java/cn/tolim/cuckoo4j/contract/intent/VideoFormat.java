package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;

import java.util.Objects;

/**
 * Requested video format.
 */
public record VideoFormat(
        AspectRatio aspectRatio,
        Resolution resolution,
        int framesPerSecond,
        boolean includeAudio,
        String container) {

    public VideoFormat {
        Objects.requireNonNull(aspectRatio, "aspectRatio");
        Objects.requireNonNull(resolution, "resolution");
        container = container == null || container.isBlank() ? "mp4" : container.toLowerCase();
        if (framesPerSecond <= 0) {
            throw new IllegalArgumentException("framesPerSecond must be positive");
        }
    }

    public static VideoFormat mp4(AspectRatio aspectRatio, Resolution resolution, int fps, boolean audio) {
        return new VideoFormat(aspectRatio, resolution, fps, audio, "mp4");
    }

    public static VideoFormat widescreen720p(boolean audio) {
        return mp4(AspectRatio.WIDESCREEN_16_9, Resolution.HD_720, 24, audio);
    }

    public static VideoFormat widescreen1080p(boolean audio) {
        return mp4(AspectRatio.WIDESCREEN_16_9, Resolution.FHD_1080, 24, audio);
    }

    public VideoFormat withResolution(Resolution newResolution) {
        return new VideoFormat(aspectRatio, newResolution, framesPerSecond, includeAudio, container);
    }

    public VideoFormat withAspectRatio(AspectRatio newAspectRatio) {
        return new VideoFormat(newAspectRatio, resolution, framesPerSecond, includeAudio, container);
    }

    public VideoFormat withFramesPerSecond(int fps) {
        return new VideoFormat(aspectRatio, resolution, fps, includeAudio, container);
    }

    public VideoFormat withAudio(boolean audio) {
        return new VideoFormat(aspectRatio, resolution, framesPerSecond, audio, container);
    }
}