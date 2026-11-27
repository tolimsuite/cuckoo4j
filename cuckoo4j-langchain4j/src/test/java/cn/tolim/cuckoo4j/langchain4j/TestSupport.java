package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VectorCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fixtures for the cuckoo4j LangChain4j tests. No network, no real providers.
 */
final class TestSupport {

    static final String PROVIDER_ID = "fake";
    static final String VIDEO_MODEL = "video-15";
    static final String AUDIO_MODEL = "audio-15";
    static final String IMAGE_MODEL = "image-1024";
    static final String VECTOR_MODEL = "vector-128";

    static final CostProfile VIDEO_COST = new CostProfile("USD", Map.of(
            CostUnit.GENERATED_SECOND, new BigDecimal("0.10"),
            CostUnit.REQUEST, new BigDecimal("0.05")));
    static final CostProfile AUDIO_COST = new CostProfile("USD", Map.of(
            CostUnit.GENERATED_SECOND, new BigDecimal("0.02"),
            CostUnit.THOUSAND_CHARACTERS, new BigDecimal("0.30"),
            CostUnit.REQUEST, new BigDecimal("0.01")));
    static final CostProfile IMAGE_COST = new CostProfile("USD", Map.of(
            CostUnit.IMAGE, new BigDecimal("0.04"),
            CostUnit.REQUEST, new BigDecimal("0.01")));
    static final CostProfile VECTOR_COST = new CostProfile("USD", Map.of(
            CostUnit.THOUSAND_TOKENS, new BigDecimal("0.02"),
            CostUnit.REQUEST, new BigDecimal("0.001")));

    private TestSupport() {
    }

    static MediaProvider provider() {
        return provider(video(), audio(), image(), vector());
    }

    static MediaProvider provider(ModelCapabilities... capabilities) {
        List<ModelCapabilities> models = List.of(capabilities);
        return new MediaProvider() {
            @Override
            public String providerId() {
                return PROVIDER_ID;
            }

            @Override
            public String displayName() {
                return "Fake Provider";
            }

            @Override
            public List<ModelCapabilities> capabilities() {
                return models;
            }
        };
    }

    static ModelCapabilities video() {
        VideoCapability capability = VideoCapability.standard(
                DurationRange.ofSeconds(1, 15),
                Set.of(AspectRatio.WIDESCREEN_16_9, AspectRatio.PORTRAIT_9_16),
                Set.of(Resolution.HD_720, Resolution.FHD_1080),
                Set.of(VideoCapability.Feature.TEXT_TO_VIDEO,
                        VideoCapability.Feature.FIRST_FRAME,
                        VideoCapability.Feature.REFERENCE_IMAGES),
                2, 1, Duration.ofSeconds(5));
        return ModelCapabilities.video(PROVIDER_ID, VIDEO_MODEL, capability, VIDEO_COST);
    }

    static ModelCapabilities audio() {
        AudioCapability capability = AudioCapability.standard(
                DurationRange.ofSeconds(1, 15),
                Set.of(24_000),
                1,
                Set.of("wav"),
                Set.of(AudioCapability.Feature.TEXT_TO_SPEECH),
                1000);
        return ModelCapabilities.audio(PROVIDER_ID, AUDIO_MODEL, capability, AUDIO_COST);
    }

    static ModelCapabilities image() {
        ImageCapability capability = ImageCapability.standard(
                Set.of(AspectRatio.SQUARE, AspectRatio.WIDESCREEN_16_9),
                new Resolution(1024, 1024),
                2,
                1,
                Set.of(ImageCapability.Feature.TEXT_TO_IMAGE));
        return ModelCapabilities.image(PROVIDER_ID, IMAGE_MODEL, capability, IMAGE_COST);
    }

    static ModelCapabilities vector() {
        VectorCapability capability = VectorCapability.standard(
                Set.of(128, 256),
                Set.of(DistanceMetric.COSINE, DistanceMetric.DOT_PRODUCT),
                2,
                1000,
                Set.of(VectorCapability.Feature.TEXT));
        return ModelCapabilities.vector(PROVIDER_ID, VECTOR_MODEL, capability, VECTOR_COST);
    }

    static Path write(Path directory, String name, String content) {
        try {
            Files.createDirectories(directory);
            Path file = directory.resolve(name);
            Files.writeString(file, content);
            return file;
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot write test file " + name, exception);
        }
    }

    static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException exception) {
            return 0L;
        }
    }

    /**
     * Pipeline that records executions and fabricates a local artifact matching the plan modality.
     */
    static final class FakePipeline implements GenerationPipeline {

        private final PlanningEngine planner;
        private final Path directory;
        private final List<GenerationPlan> executions = new ArrayList<>();

        FakePipeline(PlanningEngine planner, Path directory) {
            this.planner = planner;
            this.directory = directory;
        }

        @Override
        public GenerationPlan plan(MediaIntent intent) {
            return planner.plan(intent);
        }

        @Override
        public PipelineResult execute(MediaIntent intent) {
            return execute(plan(intent));
        }

        @Override
        public PipelineResult execute(GenerationPlan plan) {
            executions.add(plan);
            String extension = switch (plan.modality()) {
                case VIDEO -> "mp4";
                case AUDIO -> "wav";
                case IMAGE -> "png";
                case VECTOR -> "bin";
            };
            Path file = write(directory, "artifact-" + executions.size() + "." + extension,
                    "fake " + plan.modality().name().toLowerCase() + " bytes");
            MediaArtifact artifact = switch (plan.modality()) {
                case VIDEO -> MediaArtifact.video(file.toUri(), plan.targetDuration(),
                        Resolution.HD_720, size(file));
                case AUDIO -> MediaArtifact.audio(file.toUri(), plan.targetDuration(),
                        "audio/wav", size(file));
                case IMAGE -> MediaArtifact.image(file.toUri(), new Resolution(1024, 1024),
                        "image/png", size(file));
                case VECTOR -> throw new IllegalStateException("No vector artifact fixture");
            };
            GenerationUsage usage = switch (plan.modality()) {
                case VIDEO -> GenerationUsage.video(plan.targetDuration());
                case AUDIO -> GenerationUsage.audio(plan.targetDuration(), 10);
                case IMAGE -> GenerationUsage.image(1);
                case VECTOR -> GenerationUsage.empty();
            };
            return new PipelineResult(plan, List.of(artifact), List.of(), usage,
                    List.of("fake-task-" + executions.size()));
        }

        @Override
        public CostReport costReport() {
            return CostReport.empty();
        }

        List<GenerationPlan> executions() {
            return List.copyOf(executions);
        }
    }
}