package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.ReferenceLimit;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VectorCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingRequest;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingVector;
import cn.tolim.cuckoo4j.contract.generation.GenerationTask;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.provider.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Loopback HTTP tests for {@link OpenAiCompatibleProvider}. The server is a plain JDK
 * {@link HttpServer}; no external network is contacted. Every advertised model is a local test
 * fixture supplied by the developer through {@link OpenAiCompatibleConfig#models()}.
 */
class OpenAiCompatibleProviderTest {

    private static final String API_KEY = "test-key-123";
    private static final String PROVIDER_ID = OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID;
    private static final String DISPLAY_NAME = "Test Gateway";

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
    void videoSubmitUsesRequestModelDurationSizeAndProviderOptions(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> submitBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();

        server.createContext("/v1/videos/video_1/content", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] content = "fake-mp4-content".getBytes(StandardCharsets.UTF_8);
            streaming(exchange, 200, "video/mp4", content);
        });
        server.createContext("/v1/videos/video_1", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            json(exchange, 200, """
                    {"id":"video_1","object":"video","status":"completed","model":"video-test",
                     "seconds":"7","size":"854x480"}
                    """);
        });
        server.createContext("/v1/videos", exchange -> {
            submitBody.set(readBody(exchange));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            json(exchange, 200, """
                    {"id":"video_1","object":"video","status":"queued","model":"video-test"}
                    """);
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        VideoGenerationRequest request = new VideoGenerationRequest(
                "video-test", "a cat walking", "",
                Duration.ofSeconds(7),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, new Resolution(854, 480), 24, false),
                List.of(), Map.of(
                        "camera", "locked",
                        "seconds", "99",
                        "model", "evil-model"));

        GenerationTask submitted = provider.submit(request);
        assertEquals(GenerationTask.Status.PENDING, submitted.status());
        assertEquals("video_1", submitted.taskId());
        assertEquals(PROVIDER_ID, submitted.providerId());
        assertEquals("video-test", submitted.modelId());
        assertEquals(Modality.VIDEO, submitted.modality());

        JsonNode body = JsonSupport.parse(submitBody.get());
        assertEquals("video-test", body.path("model").asText());
        assertEquals("a cat walking", body.path("prompt").asText());
        assertEquals("7", body.path("seconds").asText());
        assertEquals("854x480", body.path("size").asText());
        assertEquals("locked", body.path("camera").asText());

        GenerationTask completed = provider.fetch("video_1");
        assertEquals(GenerationTask.Status.SUCCEEDED, completed.status());
        assertEquals(1, completed.artifacts().size());
        MediaArtifact artifact = completed.artifacts().get(0);
        assertTrue(artifact.isLocalFile());
        assertEquals("video/mp4", artifact.mimeType());
        assertEquals(Duration.ofSeconds(7), completed.usage().generatedDuration());
        assertEquals(new Resolution(854, 480), artifact.resolution().orElseThrow());
        assertTrue(Files.exists(artifact.localPath()));
        assertEquals("fake-mp4-content",
                Files.readString(artifact.localPath(), StandardCharsets.UTF_8));
        assertEquals("Bearer " + API_KEY, authorization.get());
    }

    @Test
    void failedVideoTaskSurfacesNormalizedFailure(@TempDir Path outputDirectory) throws IOException {
        server.createContext("/v1/videos/video_bad", exchange -> json(exchange, 200, """
                {"id":"video_bad","status":"failed",
                 "error":{"code":"content_policy_violation",
                          "message":"Request blocked by moderation"}}
                """));
        server.createContext("/v1/videos", exchange -> json(exchange, 200, """
                {"id":"video_bad","status":"queued"}
                """));

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        provider.submit(request());
        assertEquals(1, rememberedVideoSubmissions(provider));

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.fetch("video_bad"));
        assertEquals(ProviderFailure.Category.CONTENT_POLICY, exception.failure().category());
        assertEquals("content_policy_violation", exception.failure().code());
        assertTrue(exception.failure().message().contains("moderation"));
        assertFalse(exception.getMessage().contains(API_KEY));
        assertEquals(0, rememberedVideoSubmissions(provider));
    }

    @Test
    void synchronousVideoPollingForgetsMetadataOnlyAtTheTerminalState(
            @TempDir Path outputDirectory) throws IOException {
        AtomicInteger polls = new AtomicInteger();
        server.createContext("/v1/videos", exchange -> json(exchange, 200, """
                {"id":"video_cleanup","status":"queued","model":"video-test"}
                """));
        server.createContext("/v1/videos/video_cleanup", exchange -> {
            if (polls.incrementAndGet() == 1) {
                json(exchange, 200, "{\"status\":\"in_progress\"}");
                return;
            }
            json(exchange, 200, "{\"status\":\"completed\"}");
        });
        server.createContext("/v1/videos/video_cleanup/content", exchange ->
                streaming(exchange, 200, "video/mp4",
                        "cleanup-video".getBytes(StandardCharsets.UTF_8)));

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        provider.submit(request());
        assertEquals(1, rememberedVideoSubmissions(provider));

        GenerationTask completed = provider.await("video_cleanup", Duration.ofSeconds(2),
                Duration.ofMillis(10));

        assertEquals(GenerationTask.Status.SUCCEEDED, completed.status());
        assertEquals(Duration.ofSeconds(8), completed.usage().generatedDuration());
        assertEquals(Resolution.HD_720,
                completed.artifacts().get(0).resolution().orElseThrow());
        assertEquals(2, polls.get());
        assertEquals(0, rememberedVideoSubmissions(provider));
    }

    @Test
    void imageBase64ResponseUsesExactRequestedResolution(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();
        String first = Base64.getEncoder().encodeToString(
                "png-one".getBytes(StandardCharsets.UTF_8));
        String second = Base64.getEncoder().encodeToString(
                "png-two".getBytes(StandardCharsets.UTF_8));
        ObjectNode response = JsonSupport.object();
        ArrayNode data = response.putArray("data");
        ObjectNode firstImage = data.addObject();
        firstImage.put("b64_json", first);
        firstImage.put("revised_prompt", "a refined prompt");
        data.addObject().put("b64_json", second);

        server.createContext("/v1/images/generations", exchange -> {
            requestBody.set(readBody(exchange));
            json(exchange, 200, JsonSupport.write(response));
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        ImageGenerationRequest request = new ImageGenerationRequest(
                "image-test", "a red fox", "",
                new ImageFormat(AspectRatio.THREE_TWO, new Resolution(1500, 1000), 2, "png"),
                List.of(), Map.of("quality", "high"));

        ImageGenerationResult result = provider.generate(request);

        JsonNode body = JsonSupport.parse(requestBody.get());
        assertEquals("image-test", body.path("model").asText());
        assertEquals("a red fox", body.path("prompt").asText());
        assertEquals("1500x1000", body.path("size").asText());
        assertEquals(2, body.path("n").asInt());
        assertEquals("b64_json", body.path("response_format").asText());
        assertEquals("high", body.path("quality").asText());

        assertEquals(2, result.images().size());
        MediaArtifact firstArtifact = result.images().get(0);
        assertTrue(firstArtifact.isLocalFile());
        assertEquals("png-one", Files.readString(firstArtifact.localPath(),
                StandardCharsets.UTF_8));
        assertEquals("image/png", firstArtifact.mimeType());
        assertEquals(new Resolution(1500, 1000), firstArtifact.resolution().orElseThrow());
        assertEquals("a refined prompt",
                firstArtifact.attributes().get("revised_prompt"));
        assertEquals("png-two", Files.readString(result.images().get(1).localPath(),
                StandardCharsets.UTF_8));
        assertEquals(2, result.usage().generatedImages());
        assertEquals("1500x1000", result.metadata().get("size"));
    }

    @Test
    void imageSizeProviderOptionOverridesTheRequestedResolution(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();
        String encoded = Base64.getEncoder().encodeToString(
                "png".getBytes(StandardCharsets.UTF_8));
        server.createContext("/v1/images/generations", exchange -> {
            requestBody.set(readBody(exchange));
            json(exchange, 200, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        ImageGenerationRequest request = new ImageGenerationRequest(
                "image-test", "a lighthouse", "", ImageFormat.square1024(1),
                List.of(), Map.of("size", "1792x1024", "model", "evil-model"));

        ImageGenerationResult result = provider.generate(request);

        JsonNode body = JsonSupport.parse(requestBody.get());
        assertEquals("image-test", body.path("model").asText());
        assertEquals("1792x1024", body.path("size").asText());
        assertEquals(new Resolution(1792, 1024),
                result.images().get(0).resolution().orElseThrow());
    }

    @Test
    void negativePromptIsSentToTheDeveloperConfiguredProtocolField(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> imageBody = new AtomicReference<>();
        AtomicReference<String> videoBody = new AtomicReference<>();
        String encoded = Base64.getEncoder().encodeToString(
                "png".getBytes(StandardCharsets.UTF_8));
        server.createContext("/v1/images/generations", exchange -> {
            imageBody.set(readBody(exchange));
            json(exchange, 200, "{\"data\":[{\"b64_json\":\"" + encoded + "\"}]}");
        });
        server.createContext("/v1/videos", exchange -> {
            videoBody.set(readBody(exchange));
            json(exchange, 200, "{\"id\":\"video-negative\",\"status\":\"queued\"}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                OpenAiCompatibleConfig.builder()
                        .apiKey(API_KEY)
                        .providerId(PROVIDER_ID)
                        .displayName(DISPLAY_NAME)
                        .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1")
                        .outputDirectory(outputDirectory)
                        .models(models(PROVIDER_ID))
                        .negativePromptField("negative_prompt")
                        .build());

        provider.generate(new ImageGenerationRequest(
                "image-test", "a red fox", "blurry, low quality", ImageFormat.square1024(1),
                List.of(), Map.of()));
        provider.submit(new VideoGenerationRequest(
                "video-test", "a cat walking", "flicker", Duration.ofSeconds(4),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, new Resolution(854, 480), 24, false),
                List.of(), Map.of()));

        assertEquals("blurry, low quality",
                JsonSupport.parse(imageBody.get()).path("negative_prompt").asText());
        assertEquals("flicker",
                JsonSupport.parse(videoBody.get()).path("negative_prompt").asText());
    }

    @Test
    void audioVoiceComesFromFormatAndOptionsAreMerged(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();
        byte[] audio = "fake-mp3-bytes".getBytes(StandardCharsets.UTF_8);
        server.createContext("/v1/audio/speech", exchange -> {
            requestBody.set(readBody(exchange));
            streaming(exchange, 200, "audio/mpeg", audio);
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        AudioGenerationRequest request = new AudioGenerationRequest(
                "audio-test", "hello",
                Duration.ofSeconds(3),
                new AudioFormat("mp3", 24_000, 1, "nova", "", 1.25),
                List.of(), Map.of("style", "calm", "voice", "ignored"));

        AudioGenerationResult result = provider.generate(request);

        JsonNode body = JsonSupport.parse(requestBody.get());
        assertEquals("audio-test", body.path("model").asText());
        assertEquals("hello", body.path("input").asText());
        assertEquals("nova", body.path("voice").asText());
        assertEquals("mp3", body.path("response_format").asText());
        assertEquals(1.25, body.path("speed").asDouble(), 0.0001);
        assertEquals("calm", body.path("style").asText());

        MediaArtifact artifact = result.audio();
        assertTrue(artifact.isLocalFile());
        assertEquals("audio/mpeg", artifact.mimeType());
        assertEquals("fake-mp3-bytes", Files.readString(artifact.localPath(),
                StandardCharsets.UTF_8));
        assertEquals(Duration.ofSeconds(3), result.usage().generatedDuration());
        assertEquals(5, result.usage().characters());
        assertEquals("nova", result.metadata().get("voice"));
    }

    @Test
    void audioVoiceCanComeFromProviderOptions(@TempDir Path outputDirectory) throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server.createContext("/v1/audio/speech", exchange -> {
            requestBody.set(readBody(exchange));
            streaming(exchange, 200, "audio/mpeg", "audio".getBytes(StandardCharsets.UTF_8));
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        AudioGenerationRequest request = new AudioGenerationRequest(
                "audio-test", "hello",
                Duration.ofSeconds(2),
                new AudioFormat("mp3", 24_000, 1, "", "", 1.0),
                List.of(), Map.of("voice", "echo"));

        AudioGenerationResult result = provider.generate(request);

        JsonNode body = JsonSupport.parse(requestBody.get());
        assertEquals("echo", body.path("voice").asText());
        assertEquals("echo", result.metadata().get("voice"));
    }

    @Test
    void audioWithoutVoiceFailsAsInvalidRequestWithoutCallingTheServer(
            @TempDir Path outputDirectory) {
        AtomicBoolean called = new AtomicBoolean();
        server.createContext("/v1/audio/speech", exchange -> {
            called.set(true);
            streaming(exchange, 200, "audio/mpeg", new byte[0]);
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        AudioGenerationRequest request = new AudioGenerationRequest(
                "audio-test", "hello",
                Duration.ofSeconds(2),
                new AudioFormat("mp3", 24_000, 1, "", "", 1.0),
                List.of(), Map.of());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(request));
        assertEquals(ProviderFailure.Category.INVALID_REQUEST, exception.failure().category());
        assertEquals("voice-required", exception.failure().code());
        assertFalse(called.get());
    }

    @Test
    void embeddingsPreserveIndexOrderAndMergeProviderOptions(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server.createContext("/v1/embeddings", exchange -> {
            requestBody.set(readBody(exchange));
            json(exchange, 200, """
                    {"object":"list","data":[
                       {"object":"embedding","index":1,"embedding":[1.5,2.5,3.5]},
                       {"object":"embedding","index":0,"embedding":[0.5,0.25,0.125]}
                     ],"usage":{"prompt_tokens":6,"total_tokens":6}}
                    """);
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        EmbeddingRequest request = new EmbeddingRequest(
                "embed-test", List.of("first text", "second text"),
                4, DistanceMetric.COSINE, false, Map.of("user", "suite", "model", "evil-model"));

        EmbeddingResult result = provider.embed(request);

        JsonNode body = JsonSupport.parse(requestBody.get());
        assertEquals("embed-test", body.path("model").asText());
        assertEquals("float", body.path("encoding_format").asText());
        assertEquals(4, body.path("dimensions").asInt());
        assertEquals("suite", body.path("user").asText());
        assertTrue(body.path("input").isArray());
        assertEquals(2, body.path("input").size());
        assertEquals("first text", body.path("input").get(0).asText());
        assertEquals("second text", body.path("input").get(1).asText());

        assertEquals(2, result.vectors().size());
        EmbeddingVector first = result.vectors().get(0);
        assertEquals("first text", first.text());
        assertArrayEquals(new float[]{0.5f, 0.25f, 0.125f}, first.values(), 0.0001f);
        assertEquals(3, first.dimensions());
        EmbeddingVector second = result.vectors().get(1);
        assertEquals("second text", second.text());
        assertArrayEquals(new float[]{1.5f, 2.5f, 3.5f}, second.values(), 0.0001f);
        assertEquals(6, result.usage().inputTokens());
    }

    @Test
    void httpErrorsAreNormalizedAndRedactTheApiKey(@TempDir Path outputDirectory)
            throws IOException {
        server.createContext("/v1/images/generations", exchange -> json(exchange, 401, """
                {"error":{"code":"invalid_api_key",
                          "message":"Incorrect API key provided: test-key-123"}}
                """));

        OpenAiCompatibleProvider provider = provider(outputDirectory);
        ImageGenerationRequest request = new ImageGenerationRequest(
                "image-test", "a red fox", "", ImageFormat.square1024(1),
                List.of(), Map.of());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(request));
        assertEquals(ProviderFailure.Category.AUTHENTICATION, exception.failure().category());
        assertFalse(exception.getMessage().contains(API_KEY));
        assertTrue(exception.getMessage().contains("[redacted]"));
    }

    @Test
    void capabilitiesAreExactlyTheSuppliedModels(@TempDir Path outputDirectory) {
        List<ModelCapabilities> supplied = models(PROVIDER_ID);
        OpenAiCompatibleProvider provider = provider(outputDirectory);

        assertEquals(supplied, provider.capabilities());
        assertEquals(4, provider.capabilities().size());
        assertTrue(provider.supports(Modality.VIDEO));
        assertTrue(provider.supports(Modality.IMAGE));
        assertTrue(provider.supports(Modality.AUDIO));
        assertTrue(provider.supports(Modality.VECTOR));
        assertEquals(new BigDecimal("0.04"),
                model(supplied, "image-test").costProfile().rate(CostUnit.IMAGE));
        assertEquals(CostProfile.free("USD"),
                model(supplied, "video-test").costProfile());
    }

    @Test
    void onlySuppliedModalitiesAreAdvertised(@TempDir Path outputDirectory) {
        List<ModelCapabilities> supplied = List.of(imageModel(PROVIDER_ID));
        OpenAiCompatibleProvider provider = provider(outputDirectory, PROVIDER_ID, supplied);

        assertEquals(supplied, provider.capabilities());
        assertEquals(1, provider.capabilities().size());
        assertTrue(provider.supports(Modality.IMAGE));
        assertFalse(provider.supports(Modality.VIDEO));
        assertFalse(provider.supports(Modality.AUDIO));
        assertFalse(provider.supports(Modality.VECTOR));
    }

    @Test
    void providerIdentityIsConfigurableForGateways(@TempDir Path outputDirectory)
            throws IOException {
        String gatewayId = "team-gateway";
        server.createContext("/v1/videos", exchange -> json(exchange, 200, """
                {"id":"gateway-task","status":"queued"}
                """));

        OpenAiCompatibleProvider provider = provider(outputDirectory, gatewayId, models(gatewayId));

        assertEquals(gatewayId, provider.providerId());
        assertEquals(DISPLAY_NAME, provider.displayName());
        assertEquals(gatewayId, provider.capabilities().get(0).providerId());

        GenerationTask task = provider.submit(request());
        assertEquals(gatewayId, task.providerId());
        assertEquals("video-test", task.modelId());
    }

    @Test
    void additionalHeadersAreSentAlongsideTheBearerToken(@TempDir Path outputDirectory)
            throws IOException {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> apiKeyHeader = new AtomicReference<>();
        AtomicReference<String> route = new AtomicReference<>();
        server.createContext("/v1/embeddings", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            apiKeyHeader.set(exchange.getRequestHeaders().getFirst("api-key"));
            route.set(exchange.getRequestHeaders().getFirst("x-gateway-route"));
            json(exchange, 200, """
                    {"data":[{"index":0,"embedding":[0.1,0.2]}],"usage":{"input_tokens":1}}
                    """);
        });

        OpenAiCompatibleProvider provider = provider(outputDirectory, PROVIDER_ID, models(PROVIDER_ID),
                Map.of("api-key", "gateway-secret", "x-gateway-route", "blue"));
        provider.embed(new EmbeddingRequest("embed-test", List.of("hello"), 2,
                DistanceMetric.COSINE, false, Map.of()));

        assertEquals("Bearer " + API_KEY, authorization.get());
        assertEquals("gateway-secret", apiKeyHeader.get());
        assertEquals("blue", route.get());
    }

    private OpenAiCompatibleProvider provider(Path outputDirectory) {
        return provider(outputDirectory, PROVIDER_ID, models(PROVIDER_ID), Map.of());
    }

    private OpenAiCompatibleProvider provider(Path outputDirectory, String providerId,
                                    List<ModelCapabilities> models) {
        return provider(outputDirectory, providerId, models, Map.of());
    }

    private OpenAiCompatibleProvider provider(Path outputDirectory, String providerId,
                                    List<ModelCapabilities> models,
                                    Map<String, String> additionalHeaders) {
        return new OpenAiCompatibleProvider(OpenAiCompatibleConfig.builder()
                .apiKey(API_KEY)
                .providerId(providerId)
                .displayName(DISPLAY_NAME)
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/")
                .outputDirectory(outputDirectory)
                .models(models)
                .additionalHeaders(additionalHeaders)
                .build());
    }

    private static VideoGenerationRequest request() {
        return new VideoGenerationRequest(
                "video-test", "a cat walking", "",
                Duration.ofSeconds(8),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, Resolution.HD_720, 24, false),
                List.of(), Map.of());
    }

    private static int rememberedVideoSubmissions(OpenAiCompatibleProvider provider) {
        try {
            Field field = OpenAiCompatibleProvider.class.getDeclaredField("videoSubmissions");
            field.setAccessible(true);
            return ((Map<?, ?>) field.get(provider)).size();
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static List<ModelCapabilities> models(String providerId) {
        return List.of(videoModel(providerId), imageModel(providerId),
                audioModel(providerId), embeddingModel(providerId));
    }

    private static ModelCapabilities videoModel(String providerId) {
        return ModelCapabilities.video(providerId, "video-test",
                new VideoCapability(
                        DurationRange.ofSeconds(1, 30, 1),
                        Set.of(AspectRatio.WIDESCREEN_16_9),
                        Set.of(new Resolution(854, 480)),
                        Set.of(VideoCapability.Feature.TEXT_TO_VIDEO),
                        ReferenceLimit.none(),
                        Set.of(24),
                        Set.of("mp4")),
                CostProfile.free("USD"));
    }

    private static ModelCapabilities imageModel(String providerId) {
        return ModelCapabilities.image(providerId, "image-test",
                new ImageCapability(
                        Set.of(AspectRatio.SQUARE, AspectRatio.THREE_TWO),
                        new Resolution(2048, 2048),
                        4,
                        0,
                        Set.of("png", "jpeg", "webp"),
                        Set.of(ImageCapability.Feature.TEXT_TO_IMAGE)),
                CostProfile.of("USD", Map.of(CostUnit.IMAGE, new BigDecimal("0.04"))));
    }

    private static ModelCapabilities audioModel(String providerId) {
        return ModelCapabilities.audio(providerId, "audio-test",
                new AudioCapability(
                        DurationRange.ofSeconds(1, 60),
                        Set.of(24_000),
                        1,
                        Set.of("mp3", "wav"),
                        Set.of(AudioCapability.Feature.TEXT_TO_SPEECH),
                        4096),
                CostProfile.free("USD"));
    }

    private static ModelCapabilities embeddingModel(String providerId) {
        return ModelCapabilities.vector(providerId, "embed-test",
                new VectorCapability(
                        Set.of(256, 1024),
                        Set.of(DistanceMetric.COSINE, DistanceMetric.DOT_PRODUCT),
                        32,
                        4096,
                        Set.of(VectorCapability.Feature.TEXT)),
                CostProfile.free("USD"));
    }

    private static ModelCapabilities model(List<ModelCapabilities> models, String modelId) {
        return models.stream()
                .filter(model -> model.modelId().equals(modelId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing capability for " + modelId));
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void json(HttpExchange exchange, int status, String body) throws IOException {
        streaming(exchange, status, "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void streaming(HttpExchange exchange, int status, String contentType,
                                  byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }
}
