package cn.tolim.cuckoo4j.media.video;

import java.util.List;
import java.util.Objects;

/**
 * Developer-facing FFmpeg encoding profile.
 *
 * <p>Use {@link #h264()} for the backward-compatible SDR default or {@link #hevc10BitHdr()} for
 * 10-bit PQ/BT.2020 H.265 output. The profile only configures the encoder and muxer; color filters
 * such as {@code ToneMap} remain explicit operations.</p>
 */
public record VideoEncodingProfile(
        String container,
        String videoCodec,
        String pixelFormat,
        List<String> videoOptions,
        String audioCodec,
        String audioBitrate,
        List<String> outputOptions) {

    public VideoEncodingProfile {
        container = requireText(container, "container");
        videoCodec = requireText(videoCodec, "videoCodec");
        pixelFormat = requireText(pixelFormat, "pixelFormat");
        videoOptions = copyOptions(videoOptions, "videoOptions");
        audioCodec = requireText(audioCodec, "audioCodec");
        audioBitrate = requireText(audioBitrate, "audioBitrate");
        outputOptions = copyOptions(outputOptions, "outputOptions");
    }

    /**
     * Backward-compatible H.264 8-bit SDR profile.
     */
    public static VideoEncodingProfile h264() {
        return new VideoEncodingProfile(
                "mp4", "libx264", "yuv420p",
                List.of("-preset", "medium", "-crf", "20"),
                "aac", "192k",
                List.of("-movflags", "+faststart"));
    }

    /**
     * H.265 10-bit HDR10 profile: BT.2020 primaries, PQ transfer, BT.2020 non-constant luminance.
     */
    public static VideoEncodingProfile hevc10BitHdr() {
        return new VideoEncodingProfile(
                "mp4", "libx265", "yuv420p10le",
                List.of("-preset", "medium", "-crf", "18", "-tag:v", "hvc1",
                        "-colorspace", "bt2020nc", "-color_primaries", "bt2020",
                        "-color_trc", "smpte2084"),
                "aac", "192k",
                List.of("-movflags", "+faststart"));
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private static List<String> copyOptions(List<String> options, String field) {
        Objects.requireNonNull(options, field);
        if (options.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException(field + " must not contain blank values");
        }
        return List.copyOf(options);
    }
}
