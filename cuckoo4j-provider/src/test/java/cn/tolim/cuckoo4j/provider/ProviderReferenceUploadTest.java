package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.config;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.json;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.models;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for the developer-facing {@link AssetUploader} reference URL flow.
 */
class ProviderReferenceUploadTest {

    private static final String REFERENCE_FIELD = "cuckoo4j.referenceUrlsField";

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
    void localReferenceIsPublishedThroughTheConfiguredUploader(@TempDir Path directory)
            throws IOException {
        Path reference = directory.resolve("reference.png");
        Files.write(reference, "reference-bytes".getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> submitBody = new AtomicReference<>();
        server.createContext("/v1/videos", exchange -> {
            submitBody.set(ProviderTestSupport.readBody(exchange));
            json(exchange, 200, "{\"id\":\"video-1\",\"status\":\"queued\"}");
        });

        AtomicReference<URI> uploadedFile = new AtomicReference<>();
        AtomicReference<String> uploadedContentType = new AtomicReference<>();
        AtomicReference<String> uploadedProviderId = new AtomicReference<>();
        URI uploaded = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/uploads/reference.png");
        AssetUploader uploader = (localFile, contentType, providerId) -> {
            uploadedFile.set(localFile);
            uploadedContentType.set(contentType);
            uploadedProviderId.set(providerId);
            return uploaded;
        };
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .assetUploader(uploader)
                        .build());

        provider.submit(videoRequest(reference.toUri()));

        assertEquals(reference.toUri(), uploadedFile.get());
        assertEquals("image/png", uploadedContentType.get());
        assertEquals(ProviderTestSupport.PROVIDER_ID, uploadedProviderId.get());
        var body = JsonSupport.parse(submitBody.get());
        assertEquals(1, body.path("reference_images").size());
        assertEquals(uploaded.toString(), body.path("reference_images").get(0).asText());
        assertTrue(body.path(REFERENCE_FIELD).isMissingNode());
    }

    @Test
    void configLevelReferenceFieldEnablesUploadsWithoutARequestOption(@TempDir Path directory)
            throws IOException {
        Path reference = directory.resolve("reference-config.png");
        Files.write(reference, "reference-bytes".getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> submitBody = new AtomicReference<>();
        server.createContext("/v1/videos", exchange -> {
            submitBody.set(ProviderTestSupport.readBody(exchange));
            json(exchange, 200, "{\"id\":\"video-config\",\"status\":\"queued\"}");
        });
        URI uploaded = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/uploads/reference-config.png");
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .referenceUrlsField("reference_images")
                        .assetUploader((localFile, contentType, providerId) -> uploaded)
                        .build());

        provider.submit(new VideoGenerationRequest(
                "video-test", "config reference", "", Duration.ofSeconds(4),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, new Resolution(854, 480), 24, false),
                List.of(MediaReference.image(reference.toUri())), Map.of()));

        var body = JsonSupport.parse(submitBody.get());
        assertEquals(uploaded.toString(), body.path("reference_images").get(0).asText());
    }

    @Test
    void localReferenceWithoutUploaderFailsBeforeContactingTheServer(@TempDir Path directory)
            throws IOException {
        Path reference = directory.resolve("reference.png");
        Files.write(reference, "reference-bytes".getBytes(StandardCharsets.UTF_8));
        AtomicBoolean called = new AtomicBoolean();
        server.createContext("/v1/videos", exchange -> {
            called.set(true);
            json(exchange, 200, "{\"id\":\"video-1\"}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID)).build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.submit(videoRequest(reference.toUri())));

        assertEquals(ProviderFailure.Category.INVALID_REQUEST, exception.failure().category());
        assertEquals("asset-uploader-required", exception.failure().code());
        assertFalse(called.get());
    }

    @Test
    void httpReferencesAreUsedDirectlyWithoutAnUploader(@TempDir Path directory)
            throws IOException {
        AtomicReference<String> submitBody = new AtomicReference<>();
        server.createContext("/v1/videos", exchange -> {
            submitBody.set(ProviderTestSupport.readBody(exchange));
            json(exchange, 200, "{\"id\":\"video-1\",\"status\":\"queued\"}");
        });
        URI reference = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/cdn/reference.png");
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID)).build());

        provider.submit(videoRequest(reference));

        var body = JsonSupport.parse(submitBody.get());
        assertEquals(reference.toString(), body.path("reference_images").get(0).asText());
    }

    private static VideoGenerationRequest videoRequest(URI reference) {
        return new VideoGenerationRequest(
                "video-test", "reference video", "", Duration.ofSeconds(4),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, new Resolution(854, 480), 24, false),
                List.of(MediaReference.image(reference)),
                Map.of(REFERENCE_FIELD, "reference_images"));
    }
}