package cn.tolim.cuckoo4j.core.pipeline;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingRequest;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingVector;
import cn.tolim.cuckoo4j.contract.generation.GenerationTask;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.media.AudioPostProcessor;
import cn.tolim.cuckoo4j.contract.media.ImagePostProcessor;
import cn.tolim.cuckoo4j.contract.media.VideoPostProcessor;
import cn.tolim.cuckoo4j.contract.pipeline.CostEntry;
import cn.tolim.cuckoo4j.contract.pipeline.CostLedger;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.contract.pipeline.GenerationPipeline;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.AudioGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.GenerationSegment;
import cn.tolim.cuckoo4j.contract.plan.ImageGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.contract.plan.VectorGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.VideoGenerationPlan;
import cn.tolim.cuckoo4j.contract.provider.AudioProvider;
import cn.tolim.cuckoo4j.contract.provider.EmbeddingProvider;
import cn.tolim.cuckoo4j.contract.provider.ImageProvider;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.contract.provider.ProviderRegistry;
import cn.tolim.cuckoo4j.contract.provider.VideoProvider;
import cn.tolim.cuckoo4j.contract.plan.PlanningEngine;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Executes a plan by calling providers in segment order, then applying local media operations.
 *
 * <p>Provider artifacts should be local files for operations that require post-processing. The
 * pipeline allocates local targets in a workspace directory; the caller owns that directory and
 * its artifacts after execution.</p>
 */
public final class DefaultMediaPipeline implements GenerationPipeline {

    private static final Duration DEFAULT_PROVIDER_TIMEOUT = Duration.ofMinutes(15);
    private static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(3);

    private final ProviderRegistry providers;
    private final PlanningEngine planner;
    private final CostLedger ledger;
    private final MediaPostProcessors processors;
    private final Duration providerTimeout;
    private final Duration pollInterval;
    private final Path workDirectory;
    private final PipelineExecutionTracker executionTracker;

    public DefaultMediaPipeline(
            ProviderRegistry providers, PlanningEngine planner, CostLedger ledger) {
        this(providers, planner, ledger, MediaPostProcessors.none(),
                DEFAULT_PROVIDER_TIMEOUT, DEFAULT_POLL_INTERVAL, createDefaultWorkspace(),
                new NoopPipelineExecutionTracker());
    }

    public DefaultMediaPipeline(
            ProviderRegistry providers,
            PlanningEngine planner,
            CostLedger ledger,
            MediaPostProcessors processors) {
        this(providers, planner, ledger, processors,
                DEFAULT_PROVIDER_TIMEOUT, DEFAULT_POLL_INTERVAL, createDefaultWorkspace(),
                new NoopPipelineExecutionTracker());
    }

    public DefaultMediaPipeline(
            ProviderRegistry providers,
            PlanningEngine planner,
            CostLedger ledger,
            MediaPostProcessors processors,
            Duration providerTimeout,
            Duration pollInterval,
            Path workDirectory) {
        this(providers, planner, ledger, processors, providerTimeout, pollInterval,
                workDirectory, new NoopPipelineExecutionTracker());
    }

