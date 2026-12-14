package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.CostProfile;
import cn.tolim.cuckoo4j.contract.capability.CostUnit;
import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.ReferenceLimit;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Configuration validation tests for {@link OpenAiCompatibleConfig}. Every model is a local, developer-style
 * fixture; no built-in catalog is involved.
 */
class OpenAiCompatibleConfigTest {

    @Test
    void modelsAreRequiredAndMustMatchTheProviderId() {
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1").build());
        assertTrue(missing.getMessage().contains("models"));

        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1").models(List.of()).build());
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1")
                        .models(java.util.Arrays.asList(
                                imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID), null))
                        .build());

        IllegalArgumentException mismatch = assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1")
                        .models(List.of(imageModel("other-gateway"))).build());
        assertTrue(mismatch.getMessage().contains("other-gateway"));

        OpenAiCompatibleConfig configured = OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1")
                .providerId("team-gateway")
                .models(List.of(imageModel("team-gateway")))
                .build();
        assertEquals("team-gateway", configured.providerId());
    }

    @Test
    void defaultsAndTrailingSlashNormalization(@TempDir Path outputDirectory) {
        ModelCapabilities supplied = imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID);
        OpenAiCompatibleConfig config = OpenAiCompatibleConfig.builder()
                .apiKey("key").baseUrl("https://gateway.example/v1")
                .baseUrl("https://api.openai.com/v1///")
                .outputDirectory(outputDirectory)
                .models(List.of(supplied))
                .build();

        assertEquals("https://api.openai.com/v1", config.baseUrl());
        assertEquals("openai-compatible", config.providerId());
        assertEquals(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID, config.providerId());
        assertEquals("OpenAI-compatible", config.displayName());
        assertEquals(OpenAiCompatibleConfig.DEFAULT_DISPLAY_NAME, config.displayName());
        assertEquals(List.of(supplied), config.models());
        assertTrue(config.additionalHeaders().isEmpty());
        assertEquals(outputDirectory.toAbsolutePath(), config.outputDirectory());
        assertEquals("key", config.apiKey());
        assertNull(config.timeout());
        assertEquals(EndpointPaths.defaults(), config.endpointPaths());
        assertTrue(config.imageEditingEnabled());
        assertNull(config.asyncImage());
        assertNull(config.asyncAudio());
        assertNull(config.assetUploader());
        assertNull(config.referenceUrlsField());
        assertNull(config.negativePromptField());
        assertEquals(DownloadPolicy.defaults(), config.downloadPolicy());
        assertEquals(NetworkEgressPolicy.allowAll(), config.egressPolicy());
        assertNull(config.httpClient());
        assertNull(config.asyncExecutor());
        assertNull(config.secretProvider());
        assertNull(config.secretName());
    }

    @Test
    void extendedConfigurationIsExposed(@TempDir Path outputDirectory) {
        EndpointPaths paths = EndpointPaths.builder()
                .imageEditPath("/edits")
                .asyncImageSubmitPath("/async/images")
                .asyncImageFetchPathTemplate("/async/images/{taskId}")
                .build();
        AsyncTaskSpec asyncImage = AsyncTaskSpec.builder()
                .resultUrlPointer("/result/url")
                .build();
        AsyncTaskSpec asyncAudio = AsyncTaskSpec.builder()
                .submitPath("/async/tts")
                .fetchPathTemplate("/async/tts/{taskId}")
                .resultBase64Pointer("/result/audio")
                .build();
        HttpClient httpClient = HttpClient.newHttpClient();
        AssetUploader uploader = (file, contentType, providerId) ->
                URI.create("https://cdn.example/" + file.getPath());
        SecretProvider secrets = name -> "secret-value";
        DownloadPolicy policy = DownloadPolicy.builder()
                .allowedHosts(Set.of("gateway.example", "cdn.example"))
                .maxBytes(1024)
                .maxApiResponseBytes(4096)
                .build();
        EgressPolicy egressPolicy = uri -> {
        };
        java.util.concurrent.Executor executor = Runnable::run;

        OpenAiCompatibleConfig config = OpenAiCompatibleConfig.builder()
                .secretProvider(secrets)
                .secretName("gateway-key")
                .baseUrl("https://gateway.example/v1")
                .outputDirectory(outputDirectory)
                .models(List.of(imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID)))
                .endpointPaths(paths)
                .imageEditingEnabled(false)
                .asyncImage(asyncImage)
                .asyncAudio(asyncAudio)
                .assetUploader(uploader)
                .referenceUrlsField("reference_images")
                .negativePromptField("negative_prompt")
                .downloadPolicy(policy)
                .egressPolicy(egressPolicy)
                .httpClient(httpClient)
                .asyncExecutor(executor)
                .build();

        assertNull(config.apiKey());
        assertSame(secrets, config.secretProvider());
        assertEquals("gateway-key", config.secretName());
        assertEquals(paths, config.endpointPaths());
        assertFalse(config.imageEditingEnabled());
        assertEquals(asyncImage, config.asyncImage());
        assertEquals(asyncAudio, config.asyncAudio());
        assertSame(uploader, config.assetUploader());
        assertEquals("reference_images", config.referenceUrlsField());
        assertEquals("negative_prompt", config.negativePromptField());
        assertEquals(policy, config.downloadPolicy());
        assertSame(egressPolicy, config.egressPolicy());
        assertSame(httpClient, config.httpClient());
        assertSame(executor, config.asyncExecutor());
    }

    @Test
    void redirectValidatingPolicyCannotUseACallerSuppliedHttpClient(
            @TempDir Path outputDirectory) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder()
                        .apiKey("key")
                        .baseUrl("https://gateway.example/v1")
                        .outputDirectory(outputDirectory)
                        .models(List.of(imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID)))
                        .egressPolicy(NetworkEgressPolicy.publicOnly(
                                host -> new java.net.InetAddress[] {
                                        java.net.InetAddress.getByName("93.184.216.34")}))
                        .httpClient(HttpClient.newBuilder()
                                .followRedirects(HttpClient.Redirect.NEVER)
                                .build())
                        .build());

        assertTrue(exception.getMessage().contains("caller-supplied HttpClient"),
                exception.getMessage());
    }

    @Test
    void credentialConfigurationIsValidated(@TempDir Path outputDirectory) {
        ModelCapabilities model = imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID);

        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder()
                        .baseUrl("https://gateway.example/v1")
                        .outputDirectory(outputDirectory)
                        .models(List.of(model))
                        .build());
        assertTrue(missing.getMessage().contains("apiKey"));

        IllegalArgumentException both = assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder()
                        .apiKey("raw-key")
                        .secretProvider(name -> "secret")
                        .secretName("name")
                        .baseUrl("https://gateway.example/v1")
                        .models(List.of(model))
                        .build());
        assertTrue(both.getMessage().contains("mutually exclusive"));

        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder()
                        .secretProvider(name -> "secret")
                        .baseUrl("https://gateway.example/v1")
                        .models(List.of(model))
                        .build());

        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder()
                        .apiKey("raw-key")
                        .secretName("name")
                        .baseUrl("https://gateway.example/v1")
                        .models(List.of(model))
                        .build());
    }

    @Test
    void asyncImageRequiresEffectivePaths(@TempDir Path outputDirectory) {
        ModelCapabilities model = imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID);
        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .resultUrlPointer("/result/url")
                .build();

        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder()
                        .apiKey("key")
                        .baseUrl("https://gateway.example/v1")
                        .models(List.of(model))
                        .asyncImage(spec)
                        .build());
        assertTrue(missing.getMessage().contains("asyncImage"));

        OpenAiCompatibleConfig configured = OpenAiCompatibleConfig.builder()
                .apiKey("key")
                .baseUrl("https://gateway.example/v1")
                .models(List.of(model))
                .endpointPaths(EndpointPaths.builder()
                        .asyncImageSubmitPath("/async/images")
                        .asyncImageFetchPathTemplate("/async/images/{taskId}")
                        .build())
                .asyncImage(spec)
                .build();
        assertEquals(spec, configured.asyncImage());
    }

    @Test
    void customIdentityModelsHeadersAndTimeoutAreExposed(@TempDir Path outputDirectory) {
        CostProfile imageCost = CostProfile.of("USD",
                Map.of(CostUnit.IMAGE, new BigDecimal("0.04")));
        CostProfile videoCost = CostProfile.free("USD");
        List<ModelCapabilities> supplied = List.of(
                imageModel("team-gateway", imageCost),
                videoModel("team-gateway", videoCost));
        Map<String, String> headers = Map.of(
                "api-key", "gateway-secret",
                "x-gateway-route", "blue");

        OpenAiCompatibleConfig config = OpenAiCompatibleConfig.builder()
                .apiKey("key").baseUrl("https://gateway.example/v1")
                .providerId("team-gateway")
                .displayName("Team Gateway")
                .baseUrl("https://gateway.example.com/openai")
                .outputDirectory(outputDirectory)
                .models(supplied)
                .additionalHeaders(headers)
                .timeout(Duration.ofSeconds(30))
                .build();

        assertEquals("team-gateway", config.providerId());
        assertEquals("Team Gateway", config.displayName());
        assertEquals(supplied, config.models());
        assertEquals(imageCost, config.models().get(0).costProfile());
        assertEquals(videoCost, config.models().get(1).costProfile());
        assertEquals(headers, config.additionalHeaders());
        assertEquals(Duration.ofSeconds(30), config.timeout());
    }

    @Test
    void modelsAndHeadersAreDefensivelyCopied(@TempDir Path outputDirectory) {
        List<ModelCapabilities> models = new ArrayList<>();
        models.add(imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("x-key", "one");

        OpenAiCompatibleConfig config = OpenAiCompatibleConfig.builder()
                .apiKey("key").baseUrl("https://gateway.example/v1")
                .outputDirectory(outputDirectory)
                .models(models)
                .additionalHeaders(headers)
                .build();

        models.clear();
        headers.put("x-key", "two");
        assertEquals(1, config.models().size());
        assertEquals("one", config.additionalHeaders().get("x-key"));
        assertThrows(UnsupportedOperationException.class,
                () -> config.models().clear());
        assertThrows(UnsupportedOperationException.class,
                () -> config.additionalHeaders().put("x-other", "value"));
    }

    @Test
    void blankProviderIdentityIsRejected() {
        ModelCapabilities model = imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID);
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1")
                        .providerId(" ").models(List.of(model)).build());
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1")
                        .displayName("").models(List.of(model)).build());
    }

    @Test
    void invalidBaseUrlIsRejected() {
        ModelCapabilities model = imageModel(OpenAiCompatibleConfig.DEFAULT_PROVIDER_ID);
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1").models(List.of(model))
                        .baseUrl("not-a-url").build());
        assertThrows(IllegalArgumentException.class,
                () -> OpenAiCompatibleConfig.builder().apiKey("key").baseUrl("https://gateway.example/v1").models(List.of(model))
                        .baseUrl("ftp://example.com/v1").build());
    }

    private static ModelCapabilities imageModel(String providerId) {
        return imageModel(providerId, CostProfile.free("USD"));
    }

    private static ModelCapabilities imageModel(String providerId, CostProfile costProfile) {
        return ModelCapabilities.image(providerId, "image-test",
                new ImageCapability(
                        Set.of(AspectRatio.SQUARE, AspectRatio.THREE_TWO),
                        new Resolution(1024, 1024),
                        2,
                        0,
                        Set.of("png", "jpeg"),
                        Set.of(ImageCapability.Feature.TEXT_TO_IMAGE)),
                costProfile);
    }

    private static ModelCapabilities videoModel(String providerId, CostProfile costProfile) {
        return ModelCapabilities.video(providerId, "video-test",
                new VideoCapability(
                        DurationRange.ofSeconds(2, 20, 2),
                        Set.of(AspectRatio.WIDESCREEN_16_9),
                        Set.of(new Resolution(1280, 720)),
                        Set.of(VideoCapability.Feature.TEXT_TO_VIDEO),
                        ReferenceLimit.none(),
                        Set.of(24),
                        Set.of("mp4")),
                costProfile);
    }
}
