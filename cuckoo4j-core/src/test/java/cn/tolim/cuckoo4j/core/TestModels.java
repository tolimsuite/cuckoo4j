package cn.tolim.cuckoo4j.core;

import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VectorCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TestModels {

    public static final CostProfile VIDEO_COST = new CostProfile("USD", Map.of(
            CostUnit.GENERATED_SECOND, new BigDecimal("0.10"),
            CostUnit.REQUEST, new BigDecimal("0.05")));
    public static final CostProfile AUDIO_COST = new CostProfile("USD", Map.of(
            CostUnit.GENERATED_SECOND, new BigDecimal("0.02"),
            CostUnit.THOUSAND_CHARACTERS, new BigDecimal("0.30"),
            CostUnit.REQUEST, new BigDecimal("0.01")));
    public static final CostProfile IMAGE_COST = new CostProfile("USD", Map.of(
            CostUnit.IMAGE, new BigDecimal("0.04"),
            CostUnit.REQUEST, new BigDecimal("0.01")));
    public static final CostProfile VECTOR_COST = new CostProfile("USD", Map.of(
            CostUnit.THOUSAND_TOKENS, new BigDecimal("0.02"),
            CostUnit.REQUEST, new BigDecimal("0.001")));

    private TestModels() {
    }

    public static ModelCapabilities video(String providerId, String modelId, int maxSeconds, boolean nativeAudio) {
        Set<VideoCapability.Feature> features = nativeAudio
                ? Set.of(VideoCapability.Feature.TEXT_TO_VIDEO, VideoCapability.Feature.FIRST_FRAME,
                        VideoCapability.Feature.LAST_FRAME, VideoCapability.Feature.REFERENCE_IMAGES,
                        VideoCapability.Feature.NATIVE_AUDIO)
                : Set.of(VideoCapability.Feature.TEXT_TO_VIDEO, VideoCapability.Feature.FIRST_FRAME,
                        VideoCapability.Feature.LAST_FRAME, VideoCapability.Feature.REFERENCE_IMAGES);
        VideoCapability capability = VideoCapability.standard(
                DurationRange.ofSeconds(4, maxSeconds),
                Set.of(AspectRatio.WIDESCREEN_16_9, AspectRatio.PORTRAIT_9_16),
                Set.of(Resolution.HD_720, Resolution.FHD_1080),
                features,
                2, 1, Duration.ofSeconds(5));
        return ModelCapabilities.video(providerId, modelId, capability, VIDEO_COST);
    }

    public static ModelCapabilities video(
            String providerId, String modelId, int maxSeconds, boolean nativeAudio, CostProfile cost) {
        ModelCapabilities base = video(providerId, modelId, maxSeconds, nativeAudio);
        return new ModelCapabilities(base.providerId(), base.modelId(), base.displayName(),
                base.capabilities(), cost, base.attributes());
    }

    public static ModelCapabilities audio(String providerId, String modelId, int maxSeconds) {
        AudioCapability capability = AudioCapability.standard(
                DurationRange.ofSeconds(4, maxSeconds),
                Set.of(16_000, 24_000),
                1,
                Set.of("wav", "mp3"),
                Set.of(AudioCapability.Feature.TEXT_TO_SPEECH,
                        AudioCapability.Feature.SPEED_CONTROL,
                        AudioCapability.Feature.EMOTION),
                1000);
        return ModelCapabilities.audio(providerId, modelId, capability, AUDIO_COST);
    }

    public static ModelCapabilities image(String providerId, String modelId) {
        ImageCapability capability = ImageCapability.standard(
                Set.of(AspectRatio.SQUARE, AspectRatio.WIDESCREEN_16_9),
                new Resolution(1024, 1024),
                2,
                1,
                Set.of(ImageCapability.Feature.TEXT_TO_IMAGE,
                        ImageCapability.Feature.STYLE_REFERENCE));
        return ModelCapabilities.image(providerId, modelId, capability, IMAGE_COST);
    }

    public static ModelCapabilities vector(String providerId, String modelId) {
        VectorCapability capability = VectorCapability.standard(
                Set.of(128, 256),
                Set.of(DistanceMetric.COSINE, DistanceMetric.DOT_PRODUCT),
                2,
                1000,
                Set.of(VectorCapability.Feature.TEXT));
        return ModelCapabilities.vector(providerId, modelId, capability, VECTOR_COST);
    }

    public static MediaProvider provider(String providerId, ModelCapabilities... models) {
        return new MediaProvider() {
            @Override
            public String providerId() {
                return providerId;
            }

            @Override
            public String displayName() {
                return providerId;
            }

            @Override
            public List<ModelCapabilities> capabilities() {
                return List.of(models);
            }
        };
    }
}