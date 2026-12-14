package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable outbound HTTP restrictions applied to provider API control endpoints, artifact
 * downloads and every HTTP(S) reference URI.
 *
 * <p>The policy limits the accepted URI schemes, the accepted hosts, the maximum number of bytes
 * read from a download and the maximum size of a JSON API response. Host entries are matched
 * case-insensitively; an entry starting with {@code *.} also matches every subdomain, and the bare
 * suffix itself. An empty host set disables host filtering, which is the default for compatibility.
 * The default scheme set is {@code http} and {@code https}; the default download limit is
 * {@value #DEFAULT_MAX_BYTES} bytes and the default API response limit is
 * {@value #DEFAULT_MAX_API_RESPONSE_BYTES} bytes.</p>
 *
 * <p>This policy inspects URI text only and does not resolve DNS. Use an
 * {@link EgressPolicy}, typically {@link NetworkEgressPolicy#publicOnly()}, to reject host names
 * that resolve to private or reserved addresses.</p>
 *
 * <p>Because the same host allowlist applies to API control endpoints, an application that
 * restricts {@link Builder#allowedHosts(Set) allowedHosts} must include the provider gateway host
 * as well as every artifact download host. Rejections surface as
 * {@link ProviderFailure.Category#INVALID_REQUEST} failures with the codes
 * {@code endpoint-rejected}, {@code download-rejected}, {@code download-too-large} and
 * {@code response-too-large}. Size enforcement for downloads is streaming: a response is aborted as
 * soon as it exceeds the limit, even when the server omits {@code Content-Length}.</p>
 */
public final class DownloadPolicy {

    /** Default maximum artifact size in bytes, 512 MiB. */
    public static final long DEFAULT_MAX_BYTES = 512L * 1024L * 1024L;

    /** Default maximum JSON API response size in bytes, 64 MiB. */
    public static final long DEFAULT_MAX_API_RESPONSE_BYTES = 64L * 1024L * 1024L;

    private static final DownloadPolicy DEFAULTS = builder().build();

    private final Set<String> allowedSchemes;
    private final Set<String> allowedHosts;
    private final long maxBytes;
    private final long maxApiResponseBytes;

    private DownloadPolicy(Builder builder) {
        this.allowedSchemes = normalizeSchemes(builder.allowedSchemes);
        this.allowedHosts = normalizeHosts(builder.allowedHosts);
        if (builder.maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        if (builder.maxApiResponseBytes <= 0) {
            throw new IllegalArgumentException("maxApiResponseBytes must be positive");
        }
        this.maxBytes = builder.maxBytes;
        this.maxApiResponseBytes = builder.maxApiResponseBytes;
    }

    /**
     * @return the default policy: HTTP and HTTPS, unrestricted hosts, {@value #DEFAULT_MAX_BYTES}
     *         bytes
     */
    public static DownloadPolicy defaults() {
        return DEFAULTS;
    }

    /**
     * @return a new builder with the documented defaults
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return the unmodifiable lower-case set of accepted URI schemes
     */
    public Set<String> allowedSchemes() {
        return allowedSchemes;
    }

    /**
     * @return the unmodifiable lower-case set of accepted host patterns; empty means any host
     */
    public Set<String> allowedHosts() {
        return allowedHosts;
    }

    /**
     * @return the maximum number of bytes accepted from a single download
     */
    public long maxBytes() {
        return maxBytes;
    }

    /**
     * @return the maximum number of bytes accepted from a JSON API response
     */
    public long maxApiResponseBytes() {
        return maxApiResponseBytes;
    }

    /**
     * Validates a download or HTTP reference URI against the scheme and host rules. Size limits are
     * enforced while streaming the response body.
     *
     * @param uri URI to validate
     * @throws ProviderException with code {@code download-rejected} when the URI is not permitted
     */
    public void check(URI uri) {
        String violation = violation(uri);
        if (violation != null) {
            throw rejected("Download rejected: " + violation);
        }
    }

    /**
     * Validates an API control endpoint URI against the same scheme and host rules.
     *
     * @param uri API endpoint URI to validate
     * @throws ProviderException with code {@code endpoint-rejected} when the URI is not permitted
     */
    public void checkEndpoint(URI uri) {
        String violation = violation(uri);
        if (violation != null) {
            throw endpointRejected("Endpoint rejected: " + violation);
        }
    }

    private String violation(URI uri) {
        Objects.requireNonNull(uri, "uri");
        String scheme = uri.getScheme();
        if (scheme == null || !allowedSchemes.contains(scheme.toLowerCase(Locale.ROOT))) {
            return "URI scheme '" + safeScheme(scheme) + "' is not allowed";
        }
        if (allowedHosts.isEmpty()) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "URI must contain a host";
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        for (String pattern : allowedHosts) {
            if (matchesHost(normalized, pattern)) {
                return null;
            }
        }
        return "host '" + normalized + "' is not allowed";
    }

    /**
     * @param scheme scheme to report
     * @return the lower-case scheme, or {@code "<missing>"}
     */
    static String safeScheme(String scheme) {
        return scheme == null || scheme.isBlank() ? "<missing>" : scheme.toLowerCase(Locale.ROOT);
    }

    private static boolean matchesHost(String host, String pattern) {
        if (!pattern.startsWith("*.")) {
            return host.equals(pattern);
        }
        String suffix = pattern.substring(2);
        return host.equals(suffix) || host.endsWith("." + suffix);
    }

    private static Set<String> normalizeSchemes(Set<String> values) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : values == null ? Set.<String>of() : values) {
            if (value != null && !value.isBlank()) {
                normalized.add(value.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("allowedSchemes must contain at least one scheme");
        }
        return Collections.unmodifiableSet(normalized);
    }

    private static Set<String> normalizeHosts(Set<String> values) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : values == null ? Set.<String>of() : values) {
            if (value != null && !value.isBlank()) {
                normalized.add(value.trim().toLowerCase(Locale.ROOT));
            }
        }
        return normalized.isEmpty()
                ? Set.of()
                : Collections.unmodifiableSet(normalized);
    }

    private static ProviderException rejected(String message) {
        return new ProviderException(ProviderFailure.of(
                ProviderFailure.Category.INVALID_REQUEST, "download-rejected", message));
    }

    private static ProviderException endpointRejected(String message) {
        return new ProviderException(ProviderFailure.of(
                ProviderFailure.Category.INVALID_REQUEST, "endpoint-rejected", message));
    }

    /**
     * Fluent builder for {@link DownloadPolicy}.
     */
    public static final class Builder {

        private Set<String> allowedSchemes = Set.of("http", "https");
        private Set<String> allowedHosts = Set.of();
        private long maxBytes = DEFAULT_MAX_BYTES;
        private long maxApiResponseBytes = DEFAULT_MAX_API_RESPONSE_BYTES;

        private Builder() {
        }

        /**
         * Restricts downloads to the supplied URI schemes.
         *
         * @param value schemes such as {@code http} and {@code https}, must not be empty
         * @return this builder
         */
        public Builder allowedSchemes(Set<String> value) {
            this.allowedSchemes = value;
            return this;
        }

        /**
         * Restricts downloads to the supplied hosts. An entry may start with {@code *.} to accept
         * the bare suffix and every subdomain. An empty set disables host filtering.
         *
         * @param value host patterns, may be {@code null} or empty for unrestricted hosts
         * @return this builder
         */
        public Builder allowedHosts(Set<String> value) {
            this.allowedHosts = value;
            return this;
        }

        /**
         * Sets the streaming size limit for a single download.
         *
         * @param value positive maximum number of bytes; defaults to {@value #DEFAULT_MAX_BYTES}
         * @return this builder
         */
        public Builder maxBytes(long value) {
            this.maxBytes = value;
            return this;
        }

        /**
         * Sets the maximum size of a JSON API control response. The limit is applied by the shared
         * HTTP client before the response is parsed.
         *
         * @param value positive maximum number of bytes; defaults to
         *              {@value #DEFAULT_MAX_API_RESPONSE_BYTES}
         * @return this builder
         */
        public Builder maxApiResponseBytes(long value) {
            this.maxApiResponseBytes = value;
            return this;
        }

        /**
         * @return the immutable download policy
         * @throws IllegalArgumentException if no scheme is configured or a size limit is not
         *                                  positive
         */
        public DownloadPolicy build() {
            return new DownloadPolicy(this);
        }
    }
}
