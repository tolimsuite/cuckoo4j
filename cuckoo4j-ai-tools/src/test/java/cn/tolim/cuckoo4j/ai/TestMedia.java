package cn.tolim.cuckoo4j.ai;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class TestMedia {

    static final String PROVIDER = "fake";
    static final String IMAGE_MODEL = "image-1024";

    private TestMedia() {
    }

    static DefaultPlanningEngine planner() {
        return new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(provider())));
    }

    private static MediaProvider provider() {
        ImageCapability capability = ImageCapability.standard(
                Set.of(AspectRatio.SQUARE, AspectRatio.WIDESCREEN_16_9),
                new Resolution(1024, 1024),
                2,
                1,
                Set.of(ImageCapability.Feature.TEXT_TO_IMAGE));
        ModelCapabilities image = ModelCapabilities.image(
                PROVIDER, IMAGE_MODEL, capability,
                new CostProfile("USD", Map.of(
                        CostUnit.IMAGE, new BigDecimal("0.04"),
                        CostUnit.REQUEST, new BigDecimal("0.01"))));
        return new MediaProvider() {
            @Override
            public String providerId() {
                return PROVIDER;
            }

            @Override
            public String displayName() {
                return "Fake Provider";
            }

            @Override
            public List<ModelCapabilities> capabilities() {
                return List.of(image);
            }
        };
    }

    static final class FakePipeline implements GenerationPipeline {

        private final PlanningEngine planner;
        private final Path directory;
        private final List<GenerationPlan> executions = new ArrayList<>();
        private final AtomicBoolean failNext = new AtomicBoolean();
        private volatile Consumer<GenerationPlan> beforeExecute = plan -> {
        };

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
            beforeExecute.accept(plan);
            if (failNext.getAndSet(false)) {
                throw new ProviderException(ProviderFailure.timeout(
                        "simulated ambiguous timeout after submission"));
            }
            try {
                Files.createDirectories(directory);
                Path artifact = directory.resolve("artifact-" + executions.size() + ".png");
                Files.writeString(artifact, "fake image bytes");
                MediaArtifact media = MediaArtifact.image(
                        artifact.toUri(), new Resolution(1024, 1024), "image/png",
                        Files.size(artifact));
                return new PipelineResult(plan, List.of(media), List.of(),
                        GenerationUsage.image(1), List.of("task-" + executions.size()));
            } catch (IOException exception) {
                throw new IllegalStateException(exception);
            }
        }

        @Override
        public CostReport costReport() {
            return CostReport.empty();
        }

        List<GenerationPlan> executions() {
            return List.copyOf(executions);
        }

        void failNextExecution() {
            failNext.set(true);
        }

        void beforeExecute(Consumer<GenerationPlan> hook) {
            beforeExecute = hook;
        }
    }
}
