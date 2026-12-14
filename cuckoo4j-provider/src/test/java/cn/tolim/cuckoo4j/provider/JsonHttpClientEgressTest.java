package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static cn.tolim.cuckoo4j.provider.ProviderTestSupport.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Redirect-hop tests for {@link JsonHttpClient} with a custom {@link EgressPolicy}.
 */
class JsonHttpClientEgressTest {

    private HttpServer server;
    private HttpClient noRedirects;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        noRedirects = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void rejectsRedirectTargetBeforeContactingIt() {
        AtomicBoolean privateTargetCalled = new AtomicBoolean();
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().set("Location",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/private");
            ProviderTestSupport.empty(exchange, 302);
        });
        server.createContext("/private", exchange -> {
            privateTargetCalled.set(true);
            json(exchange, 200, "{\"secret\":true}");
        });
        EgressPolicy policy = new EgressPolicy() {
            @Override
            public void check(URI uri) {
                if ("/private".equals(uri.getPath())) {
                    throw new ProviderException(ProviderFailure.of(
                            ProviderFailure.Category.INVALID_REQUEST, "egress-rejected",
                            "redirect target rejected"));
                }
            }

            @Override
            public boolean requiresRedirectValidation() {
                return true;
            }
        };
        JsonHttpClient client = new JsonHttpClient(noRedirects, Duration.ofSeconds(5),
                DownloadPolicy.defaults(), policy);

        ProviderException exception = assertThrows(ProviderException.class,
                () -> client.get(URI.create("http://127.0.0.1:"
                        + server.getAddress().getPort() + "/start"), Map.of()));

        assertEquals("egress-rejected", exception.failure().code());
        assertFalse(privateTargetCalled.get());
    }

    @Test
    void stripsCredentialsOnCrossOriginRedirect() {
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer other = null;
        try {
            other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            other.start();
            HttpServer target = other;
            server.createContext("/start", exchange -> {
                exchange.getResponseHeaders().set("Location",
                        "http://127.0.0.1:" + target.getAddress().getPort() + "/target");
                ProviderTestSupport.empty(exchange, 302);
            });
            target.createContext("/target", exchange -> {
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                json(exchange, 200, "{\"ok\":true}");
            });
            EgressPolicy policy = new EgressPolicy() {
                @Override
                public void check(URI uri) {
                }

                @Override
                public boolean requiresRedirectValidation() {
                    return true;
                }
            };
            JsonHttpClient client = new JsonHttpClient(noRedirects, Duration.ofSeconds(5),
                    DownloadPolicy.defaults(), policy);

            HttpResult result = client.get(URI.create("http://127.0.0.1:"
                    + server.getAddress().getPort() + "/start"),
                    Map.of("Authorization", "Bearer secret"));

            assertEquals(200, result.statusCode());
            assertNull(authorization.get());
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        } finally {
            if (other != null) {
                other.stop(0);
            }
        }
    }
}
