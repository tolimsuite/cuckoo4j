package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link DownloadPolicy} scheme, host and size validation.
 */
class DownloadPolicyTest {

    @Test
    void defaultPolicyAcceptsHttpAndHttps() {
        DownloadPolicy policy = DownloadPolicy.defaults();

        assertDoesNotThrow(() -> policy.check(URI.create("http://example.com/file.png")));
        assertDoesNotThrow(() -> policy.check(URI.create("https://cdn.example.com/file.mp4")));
        assertEquals(DownloadPolicy.DEFAULT_MAX_BYTES, policy.maxBytes());
        assertEquals(DownloadPolicy.DEFAULT_MAX_API_RESPONSE_BYTES, policy.maxApiResponseBytes());
    }

    @Test
    void endpointChecksUseTheSameSchemeAndHostRulesWithEndpointCode() {
        DownloadPolicy policy = DownloadPolicy.builder()
                .allowedSchemes(Set.of("https"))
                .allowedHosts(Set.of("gateway.example.com"))
                .build();

        assertDoesNotThrow(() -> policy.checkEndpoint(
                URI.create("https://gateway.example.com/v1/images")));

        ProviderException scheme = assertThrows(ProviderException.class,
                () -> policy.checkEndpoint(URI.create("http://gateway.example.com/v1/images")));
        assertEquals("endpoint-rejected", scheme.failure().code());

        ProviderException host = assertThrows(ProviderException.class,
                () -> policy.checkEndpoint(URI.create("https://evil.example.net/v1/images")));
        assertEquals("endpoint-rejected", host.failure().code());
    }

    @Test
    void schemeRestrictionRejectsOtherSchemes() {
        DownloadPolicy policy = DownloadPolicy.builder()
                .allowedSchemes(Set.of("https"))
                .build();

        ProviderException exception = assertThrows(ProviderException.class,
                () -> policy.check(URI.create("http://example.com/file.png")));
        assertEquals(ProviderFailure.Category.INVALID_REQUEST,
                exception.failure().category());
        assertEquals("download-rejected", exception.failure().code());
        assertEquals("Download rejected: URI scheme 'http' is not allowed",
                exception.failure().message());
    }

    @Test
    void hostRestrictionSupportsExactAndWildcardEntries() {
        DownloadPolicy policy = DownloadPolicy.builder()
                .allowedHosts(Set.of("127.0.0.1", "*.example.com"))
                .build();

        assertDoesNotThrow(() -> policy.check(URI.create("http://127.0.0.1:8080/file.png")));
        assertDoesNotThrow(() -> policy.check(URI.create("https://example.com/file.png")));
        assertDoesNotThrow(() -> policy.check(URI.create("https://cdn.example.com/file.png")));

        ProviderException exception = assertThrows(ProviderException.class,
                () -> policy.check(URI.create("https://evil.example.net/file.png")));
        assertEquals("download-rejected", exception.failure().code());
        assertEquals("Download rejected: host 'evil.example.net' is not allowed",
                exception.failure().message());

        assertThrows(ProviderException.class,
                () -> policy.check(URI.create("http:///file.png")));
    }

    @Test
    void builderRejectsMissingSchemesAndNonPositiveSize() {
        assertThrows(IllegalArgumentException.class,
                () -> DownloadPolicy.builder().allowedSchemes(Set.of()).build());
        assertThrows(IllegalArgumentException.class,
                () -> DownloadPolicy.builder().maxBytes(0).build());
        assertThrows(IllegalArgumentException.class,
                () -> DownloadPolicy.builder().maxBytes(-1).build());
        assertThrows(IllegalArgumentException.class,
                () -> DownloadPolicy.builder().maxApiResponseBytes(0).build());
        assertThrows(IllegalArgumentException.class,
                () -> DownloadPolicy.builder().maxApiResponseBytes(-1).build());
    }
}