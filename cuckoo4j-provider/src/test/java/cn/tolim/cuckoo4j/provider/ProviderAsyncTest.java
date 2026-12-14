package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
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
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.config;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.json;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.models;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.streaming;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Asynchronous image and speech tests against a loopback {@link HttpServer}.
 */
class ProviderAsyncTest {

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
    void asyncImageSubmitPollAndDownloadUsesEndpointTemplates(@TempDir Path directory)
            throws IOException {
        AtomicReference<String> submitBody = new AtomicReference<>();
        AtomicInteger polls = new AtomicInteger();
        byte[] asyncBytes = "async-image".getBytes(StandardCharsets.UTF_8);

        server.createContext("/async/images", exchange -> {
            submitBody.set(ProviderTestSupport.readBody(exchange));
            json(exchange, 200, "{\"job\":{\"id\":\"img-1\"}}");
        });
        server.createContext("/async/images/img-1", exchange -> {
            if (polls.incrementAndGet() == 1) {
                json(exchange, 200, "{\"state\":\"pending\"}");
                return;
            }
            json(exchange, 200, "{\"state\":\"DONE\",\"artifact\":{\"url\":\"http://127.0.0.1:"
                    + server.getAddress().getPort() + "/files/async.png\"}}");
        });
        server.createContext("/files/async.png", exchange ->
                streaming(exchange, 200, "image/png", asyncBytes));

        EndpointPaths paths = EndpointPaths.builder()
                .asyncImageSubmitPath("/async/images")
                .asyncImageFetchPathTemplate("/async/images/{taskId}")
                .build();
        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .taskIdPointer("/job/id")
                .statusPointer("/state")
                .resultUrlPointer("/artifact/url")
                .successStatuses(Set.of("DONE"))
                .failureStatuses(Set.of("FAILED"))
                .pollInterval(Duration.ofMillis(10))
                .timeout(Duration.ofSeconds(5))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .endpointPaths(paths)
                        .asyncImage(spec)
                        .build());

        ImageGenerationResult result = provider.generate(new ImageGenerationRequest(
                "image-test", "async fox", "", ImageFormat.square1024(1), List.of(), Map.of()));