    public DefaultMediaPipeline(
            ProviderRegistry providers,
            PlanningEngine planner,
            CostLedger ledger,
            MediaPostProcessors processors,
            Duration providerTimeout,
            Duration pollInterval,
            Path workDirectory,
            PipelineExecutionTracker executionTracker) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.planner = Objects.requireNonNull(planner, "planner");
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.processors = Objects.requireNonNull(processors, "processors");
        this.providerTimeout = Objects.requireNonNull(providerTimeout, "providerTimeout");
        this.pollInterval = Objects.requireNonNull(pollInterval, "pollInterval");
        this.workDirectory = Objects.requireNonNull(workDirectory, "workDirectory")
                .toAbsolutePath().normalize();
        this.executionTracker = Objects.requireNonNull(executionTracker, "executionTracker");
        if (providerTimeout.isNegative() || providerTimeout.isZero()) {
            throw new IllegalArgumentException("providerTimeout must be positive");
        }
        if (pollInterval.isNegative() || pollInterval.isZero()) {
            throw new IllegalArgumentException("pollInterval must be positive");
        }
        try {
            Files.createDirectories(this.workDirectory);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot create work directory " + workDirectory, exception);
        }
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
        Objects.requireNonNull(plan, "plan");
        String executionId = executionTracker.start(plan);
        boolean completed = false;
        try {
            PipelineResult result = switch (plan) {
                case VideoGenerationPlan video -> executeVideo(video);
                case AudioGenerationPlan audio -> executeAudio(audio);
                case ImageGenerationPlan image -> executeImage(image);
                case VectorGenerationPlan vector -> executeVector(vector);
            };
            ledger.record(new CostEntry(Instant.now(), plan.planId(), plan.providerId(),
                    plan.modelId(), plan.modality(), plan.cost()));
            completed = true;
            return result;
        } catch (RuntimeException exception) {
            executionTracker.fail(executionId, exception);
            throw exception;
        } finally {
            if (completed) {
                executionTracker.complete(executionId);
            }
        }
    }

    @Override
    public CostReport costReport() {
        return ledger.report();
    }

    public Path workDirectory() {
        return workDirectory;
    }

    public PipelineExecutionTracker executionTracker() {
        return executionTracker;
    }

    private PipelineResult executeVideo(VideoGenerationPlan plan) {
        VideoProvider provider = requireProvider(plan.providerId(), VideoProvider.class);
        List<String> taskIds = new ArrayList<>();
        List<MediaArtifact> segmentArtifacts = new ArrayList<>();
        GenerationUsage usage = GenerationUsage.empty();

        for (GenerationSegment segment : plan.segments()) {
            VideoGenerationRequest request = new VideoGenerationRequest(
                    plan.modelId(),
                    segment.prompt(),
                    plan.core().prompt().negativePrompt(),
                    segment.generatedDuration(),
                    plan.generatedFormat(),
                    segment.references(),
                    segment.providerParameters());
            GenerationTask task = provider.submit(request);
            taskIds.add(task.taskId());
            GenerationTask completed = task.status().terminal()
                    ? task
                    : provider.await(task.taskId(), providerTimeout, pollInterval);
            if (!completed.succeeded()) {
                throw new ProviderException(completed.failure().orElseGet(() ->
                        ProviderFailure.unknown("Video task " + completed.taskId()
                                + " ended in state " + completed.status())));
            }
            if (completed.artifacts().isEmpty()) {
                throw new ProviderException(ProviderFailure.unknown(
                        "Video task " + completed.taskId() + " returned no artifact"));
            }
            usage = usage.plus(completed.usage());
            MediaArtifact source = completed.artifacts().getFirst();
            List<PostProcessOperation> operations = segmentOperations(segment);
            if (operations.isEmpty()) {
                segmentArtifacts.add(source);
            } else {
                VideoPostProcessor processor = processors.video().orElseThrow(() ->
                        new MediaProcessingException(
                                "Video post-processing is required but no VideoPostProcessor is configured"));
                Path target = targetPath("video-segment-" + segment.index(), plan.targetFormat().container());
                segmentArtifacts.add(processor.process(source.location(), target, operations));
            }
        }

        MediaArtifact assembled = concatVideo(segmentArtifacts, plan);
        MediaArtifact result = assembled;
        List<PostProcessOperation> finalOperations = finalVideoOperations(plan);
        if (!finalOperations.isEmpty()) {
            VideoPostProcessor processor = processors.video().orElseThrow(() ->
                    new MediaProcessingException(
                            "Final video post-processing is required but no VideoPostProcessor is configured"));
            Path target = targetPath("video-final", plan.targetFormat().container());
            result = processor.process(assembled.location(), target, finalOperations);
        }
        result = withMetadata(result, Modality.VIDEO, plan.targetDuration(),
                plan.targetFormat().resolution());
        if (usage.generatedDuration().isZero()) {
            usage = usage.plus(GenerationUsage.video(plan.generatedDuration()));
        }
        return new PipelineResult(plan, List.of(result), List.of(), usage, taskIds);
    }

    private PipelineResult executeAudio(AudioGenerationPlan plan) {
        AudioProvider provider = requireProvider(plan.providerId(), AudioProvider.class);
        List<MediaArtifact> segmentArtifacts = new ArrayList<>();
        List<String> taskIds = new ArrayList<>();
        GenerationUsage usage = GenerationUsage.empty();

        for (GenerationSegment segment : plan.segments()) {
            AudioGenerationRequest request = new AudioGenerationRequest(
                    plan.modelId(),
                    segment.prompt(),
                    segment.generatedDuration(),
                    plan.generatedFormat(),
                    segment.references(),
                    segment.providerParameters());
            AudioGenerationResult generated = provider.generate(request);
            usage = usage.plus(generated.usage());
            addOptionalTaskId(taskIds, generated.metadata());
            List<PostProcessOperation> operations = segmentOperations(segment);
            if (operations.isEmpty()) {
                segmentArtifacts.add(generated.audio());
            } else {
                AudioPostProcessor processor = processors.audio().orElseThrow(() ->
                        new MediaProcessingException(
                                "Audio post-processing is required but no AudioPostProcessor is configured"));
                Path target = targetPath("audio-segment-" + segment.index(), plan.targetFormat().container());
                segmentArtifacts.add(processor.process(generated.audio().location(), target, operations));
            }
        }

        MediaArtifact assembled = concatAudio(segmentArtifacts, plan);
        MediaArtifact result = assembled;
        if (!plan.postProcessing().isEmpty()) {
            AudioPostProcessor processor = processors.audio().orElseThrow(() ->
                    new MediaProcessingException(
                            "Final audio post-processing is required but no AudioPostProcessor is configured"));
            Path target = targetPath("audio-final", plan.targetFormat().container());
            result = processor.process(assembled.location(), target, plan.postProcessing());
        }
        result = withMetadata(result, Modality.AUDIO, plan.targetDuration(), null);
        if (usage.generatedDuration().isZero()) {
            usage = usage.plus(GenerationUsage.audio(plan.generatedDuration(), 0));
        }
        return new PipelineResult(plan, List.of(result), List.of(), usage, taskIds);
    }

    private PipelineResult executeImage(ImageGenerationPlan plan) {
        ImageProvider provider = requireProvider(plan.providerId(), ImageProvider.class);
        List<MediaArtifact> images = new ArrayList<>();
        List<String> taskIds = new ArrayList<>();
        GenerationUsage usage = GenerationUsage.empty();

        for (int index = 0; index < plan.segments().size(); index++) {
            GenerationSegment segment = plan.segments().get(index);
            int batchSize = plan.batchSizes().get(index);
            ImageFormat format = new ImageFormat(
                    plan.generatedFormat().aspectRatio(),
                    plan.generatedFormat().resolution(),
                    batchSize,
                    plan.generatedFormat().container());
            ImageGenerationRequest request = new ImageGenerationRequest(
                    plan.modelId(),
                    segment.prompt(),
                    plan.core().prompt().negativePrompt(),
                    format,
                    segment.references(),
                    segment.providerParameters());
            ImageGenerationResult generated = provider.generate(request);
            usage = usage.plus(generated.usage());
            addOptionalTaskId(taskIds, generated.metadata());
            for (MediaArtifact image : generated.images()) {
                if (plan.postProcessing().isEmpty()) {
                    images.add(image);
                } else {
                    ImagePostProcessor processor = processors.image().orElseThrow(() ->
                            new MediaProcessingException(
                                    "Image post-processing is required but no ImagePostProcessor is configured"));
                    Path target = targetPath("image-" + images.size(), plan.targetFormat().container());
                    images.add(processor.process(image.location(), target, plan.postProcessing()));
                }
            }
        }

        List<MediaArtifact> normalized = images.stream()
                .map(image -> withMetadata(image, Modality.IMAGE, null,
                        plan.targetFormat().resolution()))
                .toList();
        if (usage.generatedImages() == 0) {
            usage = usage.plus(GenerationUsage.image(plan.targetFormat().count()));
        }
        return new PipelineResult(plan, normalized, List.of(), usage, taskIds);
    }

    private PipelineResult executeVector(VectorGenerationPlan plan) {
        EmbeddingProvider provider = requireProvider(plan.providerId(), EmbeddingProvider.class);
        List<EmbeddingVector> vectors = new ArrayList<>();
        List<String> taskIds = new ArrayList<>();
        GenerationUsage usage = GenerationUsage.empty();
        int offset = 0;

        for (int index = 0; index < plan.segments().size(); index++) {
            int batchSize = plan.batchSizes().get(index);
            int end = Math.min(plan.texts().size(), offset + batchSize);
            List<String> batch = plan.texts().subList(offset, end);
            EmbeddingRequest request = new EmbeddingRequest(
                    plan.modelId(),
                    batch,
                    plan.dimensions(),
                    plan.metric(),
                    plan.query(),
                    plan.segments().get(index).providerParameters());
            EmbeddingResult generated = provider.embed(request);
            vectors.addAll(generated.vectors());
            usage = usage.plus(generated.usage());
            addOptionalTaskId(taskIds, generated.metadata());
            offset = end;
        }
        if (vectors.size() != plan.texts().size()) {
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.INVALID_REQUEST, "vector-count-mismatch",
                    "Provider returned " + vectors.size() + " vectors for "
                            + plan.texts().size() + " texts"));
        }
        return new PipelineResult(plan, List.of(), vectors, usage, taskIds);
    }

    private MediaArtifact concatVideo(List<MediaArtifact> artifacts, VideoGenerationPlan plan) {
        if (artifacts.isEmpty()) {
            throw new MediaProcessingException("No video segments were generated");
        }
        if (artifacts.size() == 1) {
            return artifacts.getFirst();
        }
        VideoPostProcessor processor = processors.video().orElseThrow(() ->
                new MediaProcessingException(
                        "Video concatenation is required but no VideoPostProcessor is configured"));
        Path target = targetPath("video-concat", plan.targetFormat().container());
        Duration crossfade = plan.postProcessing().stream()
                .filter(PostProcessOperation.Crossfade.class::isInstance)
                .map(PostProcessOperation.Crossfade.class::cast)
                .map(PostProcessOperation.Crossfade::duration)
                .findFirst()
                .orElse(Duration.ZERO);
        return processor.concat(
                artifacts.stream().map(MediaArtifact::location).toList(), target, crossfade);
    }

    private static List<PostProcessOperation> finalVideoOperations(VideoGenerationPlan plan) {
        return plan.postProcessing().stream()
                .filter(operation -> !(operation instanceof PostProcessOperation.Crossfade))
                .toList();
    }

    private MediaArtifact concatAudio(List<MediaArtifact> artifacts, AudioGenerationPlan plan) {
        if (artifacts.isEmpty()) {
            throw new MediaProcessingException("No audio segments were generated");
        }
        if (artifacts.size() == 1) {
            return artifacts.getFirst();
        }
        AudioPostProcessor processor = processors.audio().orElseThrow(() ->
                new MediaProcessingException(
                        "Audio concatenation is required but no AudioPostProcessor is configured"));
        Path target = targetPath("audio-concat", plan.targetFormat().container());
        return processor.concat(artifacts.stream().map(MediaArtifact::location).toList(), target);
    }

    private static List<PostProcessOperation> segmentOperations(GenerationSegment segment) {
        List<PostProcessOperation> operations = new ArrayList<>();
        if (segment.needsRetiming()) {
            operations.add(new PostProcessOperation.Retime(segment.stretchFactor()));
        }
        if (segment.needsRetiming()
                || !segment.generatedDuration().equals(segment.requestedDuration())) {
            operations.add(new PostProcessOperation.Trim(
                    Duration.ZERO, segment.requestedDuration()));
        }
        return List.copyOf(operations);
    }

    private Path targetPath(String prefix, String container) {
        String extension = extension(container);
        Path target = workDirectory.resolve(prefix + "-"
                + UUID.randomUUID().toString().substring(0, 12) + "." + extension);
        try {
            Files.createDirectories(target.getParent());
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot create output directory " + workDirectory, exception);
        }
        return target;
    }

    private <T extends MediaProvider> T requireProvider(String providerId, Class<T> type) {
        MediaProvider provider = providers.findProvider(providerId).orElseThrow(() ->
                new PlanningException("Provider is not registered: " + providerId));
        if (!type.isInstance(provider)) {
            throw new PlanningException("Provider " + providerId + " does not implement "
                    + type.getSimpleName());
        }
        return type.cast(provider);
    }

    private static MediaArtifact withMetadata(
            MediaArtifact artifact, Modality modality, Duration duration, Resolution resolution) {
        Map<String, String> attributes = new java.util.LinkedHashMap<>(artifact.attributes());
        if (artifact.isLocalFile()) {
            String checksum = ArtifactIntegrity.sha256(artifact.localPath());
            if (!checksum.isBlank()) {
                attributes.put(ArtifactIntegrity.SHA_256_ATTRIBUTE, checksum);
            }
        }
        return new MediaArtifact(
                artifact.location(),
                modality,
                artifact.mimeType(),
                duration == null ? artifact.duration() : Optional.of(duration),
                resolution == null ? artifact.resolution() : Optional.of(resolution),
                artifact.sizeBytes(),
                attributes);
    }

    private static void addOptionalTaskId(List<String> taskIds, java.util.Map<String, String> metadata) {
        for (String key : List.of("taskId", "task_id", "id", "requestId", "request_id")) {
            String value = metadata.get(key);
            if (value != null && !value.isBlank()) {
                taskIds.add(value);
                return;
            }
        }
    }

    private static String extension(String container) {
        if (container == null || container.isBlank()) {
            return "bin";
        }
        return switch (container.toLowerCase(Locale.ROOT)) {
            case "mp4", "m4v" -> "mp4";
            case "mov" -> "mov";
            case "wav" -> "wav";
            case "mp3" -> "mp3";
            case "m4a" -> "m4a";
            case "flac" -> "flac";
            case "ogg" -> "ogg";
            case "png" -> "png";
            case "jpg", "jpeg" -> "jpg";
            case "webp" -> "webp";
            default -> container.replaceAll("[^A-Za-z0-9]", "");
        };
    }

    private static Path createDefaultWorkspace() {
        try {
            return Files.createTempDirectory("cuckoo4j-");
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot create cuckoo4j workspace", exception);
        }
    }
}