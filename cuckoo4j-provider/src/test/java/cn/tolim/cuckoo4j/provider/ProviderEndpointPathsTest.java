package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingRequest;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingResult;
import cn.tolim.cuckoo4j.contract.generation.GenerationTask;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.API_KEY;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.config;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.json;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.models;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.streaming;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that every configured {@link EndpointPaths} entry is honored, including task templates.
 */
class ProviderEndpointPathsTest {

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void customPathsAreUsedForEveryModality(@TempDir Path outputDirectory) throws IOException {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> submitBody = new AtomicReference<>();
        AtomicReference<String> imageBody = new AtomicReference<>();
        AtomicReference<String> speechBody = new AtomicReference<>();
        AtomicReference<String> embeddingBody = new AtomicReference<>();

        server.createContext("/custom/jobs", exchange -> {
            submitBody.set(ProviderTestSupport.readBody(exchange));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            json(exchange, 200, "{\"id\":\"vid-9\",\"status\":\"queued\"}");
        });
        server.createContext("/custom/jobs/vid-9", exchange ->
                json(exchange, 200, """
                        {"id":"vid-9","status":"completed","model":"video-test",
                         "seconds":"4","size":"854x480"}
                        """));
        server.createContext("/custom/media/vid-9", exchange ->
                streaming(exchange, 200, "video/mp4",
                        "custom-video".getBytes(StandardCharsets.UTF_8)));
        server.createContext("/custom/pictures", exchange -> {
            imageBody.set(ProviderTestSupport.readBody(exchange));
            String encoded = Base64.getEncoder().encodeToString(
                    "custom-image".getBytes(StandardCharsets.UTF_8));
            json(exchange, 200, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });
        server.createContext("/custom/voices", exchange -> {
            speechBody.set(ProviderTestSupport.readBody(exchange));
            streaming(exchange, 200, "audio/mpeg",
                    "custom-audio".getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/custom/vectors", exchange -> {
            embeddingBody.set(ProviderTestSupport.readBody(exchange));
            json(exchange, 200, "{\"data\":[{\"index\":0,\"embedding\":[0.5]}],"
                    + "\"usage\":{\"input_tokens\":2}}");
        });

        EndpointPaths paths = EndpointPaths.builder()
                .videoSubmitPath("/custom/jobs")
                .videoFetchPathTemplate("/custom/jobs/{taskId}")
                .videoContentPathTemplate("/custom/media/{taskId}")
                .imageGenerationPath("/custom/pictures")
                .audioSpeechPath("/custom/voices")
                .embeddingsPath("/custom/vectors")
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", outputDirectory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .endpointPaths(paths)
                        .build());

        GenerationTask submitted = provider.submit(new VideoGenerationRequest(
                "video-test", "custom video prompt", "", Duration.ofSeconds(4),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, new Resolution(854, 480), 24, false),
                List.of(), Map.of()));
        GenerationTask completed = provider.fetch(submitted.taskId());

        ImageGenerationResult image = provider.generate(new ImageGenerationRequest(
                "image-test", "custom image prompt", "", ImageFormat.square1024(1),
                List.of(), Map.of()));
        AudioGenerationResult audio = provider.generate(new AudioGenerationRequest(
                "audio-test", "hello", Duration.ofSeconds(2),
                new AudioFormat("mp3", 24_000, 1, "nova", "", 1.0), List.of(), Map.of()));
        EmbeddingResult embedding = provider.embed(new EmbeddingRequest(
                "embed-test", List.of("text"), 1, DistanceMetric.COSINE, false, Map.of()));

        assertEquals("vid-9", submitted.taskId());
        assertEquals(GenerationTask.Status.SUCCEEDED, completed.status());
        assertEquals("custom-video", Files.readString(
                completed.artifacts().get(0).localPath(), StandardCharsets.UTF_8));
        assertTrue(submitBody.get().contains("\"prompt\":\"custom video prompt\""));
        assertEquals("custom-image", Files.readString(image.images().get(0).localPath(),
                StandardCharsets.UTF_8));
        assertEquals("custom image prompt", JsonSupport.parse(imageBody.get())
                .path("prompt").asText());
        assertEquals("custom-audio", Files.readString(audio.audio().localPath(),
                StandardCharsets.UTF_8));
        assertEquals("nova", JsonSupport.parse(speechBody.get()).path("voice").asText());
        assertEquals(1, embedding.vectors().size());
        assertEquals("embed-test", JsonSupport.parse(embeddingBody.get()).path("model").asText());
        assertEquals("Bearer " + API_KEY, authorization.get());
    }
}