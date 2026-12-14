package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.DistanceMetric;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.config;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.json;
import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.models;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Security tests for secrets, download restrictions and caller-supplied HTTP clients.
 */
class ProviderSecurityTest {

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
    void secretProviderIsResolvedAtRequestTime(@TempDir Path directory) throws IOException {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> secret = new AtomicReference<>("first-secret");
        server.createContext("/v1/embeddings", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            json(exchange, 200, "{\"data\":[{\"index\":0,\"embedding\":[0.5]}],"
                    + "\"usage\":{\"input_tokens\":1}}");
        });
        OpenAiCompatibleConfig config = configWithoutKey(directory)
                .secretProvider(name -> secret.get())
                .secretName("gateway-key")
                .build();
        assertNull(config.apiKey());

        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(config);
        provider.embed(embeddingRequest());
        assertEquals("Bearer first-secret", authorization.get());

        secret.set("second-secret");
        provider.embed(embeddingRequest());
        assertEquals("Bearer second-secret", authorization.get());
    }

    @Test
    void secretProviderFailuresNeverLeakTheSecret(@TempDir Path directory) throws IOException {
        AtomicBoolean called = new AtomicBoolean();
        server.createContext("/v1/embeddings", exchange -> {
            called.set(true);
            json(exchange, 200, "{\"data\":[{\"index\":0,\"embedding\":[0.5]}]}");
        });

        OpenAiCompatibleProvider throwing = new OpenAiCompatibleProvider(configWithoutKey(directory)
                .secretProvider(name -> {
                    throw new IllegalStateException("leaked-secret-value");
                })
                .secretName("gateway-key")
                .build());
        ProviderException exception = assertThrows(ProviderException.class,
                () -> throwing.embed(embeddingRequest()));
        assertEquals(ProviderFailure.Category.AUTHENTICATION,
                exception.failure().category());
        assertEquals("secret-resolution-failed", exception.failure().code());
        assertFalse(exception.getMessage().contains("leaked-secret-value"));
        assertNull(exception.getCause());

        OpenAiCompatibleProvider blank = new OpenAiCompatibleProvider(configWithoutKey(directory)
                .secretProvider(name -> "   ")
                .secretName("gateway-key")
                .build());
        ProviderException blankFailure = assertThrows(ProviderException.class,
                () -> blank.embed(embeddingRequest()));
        assertEquals("secret-unavailable", blankFailure.failure().code());
        assertFalse(called.get());
    }

    @Test
    void echoedSecretsAreRedactedFromProviderErrors(@TempDir Path directory) throws IOException {
        server.createContext("/v1/embeddings", exchange -> json(exchange, 401, """
                {"error":{"code":"invalid_api_key",
                          "message":"Incorrect API key provided: first-secret"}}
                """));
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(configWithoutKey(directory)
                .secretProvider(name -> "first-secret")
                .secretName("gateway-key")
                .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.embed(embeddingRequest()));

        assertEquals(ProviderFailure.Category.AUTHENTICATION,
                exception.failure().category());
        assertFalse(exception.getMessage().contains("first-secret"));
        assertTrue(exception.getMessage().contains("[redacted]"));
    }

    @Test
    void downloadPolicyRejectsAnUnlistedArtifactHostBeforeContactingIt(@TempDir Path directory)
            throws IOException {
        AtomicBoolean artifactFetched = new AtomicBoolean();
        server.createContext("/v1/images/generations", exchange -> json(exchange, 200,
                "{\"data\":[{\"url\":\"http://localhost:" + server.getAddress().getPort()
                        + "/files/blocked.png\"}]}"));
        server.createContext("/files/blocked.png", exchange -> {
            artifactFetched.set(true);
            json(exchange, 200, "blocked");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .downloadPolicy(DownloadPolicy.builder()
                                .allowedHosts(Set.of("127.0.0.1"))
                                .build())
                        .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(imageRequest()));

        assertEquals("download-rejected", exception.failure().code());
        assertFalse(artifactFetched.get());
    }

    @Test
    void downloadPolicyAlsoRejectsAnUnlistedApiControlEndpointScheme(@TempDir Path directory)
            throws IOException {
        AtomicBoolean apiCalled = new AtomicBoolean();
        server.createContext("/v1/images/generations", exchange -> {
            apiCalled.set(true);
            json(exchange, 200, "{\"data\":[]}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .downloadPolicy(DownloadPolicy.builder()
                                .allowedSchemes(Set.of("https"))
                                .build())
                        .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(imageRequest()));

        assertEquals("endpoint-rejected", exception.failure().code());
        assertTrue(exception.failure().message().contains("'http'"));
        assertFalse(apiCalled.get());
    }

    @Test
    void downloadPolicyAlsoRejectsAnUnlistedApiControlEndpointHost(@TempDir Path directory)
            throws IOException {
        AtomicBoolean apiCalled = new AtomicBoolean();
        server.createContext("/v1/images/generations", exchange -> {
            apiCalled.set(true);
            json(exchange, 200, "{\"data\":[]}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .downloadPolicy(DownloadPolicy.builder()
                                .allowedHosts(Set.of("cdn.example.com"))
                                .build())
                        .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(imageRequest()));

        assertEquals("endpoint-rejected", exception.failure().code());
        assertTrue(exception.failure().message().contains("127.0.0.1"));
        assertFalse(apiCalled.get());
    }

    @Test
    void publicOnlyEgressRejectsLocalGatewayBeforeContactingIt(@TempDir Path directory)
            throws IOException {
        AtomicBoolean apiCalled = new AtomicBoolean();
        server.createContext("/v1/embeddings", exchange -> {
            apiCalled.set(true);
            json(exchange, 200, "{\"data\":[{\"index\":0,\"embedding\":[0.5]}]}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .egressPolicy(NetworkEgressPolicy.publicOnly())
                        .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.embed(embeddingRequest()));

        assertEquals("egress-rejected", exception.failure().code());
        assertTrue(exception.failure().message().contains("127.0.0.1"));
        assertFalse(apiCalled.get());
    }

    @Test
    void oversizeApiResponseIsRejectedBeforeParsing(@TempDir Path directory) throws IOException {
        server.createContext("/v1/images/generations", exchange -> json(exchange, 200,
                "{\"data\":[{\"b64_json\":\"" + "x".repeat(100) + "\"}]}"));
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .downloadPolicy(DownloadPolicy.builder().maxApiResponseBytes(20).build())
                        .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(imageRequest()));

        assertEquals("response-too-large", exception.failure().code());
        assertTrue(exception.failure().message().contains("20"));
    }

    @Test
    void oversizeChunkedArtifactIsRejectedWithoutLeavingFiles(@TempDir Path directory)
            throws IOException {
        server.createContext("/v1/images/generations", exchange -> json(exchange, 200,
                "{\"data\":[{\"url\":\"http://127.0.0.1:" + server.getAddress().getPort()
                        + "/files/large.png\"}]}"));
        server.createContext("/files/large.png", exchange ->
                ProviderTestSupport.chunked(exchange, 200, "image/png", new byte[1024]));
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .downloadPolicy(DownloadPolicy.builder().maxBytes(100).build())
                        .build());

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(imageRequest()));

        assertEquals("download-too-large", exception.failure().code());
        assertTrue(exception.failure().message().contains("100"));
        try (var entries = Files.list(directory)) {
            assertEquals(0, entries.count());
        }
    }

    @Test
    void oversizeHttpReferenceIsRejectedBeforeMultipartUpload(@TempDir Path directory)
            throws IOException {
        AtomicBoolean editCalled = new AtomicBoolean();
        server.createContext("/v1/assets/large.png", exchange ->
                ProviderTestSupport.chunked(exchange, 200, "image/png", new byte[1024]));
        server.createContext("/v1/images/edits", exchange -> {
            editCalled.set(true);
            json(exchange, 200, "{\"data\":[]}");
        });
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .downloadPolicy(DownloadPolicy.builder().maxBytes(100).build())
                        .build());
        MediaReference reference = MediaReference.image(java.net.URI.create(
                "http://127.0.0.1:" + server.getAddress().getPort()
                        + "/v1/assets/large.png"));

        ProviderException exception = assertThrows(ProviderException.class,
                () -> provider.generate(new ImageGenerationRequest(
                        "image-test", "edit", "", ImageFormat.square1024(1),
                        List.of(reference), Map.of())));

        assertEquals("download-too-large", exception.failure().code());
        assertFalse(editCalled.get());
    }

    @Test
    void callerSuppliedHttpClientIsUsed(@TempDir Path directory) throws IOException {
        AtomicBoolean redirectTargetCalled = new AtomicBoolean();
        server.createContext("/v1/embed-redirect", exchange -> {
            exchange.getResponseHeaders().set("Location",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/embeddings");
            ProviderTestSupport.empty(exchange, 302);
        });
        server.createContext("/v1/embeddings", exchange -> {
            redirectTargetCalled.set(true);
            json(exchange, 200, "{\"data\":[{\"index\":0,\"embedding\":[0.5]}]}");
        });
        HttpClient noRedirects = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
                config(server.getAddress().getPort(), directory,
                        models(ProviderTestSupport.PROVIDER_ID))
                        .endpointPaths(EndpointPaths.builder()
                                .embeddingsPath("/embed-redirect")
                                .build())
                        .httpClient(noRedirects)
                        .build());

        assertThrows(ProviderException.class, () -> provider.embed(embeddingRequest()));
        assertFalse(redirectTargetCalled.get());
    }

    private OpenAiCompatibleConfig.Builder configWithoutKey(Path directory) {
        return OpenAiCompatibleConfig.builder()
                .providerId(ProviderTestSupport.PROVIDER_ID)
                .displayName(ProviderTestSupport.DISPLAY_NAME)
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1")
                .outputDirectory(directory)
                .models(models(ProviderTestSupport.PROVIDER_ID));
    }

    private static EmbeddingRequest embeddingRequest() {
        return new EmbeddingRequest("embed-test", List.of("hello"), 1,
                DistanceMetric.COSINE, false, Map.of());
    }

    private static ImageGenerationRequest imageRequest() {
        return new ImageGenerationRequest("image-test", "prompt", "",
                ImageFormat.square1024(1), List.of(), Map.of());
    }
}
