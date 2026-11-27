package cn.tolim.cuckoo4j.core;

import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.media.AudioPostProcessor;
import cn.tolim.cuckoo4j.contract.media.ImagePostProcessor;
import cn.tolim.cuckoo4j.contract.media.VideoPostProcessor;
import cn.tolim.cuckoo4j.contract.pipeline.CostLedger;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressor;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningAssessment;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.core.cost.InMemoryCostLedger;
import cn.tolim.cuckoo4j.core.pipeline.DefaultMediaPipeline;
import cn.tolim.cuckoo4j.core.pipeline.MediaPostProcessors;
import cn.tolim.cuckoo4j.core.pipeline.NoopPipelineExecutionTracker;
import cn.tolim.cuckoo4j.core.pipeline.PipelineExecutionTracker;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.prompt.HeuristicPromptCompressor;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * User-facing facade that wires the registry, planner, cost ledger and media pipeline.
 *
 * <pre>{@code
 * Cuckoo4j cuckoo = Cuckoo4j.builder()
 *         .providers(new OpenAiCompatibleProvider(config))
 *         .videoPostProcessor(FfmpegVideoPostProcessor.create())
 *         .build();
 *
 * GenerationPlan plan = cuckoo.plan(intent);
 * PipelineResult result = cuckoo.execute(plan);
 * }</pre>
 */
public final class Cuckoo4j implements GenerationPipeline {

    private final DefaultProviderRegistry registry;
    private final DefaultPlanningEngine planner;
    private final DefaultMediaPipeline pipeline;

    private Cuckoo4j(
            DefaultProviderRegistry registry,
            DefaultPlanningEngine planner,
            DefaultMediaPipeline pipeline) {
        this.registry = registry;
        this.planner = planner;
        this.pipeline = pipeline;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Wraps an already assembled registry, planner and pipeline. Useful for dependency-injection
     * frameworks that build the components as separate beans.
     *
     * @param registry provider and capability registry
     * @param planner  planning engine
     * @param pipeline execution pipeline
     * @return a facade sharing the supplied components
     */
    public static Cuckoo4j from(
            DefaultProviderRegistry registry,
            DefaultPlanningEngine planner,
            DefaultMediaPipeline pipeline) {
        return new Cuckoo4j(
                Objects.requireNonNull(registry, "registry"),
                Objects.requireNonNull(planner, "planner"),
                Objects.requireNonNull(pipeline, "pipeline"));
    }

    @Override
    public GenerationPlan plan(MediaIntent intent) {
        return pipeline.plan(intent);
    }

    @Override
    public PipelineResult execute(MediaIntent intent) {
        return pipeline.execute(intent);
    }

    @Override
    public PipelineResult execute(GenerationPlan plan) {
        return pipeline.execute(plan);
    }

    @Override
    public CostReport costReport() {
        return pipeline.costReport();
    }

    public PlanningAssessment assess(MediaIntent intent) {
        return planner.assess(intent);
    }

    public DefaultProviderRegistry registry() {
        return registry;
    }

    public DefaultPlanningEngine planner() {
        return planner;
    }

    public Path workDirectory() {
        return pipeline.workDirectory();
    }

    public PipelineExecutionTracker executionTracker() {
        return pipeline.executionTracker();
    }

    /**
     * Fluent builder. All components are optional; a planning-only instance needs at least one
     * registered provider and no media processors.
     */
    public static final class Builder {

        private final List<MediaProvider> providers = new ArrayList<>();
        private PromptCompressor promptCompressor = new HeuristicPromptCompressor();
        private CostLedger ledger = new InMemoryCostLedger();
        private VideoPostProcessor videoPostProcessor;
        private AudioPostProcessor audioPostProcessor;
        private ImagePostProcessor imagePostProcessor;
        private Path workDirectory;
        private Duration providerTimeout = Duration.ofMinutes(15);
        private Duration pollInterval = Duration.ofSeconds(3);
        private PipelineExecutionTracker executionTracker = new NoopPipelineExecutionTracker();

        private Builder() {
        }

        public Builder provider(MediaProvider provider) {
            providers.add(Objects.requireNonNull(provider, "provider"));
            return this;
        }

        public Builder providers(MediaProvider... providers) {
            Arrays.stream(providers).forEach(this::provider);
            return this;
        }

        public Builder promptCompressor(PromptCompressor promptCompressor) {
            this.promptCompressor = Objects.requireNonNull(promptCompressor, "promptCompressor");
            return this;
        }

        public Builder costLedger(CostLedger ledger) {
            this.ledger = Objects.requireNonNull(ledger, "ledger");
            return this;
        }

        public Builder videoPostProcessor(VideoPostProcessor processor) {
            this.videoPostProcessor = processor;
            return this;
        }

        public Builder audioPostProcessor(AudioPostProcessor processor) {
            this.audioPostProcessor = processor;
            return this;
        }

        public Builder imagePostProcessor(ImagePostProcessor processor) {
            this.imagePostProcessor = processor;
            return this;
        }

        public Builder workDirectory(Path workDirectory) {
            this.workDirectory = workDirectory;
            return this;
        }

        public Builder providerTimeout(Duration providerTimeout) {
            this.providerTimeout = Objects.requireNonNull(providerTimeout, "providerTimeout");
            return this;
        }

        public Builder pollInterval(Duration pollInterval) {
            this.pollInterval = Objects.requireNonNull(pollInterval, "pollInterval");
            return this;
        }

        public Builder executionTracker(PipelineExecutionTracker executionTracker) {
            this.executionTracker = Objects.requireNonNull(executionTracker, "executionTracker");
            return this;
        }

        public Cuckoo4j build() {
            DefaultProviderRegistry registry = new DefaultProviderRegistry(providers);
            DefaultPlanningEngine planner = new DefaultPlanningEngine(registry, promptCompressor);
            MediaPostProcessors processors = MediaPostProcessors.of(
                    videoPostProcessor, audioPostProcessor, imagePostProcessor);
            Path workspace = workDirectory;
            if (workspace == null) {
                workspace = createWorkspace();
            }
            DefaultMediaPipeline pipeline = new DefaultMediaPipeline(
                    registry, planner, ledger, processors,
                    providerTimeout, pollInterval, workspace, executionTracker);
            return new Cuckoo4j(registry, planner, pipeline);
        }

        private static Path createWorkspace() {
            try {
                return java.nio.file.Files.createTempDirectory("cuckoo4j-");
            } catch (java.io.IOException exception) {
                throw new IllegalStateException("Cannot create cuckoo4j workspace", exception);
            }
        }
    }
}