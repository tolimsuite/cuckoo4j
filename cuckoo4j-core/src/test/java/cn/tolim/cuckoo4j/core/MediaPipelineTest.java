package cn.tolim.cuckoo4j.core;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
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
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.media.VideoPostProcessor;
import cn.tolim.cuckoo4j.contract.plan.AudioGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.ImageGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.contract.plan.VectorGenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.VideoGenerationPlan;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.provider.AudioProvider;
import cn.tolim.cuckoo4j.contract.provider.EmbeddingProvider;
import cn.tolim.cuckoo4j.contract.provider.ImageProvider;
import cn.tolim.cuckoo4j.contract.provider.VideoProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaPipelineTest {

    @TempDir
    Path temp;

    @Test
    void executesExactVideoAndRecordsCost() {
        ModelCapabilities model = TestModels.video("fake", "video-15", 15, false);
        FakeVideoProvider provider = new FakeVideoProvider(temp.resolve("provider"), model);
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .workDirectory(temp.resolve("work"))
                .build();
        VideoIntent intent = VideoIntent.of("A calm mountain lake", 10,
                VideoFormat.widescreen720p(false));

        PipelineResult result = cuckoo.execute(intent);

        assertInstanceOf(VideoGenerationPlan.class, result.plan());
        assertEquals(1, result.artifacts().size());
        assertEquals(Duration.ofSeconds(10), result.artifacts().getFirst().duration().orElseThrow());
        assertTrue(result.artifacts().getFirst().attributes()
                .getOrDefault("cuckoo4j.sha256", "").matches("[0-9a-f]{64}"));
        assertEquals(1, result.providerTaskIds().size());
        assertEquals(1, cuckoo.costReport().entries());
        assertEquals("USD", cuckoo.costReport().total("USD").currency());
        assertTrue(Files.isDirectory(cuckoo.workDirectory()));
        assertEquals(Duration.ofSeconds(10), provider.requests.getFirst().duration());
    }

    @Test
    void stretchedVideoAppliesRetimeTrimAndFinalPostProcessing() {
        ModelCapabilities model = TestModels.video("fake", "video-15", 15, false);
        FakeVideoProvider provider = new FakeVideoProvider(temp.resolve("provider"), model);
        RecordingVideoProcessor processor = new RecordingVideoProcessor();
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .videoPostProcessor(processor)
                .workDirectory(temp.resolve("work"))
                .build();
        VideoIntent intent = VideoIntent.of("A starship bridge under attack", 30,
                VideoFormat.widescreen720p(false));

        PipelineResult result = cuckoo.execute(intent);

        assertEquals(Duration.ofSeconds(15), provider.requests.getFirst().duration());
        assertEquals(2, processor.processCalls.size());
        List<PostProcessOperation> segmentOperations = processor.processCalls.getFirst();
        assertTrue(segmentOperations.stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.Retime retime
                        && Math.abs(retime.factor() - 2.0) < 1e-9));
        assertTrue(segmentOperations.stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.Trim));
        assertTrue(processor.processCalls.getLast().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.Trim));
        assertEquals(Duration.ofSeconds(30), result.artifacts().getFirst().duration().orElseThrow());
    }

    @Test
    void multiSegmentVideoConcatsGeneratedClips() {
        ModelCapabilities model = TestModels.video("fake", "video-15", 15, false);
        FakeVideoProvider provider = new FakeVideoProvider(temp.resolve("provider"), model);
        RecordingVideoProcessor processor = new RecordingVideoProcessor();
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .videoPostProcessor(processor)
                .workDirectory(temp.resolve("work"))
                .build();
        VideoIntent intent = VideoIntent.of("A runner crosses a rainy city", 40,
                VideoFormat.widescreen720p(false));

        PipelineResult result = cuckoo.execute(intent);

        assertEquals(2, provider.requests.size());
        assertEquals(1, processor.concatCalls.size());
        assertEquals(2, processor.concatCalls.getFirst().size());
        assertEquals(Duration.ofSeconds(40), result.artifacts().getFirst().duration().orElseThrow());
    }

    @Test
    void imageBatchesAreMerged() {
        ModelCapabilities model = TestModels.image("fake", "image");
        FakeImageProvider provider = new FakeImageProvider(temp.resolve("provider"), model);
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .workDirectory(temp.resolve("work"))
                .build();
        ImageIntent intent = ImageIntent.of("A poster of a silver city", ImageFormat.square1024(5));

        PipelineResult result = cuckoo.execute(intent);

        assertInstanceOf(ImageGenerationPlan.class, result.plan());
        assertEquals(3, provider.requests.size());
        assertEquals(List.of(2, 2, 1), provider.requests.stream()
                .map(request -> request.format().count()).toList());
        assertEquals(5, result.artifacts().size());
        assertEquals(5, result.usage().generatedImages());
    }

    @Test
    void audioExecutesSynchronously() {
        ModelCapabilities model = TestModels.audio("fake", "audio-30", 30);
        FakeAudioProvider provider = new FakeAudioProvider(temp.resolve("provider"), model);
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .workDirectory(temp.resolve("work"))
                .build();
        AudioIntent intent = AudioIntent.of("A short calm narration.", 10, AudioFormat.wav(24_000));

        PipelineResult result = cuckoo.execute(intent);

        assertInstanceOf(AudioGenerationPlan.class, result.plan());
        assertEquals(1, provider.requests.size());
        assertEquals(Duration.ofSeconds(10), result.artifacts().getFirst().duration().orElseThrow());
    }

    @Test
    void embeddingsAreMergedInOrderAcrossBatches() {
        ModelCapabilities model = TestModels.vector("fake", "vector");
        FakeEmbeddingProvider provider = new FakeEmbeddingProvider(model);
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .workDirectory(temp.resolve("work"))
                .build();
        VectorIntent intent = new VectorIntent(RequestContext.of(""),
                List.of("one", "two", "three", "four", "five"),
                256, DistanceMetric.COSINE, true);

        PipelineResult result = cuckoo.execute(intent);

        assertInstanceOf(VectorGenerationPlan.class, result.plan());
        assertEquals(3, provider.requests.size());
        assertEquals(5, result.vectors().size());
        assertEquals(List.of("one", "two"), provider.requests.getFirst().texts());
        assertEquals(List.of("five"), provider.requests.getLast().texts());
        assertEquals("five", result.vectors().getLast().text());
        assertEquals(256, result.vectors().getLast().values().length);
    }

    @Test
    void facadeAssessAndPlanAgree() {
        ModelCapabilities model = TestModels.video("fake", "video-15", 15, false);
        FakeVideoProvider provider = new FakeVideoProvider(temp.resolve("provider"), model);
        Cuckoo4j cuckoo = Cuckoo4j.builder()
                .provider(provider)
                .workDirectory(temp.resolve("work"))
                .build();
        VideoIntent intent = VideoIntent.of("A city at night", 30,
                VideoFormat.widescreen720p(false));

        assertTrue(cuckoo.assess(intent).feasible());
        GenerationPlan plan = cuckoo.plan(intent);
        assertEquals("fake", plan.providerId());
    }

    private static final class FakeVideoProvider implements VideoProvider {

        private final Path directory;
        private final ModelCapabilities model;
        private final AtomicInteger counter = new AtomicInteger();
        private final List<VideoGenerationRequest> requests = new ArrayList<>();

        private FakeVideoProvider(Path directory, ModelCapabilities model) {
            this.directory = directory;
            this.model = model;
        }

        @Override
        public String providerId() {
            return "fake";
        }

        @Override
        public String displayName() {
            return "Fake Video";
        }

        @Override
        public List<ModelCapabilities> capabilities() {
            return List.of(model);
        }

        @Override
        public GenerationTask submit(VideoGenerationRequest request) {
            requests.add(request);
            String taskId = "video-task-" + counter.incrementAndGet();
            Path file = write(directory, taskId + ".mp4", "fake-video-" + taskId);
            MediaArtifact artifact = MediaArtifact.video(file.toUri(), request.duration(),
                    request.format().resolution(), size(file));
            return GenerationTask.succeeded(taskId, providerId(), request.modelId(),
                    Modality.VIDEO, List.of(artifact),
                    GenerationUsage.video(request.duration()), Map.of("taskId", taskId));
        }

        @Override
        public GenerationTask fetch(String taskId) {
            throw new UnsupportedOperationException("submit returns terminal tasks in this fake");
        }
    }

    private static final class FakeImageProvider implements ImageProvider {

        private final Path directory;
        private final ModelCapabilities model;
        private final List<ImageGenerationRequest> requests = new ArrayList<>();

        private FakeImageProvider(Path directory, ModelCapabilities model) {
            this.directory = directory;
            this.model = model;
        }

        @Override
        public String providerId() {
            return "fake";
        }

        @Override
        public String displayName() {
            return "Fake Image";
        }

        @Override
        public List<ModelCapabilities> capabilities() {
            return List.of(model);
        }

        @Override
        public ImageGenerationResult generate(ImageGenerationRequest request) {
            requests.add(request);
            List<MediaArtifact> images = new ArrayList<>();
            for (int index = 0; index < request.format().count(); index++) {
                Path file = write(directory, "image-" + requests.size() + "-" + index + ".png", "fake-png");
                images.add(MediaArtifact.image(file.toUri(), request.format().resolution(),
                        "image/png", size(file)));
            }
            return new ImageGenerationResult(images, GenerationUsage.image(images.size()), Map.of());
        }
    }

    private static final class FakeAudioProvider implements AudioProvider {

        private final Path directory;
        private final ModelCapabilities model;
        private final List<AudioGenerationRequest> requests = new ArrayList<>();

        private FakeAudioProvider(Path directory, ModelCapabilities model) {
            this.directory = directory;
            this.model = model;
        }

        @Override
        public String providerId() {
            return "fake";
        }

        @Override
        public String displayName() {
            return "Fake Audio";
        }

        @Override
        public List<ModelCapabilities> capabilities() {
            return List.of(model);
        }

        @Override
        public AudioGenerationResult generate(AudioGenerationRequest request) {
            requests.add(request);
            Path file = write(directory, "audio-" + requests.size() + ".wav", "fake-wav");
            MediaArtifact artifact = MediaArtifact.audio(file.toUri(), request.targetDuration(),
                    "audio/wav", size(file));
            return new AudioGenerationResult(artifact,
                    GenerationUsage.audio(request.targetDuration(), request.text().length()), Map.of());
        }
    }

    private static final class FakeEmbeddingProvider implements EmbeddingProvider {

        private final ModelCapabilities model;
        private final List<EmbeddingRequest> requests = new ArrayList<>();

        private FakeEmbeddingProvider(ModelCapabilities model) {
            this.model = model;
        }

        @Override
        public String providerId() {
            return "fake";
        }

        @Override
        public String displayName() {
            return "Fake Embedding";
        }

        @Override
        public List<ModelCapabilities> capabilities() {
            return List.of(model);
        }

        @Override
        public EmbeddingResult embed(EmbeddingRequest request) {
            requests.add(request);
            List<EmbeddingVector> vectors = new ArrayList<>();
            for (String text : request.texts()) {
                float[] values = new float[request.dimensions()];
                for (int index = 0; index < values.length; index++) {
                    values[index] = text.length() + index / 1000.0f;
                }
                vectors.add(new EmbeddingVector(text, values));
            }
            return new EmbeddingResult(vectors,
                    GenerationUsage.embedding(request.texts().size() * 3), Map.of());
        }
    }

    private static final class RecordingVideoProcessor implements VideoPostProcessor {

        private final List<List<PostProcessOperation>> processCalls = new ArrayList<>();
        private final List<List<URI>> concatCalls = new ArrayList<>();

        @Override
        public MediaArtifact process(URI source, Path target, List<PostProcessOperation> operations) {
            processCalls.add(List.copyOf(operations));
            writeFile(target, "processed-video");
            return artifact(target);
        }

        @Override
        public MediaArtifact concat(List<URI> sources, Path target) {
            concatCalls.add(List.copyOf(sources));
            writeFile(target, "concatenated-video");
            return artifact(target);
        }

        private static MediaArtifact artifact(Path target) {
            return new MediaArtifact(target.toAbsolutePath().toUri(), Modality.VIDEO, "video/mp4",
                    java.util.Optional.empty(), java.util.Optional.empty(), size(target), Map.of());
        }
    }

    private static Path write(Path directory, String name, String content) {
        try {
            Files.createDirectories(directory);
            Path file = directory.resolve(name);
            Files.writeString(file, content);
            return file;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void writeFile(Path target, String content) {
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Files.writeString(target, content);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException exception) {
            return 0L;
        }
    }
}