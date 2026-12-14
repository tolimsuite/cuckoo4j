package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Small JDK HttpClient wrapper shared by provider adapters.
 *
 * <p>API calls and downloads are both bounded by a {@link DownloadPolicy}. API requests validate
 * the request URI and the final URI after redirects against the configured scheme and host rules,
 * and JSON response bodies are read with the configured API response size limit. Downloads are
 * streaming and bounded by the download size limit; the response body is written to a temporary
 * sibling file and moved into place atomically, so a failed or oversized download never leaves a
 * partial artifact behind.</p>
 *
 * <p>An optional {@link EgressPolicy} can reject destinations before a request is sent. When the
 * policy requests redirect validation, this client disables reliance on automatic redirects,
 * validates every hop and strips {@code Authorization}, {@code Cookie} and
 * {@code Proxy-Authorization} headers on cross-origin redirects. The supplied
 * {@link HttpClient} must then be configured with {@link HttpClient.Redirect#NEVER}; the provider
 * configuration enforces that relationship for its own client construction.</p>
 */
public final class JsonHttpClient {

    /** Default per-request timeout, three minutes. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(180);

    private static final int ERROR_BODY_LIMIT = 8192;
    private static final int MAX_REDIRECTS = 5;
    private static final Set<String> RESTRICTED_HEADERS = Set.of(
            "connection", "content-length", "expect", "host", "upgrade");
    private static final Set<String> CREDENTIAL_HEADERS = Set.of(
            "authorization", "cookie", "proxy-authorization");
    private static final Set<String> ENTITY_HEADERS = Set.of("content-type");

    private final HttpClient httpClient;
    private final Duration timeout;
    private final DownloadPolicy apiPolicy;
    private final EgressPolicy egressPolicy;

    /**
     * Creates a client with redirect following, a twenty-second connect timeout and the
     * {@link #DEFAULT_TIMEOUT default request timeout}.
     */
    public JsonHttpClient() {
        this(HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build(), DEFAULT_TIMEOUT);
    }

    /**
     * Creates a client with the default request timeout.
     *
     * @param httpClient caller-configured HTTP client
     */
    public JsonHttpClient(HttpClient httpClient) {
        this(httpClient, DEFAULT_TIMEOUT);
    }

    /**
     * @param httpClient caller-configured HTTP client
     * @param timeout    per-request timeout
     */
    public JsonHttpClient(HttpClient httpClient, Duration timeout) {
        this(httpClient, timeout, DownloadPolicy.defaults());
    }

    /**
     * @param httpClient caller-configured HTTP client
     * @param timeout    per-request timeout
     * @param apiPolicy  policy applied to API request URIs and JSON response sizes
     */
    public JsonHttpClient(HttpClient httpClient, Duration timeout, DownloadPolicy apiPolicy) {
        this(httpClient, timeout, apiPolicy, NetworkEgressPolicy.allowAll());
    }

    /**
     * @param httpClient   caller-configured HTTP client
     * @param timeout      per-request timeout
     * @param apiPolicy    policy applied to API request URIs and JSON response sizes
     * @param egressPolicy destination policy checked before every request and redirect hop
     */
    public JsonHttpClient(
            HttpClient httpClient,
            Duration timeout,
            DownloadPolicy apiPolicy,
            EgressPolicy egressPolicy) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.apiPolicy = Objects.requireNonNull(apiPolicy, "apiPolicy");
        this.egressPolicy = Objects.requireNonNull(egressPolicy, "egressPolicy");
    }

    /**
     * Posts a JSON payload and requires a JSON response.
     *
     * @param uri     target URI
     * @param headers request headers
     * @param body    payload serialized with {@link JsonSupport}
     * @return the parsed response
     */
    public JsonNode postJson(URI uri, Map<String, String> headers, Object body) {
        HttpResult result = post(uri, headers, "application/json", JsonSupport.write(body));
        return requireJson(uri, result);
    }

    /**
     * Fetches a JSON document.
     *
     * @param uri     target URI
     * @param headers request headers
     * @return the parsed response
     */
    public JsonNode getJson(URI uri, Map<String, String> headers) {
        HttpResult result = get(uri, headers);
        return requireJson(uri, result);
    }

    /**
     * @param uri         target URI
     * @param headers     request headers
     * @param contentType request content type, may be blank
     * @param body        request body
     * @return the raw response
     */
    public HttpResult post(URI uri, Map<String, String> headers, String contentType, String body) {
        HttpRequest.Builder builder = request(uri).POST(HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null && !contentType.isBlank()) {
            builder.header("Content-Type", contentType);
        }
        applyHeaders(builder, headers);
        return send(builder.build());
    }

    /**
     * @param uri         target URI
     * @param headers     request headers
     * @param contentType request content type, may be blank
     * @param body        request body
     * @return the raw response
     */
    public HttpResult postBytes(URI uri, Map<String, String> headers, String contentType,
                                byte[] body) {
        HttpRequest.Builder builder = request(uri).POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (contentType != null && !contentType.isBlank()) {
            builder.header("Content-Type", contentType);
        }
        applyHeaders(builder, headers);
        return send(builder.build());
    }

    /**
     * @param uri     target URI
     * @param headers request headers
     * @return the raw response
     */
    public HttpResult get(URI uri, Map<String, String> headers) {
        HttpRequest.Builder builder = request(uri).GET();
        applyHeaders(builder, headers);
        return send(builder.build());
    }

    /**
     * Downloads a file with the default download policy.
     *
     * @param uri     source URI
     * @param target  destination file
     * @param headers request headers
     * @return the written file
     */
    public Path download(URI uri, Path target, Map<String, String> headers) {
        return download(uri, target, headers, DownloadPolicy.defaults());
    }

    /**
     * Downloads a file with streaming size enforcement and an atomic move into place.
     *
     * @param uri     source URI
     * @param target  destination file
     * @param headers request headers
     * @param policy  download policy checked before the request, after redirects and while
     *                streaming
     * @return the written file
     */
    public Path download(URI uri, Path target, Map<String, String> headers, DownloadPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        policy.check(uri);
        Path absolute = target.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        Path temp = null;
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            temp = Files.createTempFile(parent, "download-", ".part");
            HttpResponse<InputStream> response = sendStreaming(uri, headers, policy);
            try (InputStream body = response.body()) {
                checkRedirectTarget(response, policy);
                if (!successful(response.statusCode())) {
                    String error = readErrorBody(body);
                    throw new ProviderException(HttpErrors.map(response.statusCode(), error,
                            response.headers().firstValue("x-request-id").orElse("")));
                }
                checkDeclaredLength(response, policy);
                copyLimited(body, temp, policy);
            }
            ArtifactFiles.moveIntoPlace(temp, absolute);
            return absolute;
        } catch (IOException exception) {
            deleteQuietly(temp);
            throw new ProviderException(HttpErrors.network(
                    "Failed to download from " + safeUri(uri) + ": " + exception.getMessage(),
                    exception), exception);
        } catch (InterruptedException exception) {
            deleteQuietly(temp);
            Thread.currentThread().interrupt();
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.CANCELED, "interrupted",
                    "Interrupted while downloading from " + safeUri(uri)), exception);
        } catch (RuntimeException exception) {
            deleteQuietly(temp);
            throw exception;
        }
    }

    /**
     * Downloads response bytes into memory with streaming size enforcement. Intended for bounded
     * reference assets; large artifacts should use {@link #download(URI, Path, Map, DownloadPolicy)}
     * instead.
     *
     * @param uri     source URI
     * @param headers request headers
     * @param policy  download policy
     * @return the response body
     */
    public byte[] downloadBytes(URI uri, Map<String, String> headers, DownloadPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        policy.check(uri);
        try {
            HttpResponse<InputStream> response = sendStreaming(uri, headers, policy);
            try (InputStream input = response.body()) {
                checkRedirectTarget(response, policy);
                if (!successful(response.statusCode())) {
                    String error = readErrorBody(input);
                    throw new ProviderException(HttpErrors.map(response.statusCode(), error,
                            response.headers().firstValue("x-request-id").orElse("")));
                }
                checkDeclaredLength(response, policy);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                long total = 0;
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > policy.maxBytes()) {
                        throw tooLarge(policy);
                    }
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        } catch (IOException exception) {
            throw new ProviderException(HttpErrors.network(
                    "Failed to download from " + safeUri(uri) + ": " + exception.getMessage(),
                    exception), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.CANCELED, "interrupted",
                    "Interrupted while downloading from " + safeUri(uri)), exception);
        }
    }

    private HttpResponse<InputStream> sendStreaming(
            URI uri, Map<String, String> headers, DownloadPolicy policy)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = request(uri).GET();
        applyHeaders(builder, headers);
        return sendFollowing(builder.build(), policy::check);
    }

    private void checkRedirectTarget(HttpResponse<?> response, DownloadPolicy policy) {
        URI effective = response.uri();
        if (effective != null) {
            policy.check(effective);
            egressPolicy.check(effective);
        }
    }

    private static void checkDeclaredLength(HttpResponse<?> response, DownloadPolicy policy) {
        String value = response.headers().firstValue("Content-Length").orElse("");
        if (value.isBlank()) {
            return;
        }
        try {
            if (Long.parseLong(value.trim()) > policy.maxBytes()) {
                throw tooLarge(policy);
            }
        } catch (NumberFormatException ignored) {
            // A malformed Content-Length is treated as unknown; streaming enforcement still applies.
        }
    }

    private static void copyLimited(InputStream input, Path target, DownloadPolicy policy)
            throws IOException {
        long total = 0;
        try (OutputStream output = Files.newOutputStream(target,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > policy.maxBytes()) {
                    throw tooLarge(policy);
                }
                output.write(buffer, 0, read);
            }
        }
    }

    private static String readErrorBody(InputStream input) {
        try {
            return new String(input.readNBytes(ERROR_BODY_LIMIT), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "";
        }
    }

    private static boolean successful(int status) {
        return status >= 200 && status < 300;
    }

    private static ProviderException tooLarge(DownloadPolicy policy) {
        return new ProviderException(ProviderFailure.of(
                ProviderFailure.Category.INVALID_REQUEST, "download-too-large",
                "Download exceeds the configured limit of " + policy.maxBytes() + " bytes"));
    }

    private static String safeUri(URI uri) {
        if (uri == null) {
            return "<unknown>";
        }
        StringBuilder value = new StringBuilder();
        if (uri.getScheme() != null) {
            value.append(uri.getScheme()).append("://");
        }
        if (uri.getHost() != null) {
            value.append(uri.getHost());
        }
        if (uri.getPort() >= 0) {
            value.append(':').append(uri.getPort());
        }
        if (uri.getPath() != null) {
            value.append(uri.getPath());
        }
        return value.isEmpty() ? "<unknown>" : value.toString();
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best effort cleanup; the original failure is more relevant.
        }
    }

    private HttpResponse<InputStream> sendFollowing(
            HttpRequest initial, Consumer<URI> uriValidator)
            throws IOException, InterruptedException {
        HttpRequest current = initial;
        int redirects = 0;
        while (true) {
            validateDestination(current.uri(), uriValidator);
            HttpResponse<InputStream> response = httpClient.send(current,
                    HttpResponse.BodyHandlers.ofInputStream());
            if (!egressPolicy.requiresRedirectValidation() || !isRedirect(response.statusCode())) {
                return response;
            }
            String location = response.headers().firstValue("Location").orElse("");
            if (location.isBlank()) {
                return response;
            }
            response.body().close();
            if (++redirects > MAX_REDIRECTS) {
                throw invalidRedirect("Too many redirects for " + safeUri(initial.uri()));
            }
            URI target;
            try {
                target = current.uri().resolve(location.trim());
            } catch (IllegalArgumentException exception) {
                throw invalidRedirect("Invalid redirect target from " + safeUri(current.uri()));
            }
            validateDestination(target, uriValidator);
            try {
                current = redirectRequest(current, target, response.statusCode());
            } catch (IllegalArgumentException exception) {
                throw invalidRedirect("Invalid redirect target " + safeUri(target));
            }
        }
    }

    private void validateDestination(URI uri, Consumer<URI> uriValidator) {
        uriValidator.accept(uri);
        egressPolicy.check(uri);
    }

    private HttpRequest redirectRequest(HttpRequest request, URI target, int status) {
        String method = request.method().toUpperCase(Locale.ROOT);
        boolean switchToGet = status == 303
                ? !method.equals("HEAD")
                : (status == 301 || status == 302)
                        && !method.equals("GET") && !method.equals("HEAD");
        HttpRequest.Builder builder = HttpRequest.newBuilder(target).timeout(timeout);
        if (switchToGet) {
            builder.GET();
        } else {
            builder.method(method, request.bodyPublisher()
                    .orElseGet(HttpRequest.BodyPublishers::noBody));
        }
        copyRedirectHeaders(request.headers(), builder, sameOrigin(request.uri(), target),
                switchToGet);
        return builder.build();
    }

    private static void copyRedirectHeaders(
            HttpHeaders headers, HttpRequest.Builder builder, boolean sameOrigin, boolean switchToGet) {
        for (Map.Entry<String, List<String>> entry : headers.map().entrySet()) {
            String name = entry.getKey();
            String normalized = name.toLowerCase(Locale.ROOT);
            if (RESTRICTED_HEADERS.contains(normalized)
                    || (switchToGet && ENTITY_HEADERS.contains(normalized))
                    || (!sameOrigin && CREDENTIAL_HEADERS.contains(normalized))) {
                continue;
            }
            for (String value : entry.getValue()) {
                builder.header(name, value);
            }
        }
    }

    private static boolean sameOrigin(URI first, URI second) {
        return first.getScheme() != null && second.getScheme() != null
                && first.getHost() != null && second.getHost() != null
                && first.getScheme().equalsIgnoreCase(second.getScheme())
                && first.getHost().equalsIgnoreCase(second.getHost())
                && effectivePort(first) == effectivePort(second);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303
                || status == 307 || status == 308;
    }

    private static ProviderException invalidRedirect(String message) {
        return new ProviderException(ProviderFailure.of(
                ProviderFailure.Category.INVALID_REQUEST, "invalid-redirect", message));
    }

    private HttpResult send(HttpRequest request) {
        try {
            HttpResponse<InputStream> response = sendFollowing(request, apiPolicy::checkEndpoint);
            try (InputStream body = response.body()) {
                if (response.uri() != null) {
                    apiPolicy.checkEndpoint(response.uri());
                    egressPolicy.check(response.uri());
                }
                return new HttpResult(response.statusCode(), response.headers(),
                        readLimited(body, apiPolicy.maxApiResponseBytes(), "response-too-large",
                                "Provider response exceeds the configured limit of "
                                        + apiPolicy.maxApiResponseBytes() + " bytes"));
            }
        } catch (IOException exception) {
            throw new ProviderException(HttpErrors.network(
                    "HTTP request to " + safeUri(request.uri()) + " failed: "
                            + exception.getMessage(), exception), exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.CANCELED, "interrupted",
                    "Interrupted during HTTP request to " + safeUri(request.uri())), exception);
        }
    }

    private static byte[] readLimited(InputStream input, long maxBytes, String code,
                                      String message) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        long total = 0;
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new ProviderException(ProviderFailure.of(
                        ProviderFailure.Category.INVALID_REQUEST, code, message));
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private JsonNode requireJson(URI uri, HttpResult result) {
        if (!result.successful()) {
            String requestId = result.header("x-request-id");
            throw new ProviderException(HttpErrors.map(
                    result.statusCode(), result.bodyAsString(), requestId));
        }
        String body = result.bodyAsString();
        if (body.isBlank()) {
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.INVALID_REQUEST, "empty-response",
                    "Provider returned an empty response for " + safeUri(uri)));
        }
        return JsonSupport.parse(body);
    }

    private HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Accept", "application/json")
                .header("User-Agent", "cuckoo4j/0.1");
    }

    private static void applyHeaders(HttpRequest.Builder builder, Map<String, String> headers) {
        if (headers == null) {
            return;
        }
        headers.forEach((name, value) -> {
            if (name != null && value != null && !name.isBlank()) {
                builder.header(name, value);
            }
        });
    }
}
