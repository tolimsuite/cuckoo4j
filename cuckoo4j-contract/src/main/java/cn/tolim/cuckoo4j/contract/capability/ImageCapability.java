package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * What an image model can ingest and produce.
 */
public record ImageCapability(
        Set<AspectRatio> aspectRatios,
        Resolution maxResolution,
        int maxBatchSize,
        int maxReferenceImages,
        Set<String> formats,
        Set<Feature> features) implements ModalityCapability {

    public enum Feature {
        TEXT_TO_IMAGE,
        IMAGE_EDIT,
        INPAINTING,
        STYLE_REFERENCE,
        MASK,
        UPSCALING,
        TRANSPARENT_BACKGROUND
    }

    public ImageCapability {
        Objects.requireNonNull(maxResolution, "maxResolution");
        aspectRatios = immutableSet(aspectRatios, "aspectRatios");
        formats = immutableSet(formats, "formats");
        features = immutableSet(features, "features");
        if (maxBatchSize <= 0) {
            throw new IllegalArgumentException("maxBatchSize must be positive");
        }
        if (maxReferenceImages < 0) {
            throw new IllegalArgumentException("maxReferenceImages must not be negative");
        }
    }

    public static ImageCapability standard(
            Set<AspectRatio> aspectRatios,
            Resolution maxResolution,
            int maxBatchSize,
            int maxReferenceImages,
            Set<Feature> features) {
        return new ImageCapability(aspectRatios, maxResolution, maxBatchSize,
                maxReferenceImages, Set.of("png", "jpg", "webp"), features);
    }

    @Override
    public Modality modality() {
        return Modality.IMAGE;
    }

    public boolean supports(Feature feature) {
        return features.contains(feature);
    }

    public boolean supports(AspectRatio aspectRatio) {
        return aspectRatios.contains(aspectRatio);
    }

    public boolean supportsFormat(String format) {
        return formats.contains(format.toLowerCase());
    }

    private static <T> Set<T> immutableSet(Set<T> value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(value));
    }
}