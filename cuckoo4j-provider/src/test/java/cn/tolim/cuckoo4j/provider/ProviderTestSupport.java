package cn.tolim.cuckoo4j.provider;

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
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared local fixtures for provider tests. Every model is developer-style test data; no built-in
 * catalog is involved.
 */
final class ProviderTestSupport {

    static final String API_KEY = "test-key-123";
    static final String PROVIDER_ID = OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID;
    static final String DISPLAY_NAME = "Test Gateway";

    private ProviderTestSupport() {
    }

    static OpenAiCompatibleConfig.Builder config(int port, Path outputDirectory,
                                                 List<ModelCapabilities> models) {
        return config(port, "/v1", outputDirectory, models);
    }

    static OpenAiCompatibleConfig.Builder config(int port, String basePath, Path outputDirectory,
                                                 List<ModelCapabilities> models) {
        String prefix = basePath == null || basePath.isBlank()
                ? ""
                : (basePath.startsWith("/") ? basePath : "/" + basePath);
        return OpenAiCompatibleConfig.builder()
                .apiKey(API_KEY)
                .providerId(PROVIDER_ID)
                .displayName(DISPLAY_NAME)
                .baseUrl("http://127.0.0.1:" + port + prefix)
                .outputDirectory(outputDirectory)
                .models(models);
    }

    static List<ModelCapabilities> models(String providerId) {
        return List.of(videoModel(providerId), imageModel(providerId),
                audioModel(providerId), embeddingModel(providerId));
    }

    static ModelCapabilities videoModel(String providerId) {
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

    static ModelCapabilities imageModel(String providerId) {
        return imageModel(providerId, Set.of(ImageCapability.Feature.TEXT_TO_IMAGE));
    }

    static ModelCapabilities editableImageModel(String providerId) {
        return imageModel(providerId,
                Set.of(ImageCapability.Feature.TEXT_TO_IMAGE, ImageCapability.Feature.IMAGE_EDIT));
    }

    private static ModelCapabilities imageModel(String providerId,
                                                Set<ImageCapability.Feature> features) {
        return ModelCapabilities.image(providerId, "image-test",
                new ImageCapability(
                        Set.of(AspectRatio.SQUARE, AspectRatio.THREE_TWO),
                        new Resolution(2048, 2048),
                        4,
                        features.contains(ImageCapability.Feature.IMAGE_EDIT) ? 3 : 0,
                        Set.of("png", "jpeg", "webp"),
                        features),
                CostProfile.of("USD", Map.of(CostUnit.IMAGE, new BigDecimal("0.04"))));
    }

    static ModelCapabilities audioModel(String providerId) {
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

    static ModelCapabilities embeddingModel(String providerId) {
        return ModelCapabilities.vector(providerId, "embed-test",
                new VectorCapability(
                        Set.of(256, 1024),
                        Set.of(DistanceMetric.COSINE, DistanceMetric.DOT_PRODUCT),
                        32,
                        4096,
                        Set.of(VectorCapability.Feature.TEXT)),
                CostProfile.free("USD"));
    }

    static ModelCapabilities model(List<ModelCapabilities> models, String modelId) {
        return models.stream()
                .filter(model -> model.modelId().equals(modelId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing capability for " + modelId));
    }

    static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    static byte[] readBytes(HttpExchange exchange) throws IOException {
        return exchange.getRequestBody().readAllBytes();
    }

    static void json(HttpExchange exchange, int status, String body) throws IOException {
        streaming(exchange, status, "application/json", body.getBytes(StandardCharsets.UTF_8));
    }

    static void streaming(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    static void chunked(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, 0);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    static void empty(HttpExchange exchange, int status) throws IOException {
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }
}