package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Immutable configuration for {@link OpenAiCompatibleProvider}.
 *
 * <p>The API key and the developer-supplied {@link #models() models} are mandatory. The adapter
 * never ships a built-in model catalog: every model the endpoint exposes must be declared together
 * with its modalities, capabilities and {@link cn.tolim.cuckoo4j.contract.capability.CostProfile}.
 * Each declared model must use the configured {@link #providerId() provider id}.</p>
 *
 * <p>The provider id defaults to {@value #DEFAULT_PROVIDER_ID} and the display name defaults to
 * {@value #DEFAULT_DISPLAY_NAME}; both may be changed to describe a gateway, proxy or
 * vendor-branded OpenAI-compatible endpoint. Optional {@link #additionalHeaders() additional
 * headers} can carry gateway credentials, routing metadata or vendor-specific authentication
 * headers.</p>
 *
 * <p>The base URL may point at any OpenAI-compatible endpoint, for example a local gateway or a
 * test double. A trailing slash is removed automatically. The output directory is only needed when
 * generated media has to be downloaded, but is required for video, image and audio generation.</p>
 *
 * <p>Credentials come either from {@link Builder#apiKey(String) a raw API key} or from a
 * developer-supplied {@link SecretProvider} plus {@link Builder#secretName(String) secret name}.
 * The latter is resolved every time request headers are built, so rotated secrets are picked up
 * without rebuilding the provider. Endpoint layout, asynchronous protocols, an optional
 * {@link AssetUploader} with its protocol field, a negative-prompt field name, the
 * {@link DownloadPolicy}, the {@link EgressPolicy}, the HTTP client and the asynchronous executor
 * are all developer configuration; the adapter supplies no vendor-specific endpoints or payload
 * field names beyond the documented generic defaults. Egress defaults to
 * {@link NetworkEgressPolicy#allowAll()} so local gateways remain usable; a public-only deployment
 * should opt into {@link NetworkEgressPolicy#publicOnly()} and also enforce network policy at its
 * proxy or firewall.</p>
 */
public final class OpenAiCompatibleConfig {

    /** Default provider identifier, {@value}. */
    public static final String DEFAULT_PROVIDER_ID = "openai-compatible";

    /** Default human-readable provider name, {@value}. */
    public static final String DEFAULT_DISPLAY_NAME = "OpenAI-compatible";

    private final String providerId;
    private final String displayName;
    private final String apiKey;
    private final SecretProvider secretProvider;
    private final String secretName;
    private final String baseUrl;
    private final Path outputDirectory;
    private final List<ModelCapabilities> models;
    private final Map<String, String> additionalHeaders;
    private final Duration timeout;
    private final EndpointPaths endpointPaths;
    private final boolean imageEditingEnabled;
    private final AsyncTaskSpec asyncImage;
    private final AsyncTaskSpec asyncAudio;
    private final AssetUploader assetUploader;
    private final String referenceUrlsField;
    private final String negativePromptField;
    private final DownloadPolicy downloadPolicy;
    private final EgressPolicy egressPolicy;
    private final HttpClient httpClient;
    private final Executor asyncExecutor;

    private OpenAiCompatibleConfig(Builder builder) {
        this.providerId = requireText(builder.providerId, "providerId");
        this.displayName = requireText(builder.displayName, "displayName");
        String rawApiKey = builder.apiKey == null || builder.apiKey.isBlank()
                ? null
                : builder.apiKey.trim();
        if (rawApiKey == null && builder.secretProvider == null) {
            throw new IllegalArgumentException(
                    "apiKey or secretProvider with secretName must be configured");
        }
        if (rawApiKey != null && builder.secretProvider != null) {
            throw new IllegalArgumentException(
                    "apiKey and secretProvider are mutually exclusive");
        }
        if (builder.secretProvider != null
                && (builder.secretName == null || builder.secretName.isBlank())) {
            throw new IllegalArgumentException(
                    "secretName must be configured when secretProvider is used");
        }
        if (builder.secretProvider == null
                && builder.secretName != null && !builder.secretName.isBlank()) {
            throw new IllegalArgumentException(
                    "secretProvider must be configured when secretName is used");
        }
        this.apiKey = rawApiKey;
        this.secretProvider = builder.secretProvider;
        this.secretName = builder.secretProvider == null
                ? null
                : builder.secretName.trim();
        this.baseUrl = normalizeBaseUrl(builder.baseUrl);
        this.outputDirectory = builder.outputDirectory == null
                ? null
                : builder.outputDirectory.toAbsolutePath().normalize();
        if (builder.models == null || builder.models.isEmpty()) {
            throw new IllegalArgumentException(
                    "models must contain at least one ModelCapabilities entry");
        }
        for (ModelCapabilities model : builder.models) {
            if (model == null) {
                throw new IllegalArgumentException("models must not contain null entries");
            }
            if (!providerId.equals(model.providerId())) {
                throw new IllegalArgumentException("Model " + model.modelId()
                        + " declares provider id " + model.providerId()
                        + " but this configuration uses " + providerId);
            }
        }
        this.models = List.copyOf(builder.models);
        Map<String, String> headers = new LinkedHashMap<>();
        if (builder.additionalHeaders != null) {
            builder.additionalHeaders.forEach((name, value) -> {
                if (name == null || name.isBlank()) {
                    throw new IllegalArgumentException(
                            "additionalHeaders must not contain blank header names");
                }
                if (value == null) {
                    throw new IllegalArgumentException(
                            "additionalHeaders value for " + name + " must not be null");
                }
                headers.put(name.trim(), value);
            });
        }
        this.additionalHeaders = headers.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(headers);
        this.timeout = builder.timeout;
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("timeout must be positive when configured");
        }
        this.endpointPaths = builder.endpointPaths == null
                ? EndpointPaths.defaults()
                : builder.endpointPaths;
        this.imageEditingEnabled = builder.imageEditingEnabled;
        this.asyncImage = builder.asyncImage;
        this.asyncAudio = builder.asyncAudio;
        validateAsyncPaths("asyncImage", asyncImage, endpointPaths.asyncImageSubmitPath(),
                endpointPaths.asyncImageFetchPathTemplate());
        validateAsyncPaths("asyncAudio", asyncAudio, endpointPaths.asyncTtsSubmitPath(),
                endpointPaths.asyncTtsFetchPathTemplate());
        this.assetUploader = builder.assetUploader;
        this.referenceUrlsField = normalizeOptionalField(builder.referenceUrlsField,
                "referenceUrlsField");
        this.negativePromptField = normalizeOptionalField(builder.negativePromptField,
                "negativePromptField");
        this.downloadPolicy = builder.downloadPolicy == null
                ? DownloadPolicy.defaults()
                : builder.downloadPolicy;
        this.egressPolicy = builder.egressPolicy == null
                ? NetworkEgressPolicy.allowAll()
                : builder.egressPolicy;
        if (this.egressPolicy.requiresRedirectValidation() && builder.httpClient != null) {
            throw new IllegalArgumentException(
                    "egressPolicy with redirect validation cannot be combined with a "
                            + "caller-supplied HttpClient; the adapter cannot guarantee that the "
                            + "supplied client disables automatic redirects");
        }
        this.httpClient = builder.httpClient;
        this.asyncExecutor = builder.asyncExecutor;
    }

    private static String normalizeOptionalField(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("cuckoo4j.")) {
            throw new IllegalArgumentException(name + " must be a protocol field name, not an "
                    + "adapter control option: " + value);
        }
        return trimmed;
    }

    private static void validateAsyncPaths(String name, AsyncTaskSpec spec,
                                           Optional<String> fallbackSubmit,
                                           Optional<String> fallbackFetch) {
        if (spec == null) {
            return;
        }
        if (spec.submitPath().isEmpty() && fallbackSubmit.isEmpty()) {
            throw new IllegalArgumentException(name
                    + " requires a submit path in AsyncTaskSpec or EndpointPaths");
        }
        if (spec.fetchPathTemplate().isEmpty() && fallbackFetch.isEmpty()) {
            throw new IllegalArgumentException(name
                    + " requires a fetch path template in AsyncTaskSpec or EndpointPaths");
        }
    }

    /**
     * Creates a configuration with an explicit base URL and the default provider identity.
     *
     * @param apiKey          API key, must not be blank
     * @param baseUrl         API base URL without a trailing slash
     * @param outputDirectory directory for downloaded media, may be {@code null} for embedding-only
     *                        use
     * @param models          models advertised by this provider, must not be empty
     * @return the configuration
     */
    public static OpenAiCompatibleConfig of(String apiKey, String baseUrl, Path outputDirectory,
                                  List<ModelCapabilities> models) {
        return builder().apiKey(apiKey).baseUrl(baseUrl).outputDirectory(outputDirectory)
                .models(models).build();
    }

    /**
     * @return a new builder with the documented protocol defaults and no models
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return the configured provider id, {@value #DEFAULT_PROVIDER_ID} by default
     */
    public String providerId() {
        return providerId;
    }

    /**
     * @return the configured display name, {@value #DEFAULT_DISPLAY_NAME} by default
     */
    public String displayName() {
        return displayName;
    }

    /**
     * @return the raw API key, or {@code null} when a {@link SecretProvider} is configured
     */
    public String apiKey() {
        return apiKey;
    }

    /**
     * @return the developer-supplied secret resolver, or {@code null} when a raw API key is used
     */
    public SecretProvider secretProvider() {
        return secretProvider;
    }

    /**
     * @return the secret name passed to {@link #secretProvider()}, or {@code null}
     */
    public String secretName() {
        return secretName;
    }

    /**
     * @return the configured API base URL without a trailing slash
     */
    public String baseUrl() {
        return baseUrl;
    }

    /**
     * @return the absolute output directory, or {@code null} when downloads are not configured
     */
    public Path outputDirectory() {
        return outputDirectory;
    }

    /**
     * @return the unmodifiable developer-supplied models advertised by the provider
     */
    public List<ModelCapabilities> models() {
        return models;
    }

    /**
     * @return the unmodifiable additional HTTP headers sent with every provider request
     */
    public Map<String, String> additionalHeaders() {
        return additionalHeaders;
    }

    /**
     * @return the request timeout, or {@code null} to use the shared HTTP client default
     */
    public Duration timeout() {
        return timeout;
    }

    /**
     * @return the endpoint path configuration, {@link EndpointPaths#defaults()} by default
     */
    public EndpointPaths endpointPaths() {
        return endpointPaths;
    }

    /**
     * @return whether image requests carrying references use the multipart edit endpoint
     */
    public boolean imageEditingEnabled() {
        return imageEditingEnabled;
    }

    /**
     * @return the asynchronous image protocol, or {@code null} when image generation is synchronous
     */
    public AsyncTaskSpec asyncImage() {
        return asyncImage;
    }

    /**
     * @return the asynchronous speech protocol, or {@code null} when speech is synchronous
     */
    public AsyncTaskSpec asyncAudio() {
        return asyncAudio;
    }

    /**
     * @return the developer-supplied asset uploader, or {@code null} when none is configured
     */
    public AssetUploader assetUploader() {
        return assetUploader;
    }

    /**
     * @return the JSON array field that receives reference URLs, or {@code null} when references
     *         that must be published as URLs are not enabled globally
     */
    public String referenceUrlsField() {
        return referenceUrlsField;
    }

    /**
     * @return the JSON field that receives {@code negativePrompt}, or {@code null} when the
     *         protocol has no configured negative prompt field
     */
    public String negativePromptField() {
        return negativePromptField;
    }

    /**
     * @return the outbound HTTP restrictions applied to API endpoints, downloads and HTTP(S)
     *         references
     */
    public DownloadPolicy downloadPolicy() {
        return downloadPolicy;
    }

    /**
     * @return the destination policy applied to every API, download and reference request
     */
    public EgressPolicy egressPolicy() {
        return egressPolicy;
    }

    /**
     * @return the caller-supplied HTTP client, or {@code null} when the adapter builds its own
     */
    public HttpClient httpClient() {
        return httpClient;
    }

    /**
     * @return the executor used for asynchronous image and speech calls, or {@code null} when the
     *         shared daemon virtual-thread executor is used
     */
    public Executor asyncExecutor() {
        return asyncExecutor;
    }

    private static String normalizeBaseUrl(String value) {
        String trimmed = requireText(value, "baseUrl");
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("baseUrl must not be blank");
        }
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("baseUrl is not a valid URI: " + value, exception);
        }
        String scheme = uri.getScheme();
        if (scheme == null
                || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("baseUrl must use http or https: " + value);
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("baseUrl must contain a host: " + value);
        }
        return trimmed;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }

    /**
     * Fluent builder for {@link OpenAiCompatibleConfig}.
     */
    public static final class Builder {

        private String providerId = DEFAULT_PROVIDER_ID;
        private String displayName = DEFAULT_DISPLAY_NAME;
        private String apiKey;
        private SecretProvider secretProvider;
        private String secretName;
        private String baseUrl;
        private Path outputDirectory;
        private List<ModelCapabilities> models;
        private Map<String, String> additionalHeaders = Map.of();
        private Duration timeout;
        private EndpointPaths endpointPaths;
        private boolean imageEditingEnabled = true;
        private AsyncTaskSpec asyncImage;
        private AsyncTaskSpec asyncAudio;
        private AssetUploader assetUploader;
        private String referenceUrlsField;
        private String negativePromptField;
        private DownloadPolicy downloadPolicy;
        private EgressPolicy egressPolicy;
        private HttpClient httpClient;
        private Executor asyncExecutor;

        private Builder() {
        }

        /**
         * Sets the provider identifier recorded in capabilities and generation tasks.
         *
         * @param value provider id, must not be blank; defaults to
         *              {@value OpenAiCompatibleConfig#DEFAULT_PROVIDER_ID}
         * @return this builder
         */
        public Builder providerId(String value) {
            this.providerId = value;
            return this;
        }

        /**
         * Sets the human-readable provider name.
         *
         * @param value display name, must not be blank; defaults to
         *              {@value OpenAiCompatibleConfig#DEFAULT_DISPLAY_NAME}
         * @return this builder
         */
        public Builder displayName(String value) {
            this.displayName = value;
            return this;
        }

        /**
         * Sets the raw API key. Configure either this value or
         * {@link #secretProvider(SecretProvider) secretProvider} together with
         * {@link #secretName(String) secretName}, never both.
         *
         * @param value API key, must not be blank at build time
         * @return this builder
         */
        public Builder apiKey(String value) {
            this.apiKey = value;
            return this;
        }

        /**
         * Sets the secret resolver used to obtain the API key at request time.
         *
         * @param value secret resolver, or {@code null} to use {@link #apiKey(String)}
         * @return this builder
         */
        public Builder secretProvider(SecretProvider value) {
            this.secretProvider = value;
            return this;
        }

        /**
         * Sets the secret name passed to the configured {@link SecretProvider}.
         *
         * @param value secret name, required when a secret provider is configured
         * @return this builder
         */
        public Builder secretName(String value) {
            this.secretName = value;
            return this;
        }

        /**
         * Sets the mandatory API base URL; a trailing slash is normalized away at build time.
         *
         * @param value base URL
         * @return this builder
         */
        public Builder baseUrl(String value) {
            this.baseUrl = value;
            return this;
        }

        /**
         * Sets the directory that receives downloaded video, image and audio artifacts.
         *
         * @param value output directory, may be {@code null} for embedding-only use
         * @return this builder
         */
        public Builder outputDirectory(Path value) {
            this.outputDirectory = value;
            return this;
        }

        /**
         * Sets the models advertised by this provider. At least one model is required, and every
         * model's {@link ModelCapabilities#providerId() provider id} must equal the configured
         * provider id. Each model carries its own modalities, capabilities, cost profile and
         * attributes.
         *
         * @param value developer-supplied models, must not be {@code null} or empty at build time
         * @return this builder
         */
        public Builder models(List<ModelCapabilities> value) {
            this.models = value;
            return this;
        }

        /**
         * Sets extra HTTP headers sent with every provider request, for example gateway API keys,
         * routing hints or proxy metadata. A header named {@code Authorization} replaces the
         * default bearer header generated from {@link #apiKey(String) apiKey}.
         *
         * @param value additional headers, may be {@code null} for none
         * @return this builder
         */
        public Builder additionalHeaders(Map<String, String> value) {
            this.additionalHeaders = value;
            return this;
        }

        /**
         * Sets the per-request HTTP timeout. When omitted the shared client default applies.
         *
         * @param value positive timeout, or {@code null} for the default
         * @return this builder
         */
        public Builder timeout(Duration value) {
            this.timeout = value;
            return this;
        }

        /**
         * Overrides endpoint paths and templates. Unset values keep the documentation defaults.
         *
         * @param value endpoint paths, or {@code null} for {@link EndpointPaths#defaults()}
         * @return this builder
         */
        public Builder endpointPaths(EndpointPaths value) {
            this.endpointPaths = value;
            return this;
        }

        /**
         * Enables or disables the multipart image edit flow used when an image request carries
         * references. Enabled by default.
         *
         * @param value {@code true} to send referenced images to the edit endpoint
         * @return this builder
         */
        public Builder imageEditingEnabled(boolean value) {
            this.imageEditingEnabled = value;
            return this;
        }

        /**
         * Enables asynchronous image generation and describes how to submit, poll and extract the
         * result. Submit and fetch paths may be supplied here or through
         * {@link EndpointPaths.Builder#asyncImageSubmitPath(String) EndpointPaths}.
         *
         * @param value asynchronous image protocol, or {@code null} for synchronous generation
         * @return this builder
         */
        public Builder asyncImage(AsyncTaskSpec value) {
            this.asyncImage = value;
            return this;
        }

        /**
         * Enables asynchronous speech synthesis and describes how to submit, poll and extract the
         * result. Submit and fetch paths may be supplied here or through
         * {@link EndpointPaths.Builder#asyncTtsSubmitPath(String) EndpointPaths}.
         *
         * @param value asynchronous speech protocol, or {@code null} for synchronous synthesis
         * @return this builder
         */
        public Builder asyncAudio(AsyncTaskSpec value) {
            this.asyncAudio = value;
            return this;
        }

        /**
         * Sets the uploader used to publish local reference assets when a protocol requires URLs.
         * The adapter ships no storage implementation.
         *
         * @param value asset uploader, or {@code null} when no local reference uploads are needed
         * @return this builder
         */
        public Builder assetUploader(AssetUploader value) {
            this.assetUploader = value;
            return this;
        }

        /**
         * Sets the protocol JSON array field that receives reference URLs published by
         * {@link #assetUploader(AssetUploader)}. Once configured, every request carrying local
         * references publishes them automatically; a request-level
         * {@code providerOptions["cuckoo4j.referenceUrlsField"]} overrides this default.
         *
         * @param value protocol field name, or {@code null} to require per-request configuration
         * @return this builder
         */
        public Builder referenceUrlsField(String value) {
            this.referenceUrlsField = value;
            return this;
        }

        /**
         * Sets the protocol JSON field that receives a request's {@code negativePrompt}. The
         * adapter never invents a default field name because OpenAI-compatible gateways differ.
         *
         * @param value protocol field name, or {@code null} to omit negative prompts
         * @return this builder
         */
        public Builder negativePromptField(String value) {
            this.negativePromptField = value;
            return this;
        }

        /**
         * Sets the outbound restrictions applied to API control endpoints, artifact downloads and
         * HTTP(S) references.
         *
         * @param value download policy, or {@code null} for {@link DownloadPolicy#defaults()}
         * @return this builder
         */
        public Builder downloadPolicy(DownloadPolicy value) {
            this.downloadPolicy = value;
            return this;
        }

        /**
         * Sets the destination policy applied to every API, download and reference request. The
         * default is {@link NetworkEgressPolicy#allowAll()} for compatibility with local
         * gateways. {@link NetworkEgressPolicy#publicOnly()} resolves every host and rejects
         * private, loopback, link-local and otherwise reserved addresses. A policy that requires
         * redirect validation cannot be combined with {@link #httpClient(HttpClient)}, because
         * the adapter cannot guarantee that a caller-supplied client disables automatic redirects.
         *
         * @param value destination policy, or {@code null} for
         *              {@link NetworkEgressPolicy#allowAll()}
         * @return this builder
         */
        public Builder egressPolicy(EgressPolicy value) {
            this.egressPolicy = value;
            return this;
        }

        /**
         * Supplies a caller-configured HTTP client, for example to control TLS trust, proxies or
         * redirect behaviour. The adapter never rebuilds or replaces the supplied client.
         *
         * @param value HTTP client, or {@code null} to let the adapter build its own
         * @return this builder
         */
        public Builder httpClient(HttpClient value) {
            this.httpClient = value;
            return this;
        }

        /**
         * Sets the executor used to run asynchronous image and speech calls. When omitted the
         * provider uses a shared daemon virtual-thread executor.
         *
         * @param value executor, or {@code null} for the shared daemon virtual-thread executor
         * @return this builder
         */
        public Builder asyncExecutor(Executor value) {
            this.asyncExecutor = value;
            return this;
        }

        /**
         * Validates the accumulated settings.
         *
         * @return the immutable configuration
         * @throws IllegalArgumentException if neither a raw API key nor a secret provider with a
         *                                  secret name is configured, both credential forms are
         *                                  supplied, the provider identity is blank, the base URL is
         *                                  invalid, the model list is empty, a model belongs to
         *                                  another provider, a header name is blank, the timeout is
         *                                  not positive, or an asynchronous specification lacks a
         *                                  submit path or fetch template
         */
        public OpenAiCompatibleConfig build() {
            return new OpenAiCompatibleConfig(this);
        }
    }
}
