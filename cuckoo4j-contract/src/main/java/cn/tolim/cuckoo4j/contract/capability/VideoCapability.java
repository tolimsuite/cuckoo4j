package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * What a video model can ingest and produce.
 */
public record VideoCapability(
        DurationRange durationRange,
        Set<AspectRatio> aspectRatios,
        Set<Resolution> resolutions,
        Set<Feature> features,
        ReferenceLimit referenceLimit,
        Set<Integer> frameRates,
        Set<String> containers) implements ModalityCapability {

    public enum Feature {
        TEXT_TO_VIDEO,
        IMAGE_TO_VIDEO,
        FIRST_FRAME,
        LAST_FRAME,
        REFERENCE_IMAGES,
        REFERENCE_VIDEOS,
        REFERENCE_AUDIO,
        NATIVE_AUDIO,
        MULTI_SHOT,
        VIDEO_EXTENSION
    }

    public VideoCapability {
        Objects.requireNonNull(durationRange, "durationRange");
        Objects.requireNonNull(referenceLimit, "referenceLimit");
        aspectRatios = immutableSet(aspectRatios, "aspectRatios");
        resolutions = immutableSet(resolutions, "resolutions");
        features = immutableSet(features, "features");
        frameRates = immutableSet(frameRates, "frameRates");
        containers = immutableSet(containers, "containers");
        if (frameRates.stream().anyMatch(fps -> fps <= 0)) {
            throw new IllegalArgumentException("Frame rates must be positive");
        }
    }

    /**
     * Convenience factory for the common case of MP4 output at 24 fps.
     */
    public static VideoCapability standard(
            DurationRange durationRange,
            Set<AspectRatio> aspectRatios,
            Set<Resolution> resolutions,
            Set<Feature> features,
            int maxReferenceImages,
            int maxReferenceVideos,
            Duration maxReferenceAudio) {
        return new VideoCapability(
                durationRange,
                aspectRatios,
                resolutions,
                features,
                new ReferenceLimit(maxReferenceImages, maxReferenceVideos, maxReferenceAudio),
                Set.of(24),
                Set.of("mp4"));
    }

    @Override
    public Modality modality() {
        return Modality.VIDEO;
    }

    public boolean supports(Feature feature) {
        return features.contains(feature);
    }

    public boolean supports(AspectRatio aspectRatio) {
        return aspectRatios.contains(aspectRatio);
    }

    public boolean supports(Resolution resolution) {
        return resolutions.contains(resolution);
    }

    public boolean supportsFrameRate(int fps) {
        return frameRates.contains(fps);
    }

    public boolean supportsContainer(String container) {
        return containers.contains(container.toLowerCase());
    }

    public VideoCapability withFeature(Feature feature) {
        LinkedHashSet<Feature> updated = new LinkedHashSet<>(features);
        updated.add(feature);
        return new VideoCapability(durationRange, aspectRatios, resolutions, updated,
                referenceLimit, frameRates, containers);
    }

    public VideoCapability withoutFeature(Feature feature) {
        LinkedHashSet<Feature> updated = new LinkedHashSet<>(features);
        updated.remove(feature);
        return new VideoCapability(durationRange, aspectRatios, resolutions, updated,
                referenceLimit, frameRates, containers);
    }

    private static <T> Set<T> immutableSet(Set<T> value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(value));
    }
}