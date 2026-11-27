package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * What a speech/audio model can ingest and produce.
 */
public record AudioCapability(
        DurationRange durationRange,
        Set<Integer> sampleRates,
        int maxChannels,
        Set<String> formats,
        Set<Feature> features,
        int maxCharacters) implements ModalityCapability {

    public enum Feature {
        TEXT_TO_SPEECH,
        VOICE_CLONE,
        EMOTION,
        SPEED_CONTROL,
        PITCH_CONTROL,
        REFERENCE_AUDIO,
        STREAMING,
        MUSIC_GENERATION
    }

    public AudioCapability {
        Objects.requireNonNull(durationRange, "durationRange");
        sampleRates = immutableSet(sampleRates, "sampleRates");
        formats = immutableSet(formats, "formats");
        features = immutableSet(features, "features");
        if (sampleRates.stream().anyMatch(rate -> rate <= 0)) {
            throw new IllegalArgumentException("Sample rates must be positive");
        }
        if (maxChannels <= 0) {
            throw new IllegalArgumentException("maxChannels must be positive");
        }
        if (maxCharacters <= 0) {
            throw new IllegalArgumentException("maxCharacters must be positive");
        }
    }

    public static AudioCapability standard(
            DurationRange durationRange,
            Set<Integer> sampleRates,
            int maxChannels,
            Set<String> formats,
            Set<Feature> features,
            int maxCharacters) {
        return new AudioCapability(durationRange, sampleRates, maxChannels, formats, features, maxCharacters);
    }

    @Override
    public Modality modality() {
        return Modality.AUDIO;
    }

    public boolean supports(Feature feature) {
        return features.contains(feature);
    }

    public boolean supportsSampleRate(int sampleRate) {
        return sampleRates.contains(sampleRate);
    }

    public boolean supportsChannels(int channels) {
        return channels > 0 && channels <= maxChannels;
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