        var submitted = JsonSupport.parse(submitBody.get());
        assertEquals("image-test", submitted.path("model").asText());
        assertEquals("async fox", submitted.path("prompt").asText());
        assertEquals("1024x1024", submitted.path("size").asText());
        assertEquals(1, submitted.path("n").asInt());
        assertEquals("b64_json", submitted.path("response_format").asText());
        assertEquals(1, result.images().size());
        MediaArtifact artifact = result.images().get(0);
        assertEquals("async-image", Files.readString(artifact.localPath(),
                StandardCharsets.UTF_8));
        assertEquals(new Resolution(1024, 1024), artifact.resolution().orElseThrow());
        assertEquals("img-1", result.metadata().get("taskId"));
        assertEquals(1, result.usage().generatedImages());
        assertEquals(2, polls.get());
        assertEquals(ArtifactFiles.sha256Hex(artifact.localPath()),
                artifact.attributes().get(ArtifactFiles.SHA256_ATTRIBUTE));
    }

    @Test
    void asyncTtsUsesSpecPathsAndDecodesBase64Result(@TempDir Path directory) throws IOException {
        byte[] audioBytes = "async-audio".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> submitBody = new AtomicReference<>();
        AtomicInteger syncCalls = new AtomicInteger();

        server.createContext("/audio/speech", exchange -> {
            syncCalls.incrementAndGet();
            json(exchange, 200, "{}");
        });
        server.createContext("/async/speech", exchange -> {
            submitBody.set(ProviderTestSupport.readBody(exchange));
            json(exchange, 200, "{\"taskId\":\"tts-1\"}");
        });
        server.createContext("/async/speech/tts-1", exchange ->
                json(exchange, 200, "{\"status\":\"completed\",\"result\":{\"audio\":\""
                        + Base64.getEncoder().encodeToString(audioBytes) + "\"}}"));

        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .submitPath("/async/speech")
                .fetchPathTemplate("/async/speech/{taskId}")
                .taskIdPointer("/taskId")
                .statusPointer("/status")
                .resultBase64Pointer("/result/audio")
                .successStatuses(Set.of("completed"))
                .failureStatuses(Set.of("failed"))
                .pollInterval(Duration.ofMillis(5))
                .timeout(Duration.ofSeconds(5))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .asyncAudio(spec)
                        .build());

        AudioGenerationResult result = provider.generate(new AudioGenerationRequest(
                "audio-test", "hello async", Duration.ofSeconds(3),
                new AudioFormat("mp3", 24_000, 1, "nova", "", 1.0), List.of(), Map.of()));

        var submitted = JsonSupport.parse(submitBody.get());
        assertEquals("audio-test", submitted.path("model").asText());
        assertEquals("hello async", submitted.path("input").asText());
        assertEquals("nova", submitted.path("voice").asText());
        assertEquals("mp3", submitted.path("response_format").asText());
        assertEquals(0, syncCalls.get());
        MediaArtifact artifact = result.audio();
        assertEquals("async-audio", Files.readString(artifact.localPath(),
                StandardCharsets.UTF_8));
        assertEquals("audio/mpeg", artifact.mimeType());
        assertEquals(Duration.ofSeconds(3), result.usage().generatedDuration());
        assertEquals("tts-1", result.metadata().get("taskId"));
        assertEquals("nova", result.metadata().get("voice"));
        assertEquals(ArtifactFiles.sha256Hex(artifact.localPath()),
                artifact.attributes().get(ArtifactFiles.SHA256_ATTRIBUTE));
    }

    @Test
    void generateAsyncImageReturnsImmediatelyAndCompletesInTheBackground(@TempDir Path directory)
            throws Exception {
        byte[] asyncBytes = "async-image-future".getBytes(StandardCharsets.UTF_8);
        AtomicInteger polls = new AtomicInteger();
        server.createContext("/async/images", exchange -> {
            ProviderTestSupport.readBody(exchange);
            json(exchange, 200, "{\"id\":\"img-future\"}");
        });
        server.createContext("/async/images/img-future", exchange -> {
            if (polls.incrementAndGet() == 1) {
                json(exchange, 200, "{\"status\":\"pending\"}");
                return;
            }
            json(exchange, 200, "{\"status\":\"done\",\"result\":{\"url\":\"http://127.0.0.1:"
                    + server.getAddress().getPort() + "/files/future.png\"}}");
        });
        server.createContext("/files/future.png", exchange ->
                streaming(exchange, 200, "image/png", asyncBytes));

        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .resultUrlPointer("/result/url")
                .successStatuses(Set.of("done"))
                .failureStatuses(Set.of("failed"))
                .pollInterval(Duration.ofMillis(40))
                .timeout(Duration.ofSeconds(5))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .asyncImage(spec)
                        .endpointPaths(EndpointPaths.builder()
                                .asyncImageSubmitPath("/async/images")
                                .asyncImageFetchPathTemplate("/async/images/{taskId}")
                                .build())
                        .build());

        var future = provider.generateAsync(new ImageGenerationRequest(
                "image-test", "future fox", "", ImageFormat.square1024(1), List.of(), Map.of()));

        org.junit.jupiter.api.Assertions.assertFalse(future.isDone());
        ImageGenerationResult result = future.get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(1, result.images().size());
        assertEquals("async-image-future", Files.readString(
                result.images().get(0).localPath(), StandardCharsets.UTF_8));
    }

    @Test
    void generateAsyncTtsReturnsImmediatelyAndCompletesInTheBackground(@TempDir Path directory)
            throws Exception {
        byte[] audioBytes = "async-audio-future".getBytes(StandardCharsets.UTF_8);
        AtomicInteger polls = new AtomicInteger();
        server.createContext("/async/speech", exchange -> {
            ProviderTestSupport.readBody(exchange);
            json(exchange, 200, "{\"taskId\":\"tts-future\"}");
        });
        server.createContext("/async/speech/tts-future", exchange -> {
            if (polls.incrementAndGet() == 1) {
                json(exchange, 200, "{\"status\":\"pending\"}");
                return;
            }
            json(exchange, 200, "{\"status\":\"completed\",\"audio\":\""
                    + Base64.getEncoder().encodeToString(audioBytes) + "\"}");
        });

        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .submitPath("/async/speech")
                .fetchPathTemplate("/async/speech/{taskId}")
                .taskIdPointer("/taskId")
                .statusPointer("/status")
                .resultBase64Pointer("/audio")
                .successStatuses(Set.of("completed"))
                .failureStatuses(Set.of("failed"))
                .pollInterval(Duration.ofMillis(40))
                .timeout(Duration.ofSeconds(5))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .asyncAudio(spec)
                        .build());

        var future = provider.generateAsync(new AudioGenerationRequest(
                "audio-test", "future speech", Duration.ofSeconds(2),
                new AudioFormat("mp3", 24_000, 1, "nova", "", 1.0), List.of(), Map.of()));

        org.junit.jupiter.api.Assertions.assertFalse(future.isDone());
        AudioGenerationResult result = future.get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals("async-audio-future", Files.readString(
                result.audio().localPath(), StandardCharsets.UTF_8));
    }

    @Test
    void defaultAsyncExecutionUsesSharedDaemonVirtualThreads(@TempDir Path directory)
            throws Exception {
        AtomicReference<Thread> worker = new AtomicReference<>();
        String encoded = Base64.getEncoder().encodeToString(
                "virtual-image".getBytes(StandardCharsets.UTF_8));
        server.createContext("/v1/images/generations", exchange -> {
            ProviderTestSupport.readBody(exchange);
            json(exchange, 200, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                OpenAiCompatibleConfig.builder()
                        .secretProvider(name -> {
                            worker.compareAndSet(null, Thread.currentThread());
                            return ProviderTestSupport.API_KEY;
                        })
                        .secretName("gateway-key")
                        .providerId(ProviderTestSupport.PROVIDER_ID)
                        .displayName(ProviderTestSupport.DISPLAY_NAME)
                        .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1")
                        .outputDirectory(directory)
                        .models(models(ProviderTestSupport.PROVIDER_ID))
                        .build());

        ImageGenerationResult result = provider.generateAsync(new ImageGenerationRequest(
                "image-test", "virtual fox", "", ImageFormat.square1024(1), List.of(), Map.of()))
                .get(5, java.util.concurrent.TimeUnit.SECONDS);

        assertEquals(1, result.images().size());
        Thread executorThread = worker.get();
        assertNotNull(executorThread);
        assertTrue(executorThread.isVirtual());
        assertTrue(executorThread.isDaemon());
        assertTrue(executorThread.getName().startsWith("cuckoo4j-async-"));
        assertNotSame(Thread.currentThread(), executorThread);
    }

    @Test
    void asyncFailureVocabularyIsMapped(@TempDir Path directory) throws IOException {
        server.createContext("/async/images", exchange ->
                json(exchange, 200, "{\"id\":\"img-bad\"}"));
        server.createContext("/async/images/img-bad", exchange -> json(exchange, 200, """
                {"status":"FAILED",
                 "error":{"code":"content_policy_violation",
                          "message":"Request blocked by moderation"}}
                """));

        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .resultUrlPointer("/result/url")
                .successStatuses(Set.of("done"))
                .failureStatuses(Set.of("failed"))
                .pollInterval(Duration.ofMillis(5))
                .timeout(Duration.ofSeconds(2))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .asyncImage(spec)
                        .endpointPaths(EndpointPaths.builder()
                                .asyncImageSubmitPath("/async/images")
                                .asyncImageFetchPathTemplate("/async/images/{taskId}")
                                .build())
                        .build());

        ProviderException exception = assertThrowsProviderException(provider);
        assertEquals(ProviderFailure.Category.CONTENT_POLICY,
                exception.failure().category());
        assertEquals("content_policy_violation", exception.failure().code());
        assertEquals("img-bad", exception.failure().details().get("taskId"));
    }

    @Test
    void asyncPollingTimesOutWithTheConfiguredTimeout(@TempDir Path directory) throws IOException {
        server.createContext("/async/images", exchange ->
                json(exchange, 200, "{\"id\":\"img-slow\"}"));
        server.createContext("/async/images/img-slow", exchange ->
                json(exchange, 200, "{\"status\":\"pending\"}"));

        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .resultUrlPointer("/result/url")
                .successStatuses(Set.of("done"))
                .failureStatuses(Set.of("failed"))
                .pollInterval(Duration.ofMillis(5))
                .timeout(Duration.ofMillis(40))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), "", directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .asyncImage(spec)
                        .endpointPaths(EndpointPaths.builder()
                                .asyncImageSubmitPath("/async/images")
                                .asyncImageFetchPathTemplate("/async/images/{taskId}")
                                .build())
                        .build());

        ProviderException exception = assertThrowsProviderException(provider);
        assertEquals(ProviderFailure.Category.TIMEOUT, exception.failure().category());
        assertEquals("async-timeout", exception.failure().code());
        assertTrue(exception.failure().message().contains("img-slow"));
    }

    private static ProviderException assertThrowsProviderException(
            OpenAiCompatibleProvider provider) {
        return org.junit.jupiter.api.Assertions.assertThrows(ProviderException.class,
                () -> provider.generate(new ImageGenerationRequest(
                        "image-test", "prompt", "", ImageFormat.square1024(1),
                        List.of(), Map.of())));
    }
}
