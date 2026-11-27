package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.ReferenceRole;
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
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.config;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.editableImageModel;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.json;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.streaming;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Multipart image edit tests against a loopback {@link HttpServer}.
 */
class ProviderImageEditTest {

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
    void referencesAreSentAsMultipartFilesToTheConfiguredEditPath(@TempDir Path directory)
            throws IOException {
        byte[] localBytes = "local-image-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] remoteBytes = "remote-image-bytes".getBytes(StandardCharsets.UTF_8);
        Path localImage = directory.resolve("local.png");
        Files.write(localImage, localBytes);

        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<byte[]> requestBody = new AtomicReference<>();
        AtomicBoolean remoteFetched = new AtomicBoolean();
        String edited = Base64.getEncoder().encodeToString(
                "edited-image".getBytes(StandardCharsets.UTF_8));

        server.createContext("/v1/assets/remote.png", exchange -> {
            remoteFetched.set(true);
            streaming(exchange, 200, "image/png", remoteBytes);
        });
        server.createContext("/v1/custom/edits", exchange -> {
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            requestBody.set(ProviderTestSupport.readBytes(exchange));
            json(exchange, 200, "{\"data\":[{\"b64_json\":\"" + edited + "\"}]}");
        });

        EndpointPaths paths = EndpointPaths.builder()
                .imageEditPath("/custom/edits")
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        List.of(editableImageModel(ProviderTestSupport.PROVIDER_ID)))
                        .endpointPaths(paths)
                        .build());
        URI remote = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                + "/v1/assets/remote.png");
        ImageGenerationRequest request = new ImageGenerationRequest(
                "image-test", "make it blue", "",
                new ImageFormat(AspectRatio.SQUARE, new Resolution(1024, 1024), 1, "png"),
                List.of(MediaReference.image(localImage.toUri()), MediaReference.image(remote)),
                Map.of());

        ImageGenerationResult result = provider.generate(request);

        assertTrue(remoteFetched.get());
        String declaredType = contentType.get();
        assertTrue(declaredType.startsWith("multipart/form-data; boundary="));
        String boundary = declaredType.substring("multipart/form-data; boundary=".length());
        assertFalse(boundary.isBlank());

        byte[] raw = requestBody.get();
        String body = new String(raw, StandardCharsets.UTF_8);
        assertTrue(body.contains("--" + boundary));
        assertTrue(body.contains("\r\n--" + boundary + "--\r\n"));
        assertTrue(body.contains("name=\"model\""));
        assertTrue(body.contains("image-test"));
        assertTrue(body.contains("name=\"prompt\""));
        assertTrue(body.contains("make it blue"));
        assertTrue(body.contains("name=\"size\""));
        assertTrue(body.contains("1024x1024"));
        assertTrue(body.contains("name=\"n\""));
        assertTrue(body.contains("name=\"response_format\""));
        assertTrue(body.contains("b64_json"));
        assertEquals(2, occurrences(body, "name=\"image\""));
        assertTrue(body.contains("filename=\"reference-1.png\""));
        assertTrue(body.contains("filename=\"reference-2.png\""));
        assertTrue(body.contains("Content-Type: image/png"));
        assertTrue(new String(raw, StandardCharsets.ISO_8859_1).contains("local-image-bytes"));
        assertTrue(new String(raw, StandardCharsets.ISO_8859_1).contains("remote-image-bytes"));

        assertEquals(1, result.images().size());
        MediaArtifact artifact = result.images().get(0);
        assertEquals("edited-image", Files.readString(artifact.localPath(),
                StandardCharsets.UTF_8));
        assertEquals(new Resolution(1024, 1024), artifact.resolution().orElseThrow());
        assertEquals(ArtifactFiles.sha256Hex(artifact.localPath()),
                artifact.attributes().get(ArtifactFiles.SHA256_ATTRIBUTE));
        assertEquals("1024x1024", result.metadata().get("size"));
    }

    @Test
    void localReferencesRequireEditingToBeEnabled(@TempDir Path directory) throws IOException {
        Path localImage = directory.resolve("local.png");
        Files.write(localImage, "content".getBytes(StandardCharsets.UTF_8));
        AtomicBoolean called = new AtomicBoolean();
        server.createContext("/v1/images/edits", exchange -> {
            called.set(true);
            json(exchange, 200, "{\"data\":[]}");
        });

        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        List.of(editableImageModel(ProviderTestSupport.PROVIDER_ID)))
                        .imageEditingEnabled(false)
                        .build());
        ImageGenerationRequest request = new ImageGenerationRequest(
                "image-test", "edit", "", ImageFormat.square1024(1),
                List.of(MediaReference.image(localImage.toUri())), Map.of());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(request));
        assertEquals(ProviderFailure.Category.INVALID_REQUEST,
                exception.failure().category());
        assertEquals("image-edit-disabled", exception.failure().code());
        assertFalse(called.get());
    }

    @Test
    void nonImageReferencesAreRejected(@TempDir Path directory) throws IOException {
        Path localImage = directory.resolve("local.png");
        Files.write(localImage, "content".getBytes(StandardCharsets.UTF_8));
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        List.of(editableImageModel(ProviderTestSupport.PROVIDER_ID))).build());
        MediaReference nonImage = new MediaReference("clip", localImage.toUri(),
                ReferenceRole.REFERENCE_VIDEO, "video/mp4", Optional.empty(), Optional.empty(),
                Map.of());
        ImageGenerationRequest request = new ImageGenerationRequest(
                "image-test", "edit", "", ImageFormat.square1024(1), List.of(nonImage), Map.of());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(request));
        assertEquals("image-reference-required", exception.failure().code());
    }

    @Test
    void editingWithoutReferencesUsesTheGenerationPath(@TempDir Path directory) throws IOException {
        AtomicBoolean generated = new AtomicBoolean();
        server.createContext("/v1/images/generations", exchange -> {
            generated.set(true);
            json(exchange, 200, "{\"data\":[{\"b64_json\":\""
                    + Base64.getEncoder().encodeToString("generated".getBytes(StandardCharsets.UTF_8))
                    + "\"}]}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        List.of(editableImageModel(ProviderTestSupport.PROVIDER_ID))).build());

        provider.generate(new ImageGenerationRequest("image-test", "plain", "",
                ImageFormat.square1024(1), List.of(), Map.of()));

        assertTrue(generated.get());
    }

    private static int occurrences(String value, String token) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }
}