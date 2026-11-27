package cn.tolim.cuckoo4j.core.pipeline;

import cn.tolim.cuckoo4j.contract.media.AudioPostProcessor;
import cn.tolim.cuckoo4j.contract.media.ImagePostProcessor;
import cn.tolim.cuckoo4j.contract.media.VideoPostProcessor;

import java.util.Objects;
import java.util.Optional;

/**
 * Optional local media processing backends available to the pipeline.
 */
public record MediaPostProcessors(
        Optional<VideoPostProcessor> video,
        Optional<AudioPostProcessor> audio,
        Optional<ImagePostProcessor> image) {

    public MediaPostProcessors {
        Objects.requireNonNull(video, "video");
        Objects.requireNonNull(audio, "audio");
        Objects.requireNonNull(image, "image");
    }

    public static MediaPostProcessors none() {
        return new MediaPostProcessors(Optional.empty(), Optional.empty(), Optional.empty());
    }

    public static MediaPostProcessors of(
            VideoPostProcessor video, AudioPostProcessor audio, ImagePostProcessor image) {
        return new MediaPostProcessors(
                Optional.ofNullable(video), Optional.ofNullable(audio), Optional.ofNullable(image));
    }
}