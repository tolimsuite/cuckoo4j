package cn.tolim.cuckoo4j.provider;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.ProviderException;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.AudioGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingRequest;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingResult;
import cn.tolim.cuckoo4j.contract.generation.EmbeddingVector;
import cn.tolim.cuckoo4j.contract.generation.GenerationTask;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationRequest;
import cn.tolim.cuckoo4j.contract.generation.ImageGenerationResult;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.generation.ProviderFailure;
import cn.tolim.cuckoo4j.contract.generation.VideoGenerationRequest;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.provider.AudioProvider;
import cn.tolim.cuckoo4j.contract.provider.EmbeddingProvider;
import cn.tolim.cuckoo4j.contract.provider.ImageProvider;
import cn.tolim.cuckoo4j.contract.provider.VideoProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Generic OpenAI-compatible protocol adapter covering video, image, speech and embedding
 * endpoints.
 *
 * <p>The provider is a plain Java object and does not need Spring. Construct it directly with an
 * {@link OpenAiCompatibleConfig} and register it with the cuckoo4j pipeline or call the modality
 * methods yourself. The adapter advertises exactly the developer-supplied
 * {@link ModelCapabilities} from the configuration: it carries no built-in model catalog, model
 * ids, capability lists, prices or default voices, and it never constructs or modifies prompt
 * text. Every request uses the request's {@code modelId}; {@code providerOptions} entries are
 * merged into the protocol payload so gateways and proxies can pass additional fields. Keys
 * starting with {@code cuckoo4j.} are adapter controls and are not forwarded.</p>
 *
 * <p>Endpoint paths come from {@link EndpointPaths}. Image requests carrying references are sent
 * as multipart edits when {@link OpenAiCompatibleConfig#imageEditingEnabled()} is enabled.
 * Asynchronous image and speech protocols are described by {@link AsyncTaskSpec} and poll until
 * the configured success or failure status appears. Generated video, image and audio artifacts are
 * written atomically to the configured output directory and returned as local {@code file:}
 * artifacts with a SHA-256 attribute. All HTTP and task failures surface as
 * {@link ProviderException} with a normalized {@link ProviderFailure}; credentials resolved from a
 * {@link SecretProvider} and sensitive additional headers are redacted from error messages.</p>
 *
 * <p>When a protocol accepts references only as URLs, the adapter publishes local {@code file:}
 * references through the configured {@link AssetUploader}. The JSON array field that receives the
 * URLs is configured once with
 * {@link OpenAiCompatibleConfig.Builder#referenceUrlsField(String) referenceUrlsField}; a
 * request-level {@code cuckoo4j.referenceUrlsField} option overrides it. Without either setting,
 * references are ignored by video submission and rejected by asynchronous image and speech
 * submission.</p>
 *
 * <p>{@code negativePrompt} is sent only when the developer names the protocol field with
 * {@link OpenAiCompatibleConfig.Builder#negativePromptField(String) negativePromptField}; the
 * adapter has no vendor-specific implicit field name. Asynchronous image and speech generation is
 * exposed through {@link #generateAsync(ImageGenerationRequest)} and
 * {@link #generateAsync(AudioGenerationRequest)}, which run on the configured
 * {@link OpenAiCompatibleConfig#asyncExecutor() async executor}, or on a shared daemon
 * virtual-thread executor when none is configured.</p>
 */
public final class OpenAiCompatibleProvider
        implements VideoProvider, ImageProvider, AudioProvider, EmbeddingProvider {

    private static final String OPTION_REFERENCE_URLS_FIELD = "cuckoo4j.referenceUrlsField";
    private static final String CONTROL_OPTION_PREFIX = "cuckoo4j.";
    private static final Executor DEFAULT_ASYNC_EXECUTOR =
            Executors.newThreadPerTaskExecutor(
                    Thread.ofVirtual().name("cuckoo4j-async-", 0).factory());

    private final OpenAiCompatibleConfig config;
    private final JsonHttpClient client;
    private final List<ModelCapabilities> capabilities;
    private final Executor asyncExecutor;
    private final ConcurrentHashMap<String, VideoSubmission> videoSubmissions =
            new ConcurrentHashMap<>();
    private final ThreadLocal<String> resolvedSecret = new ThreadLocal<>();

    /**
     * Creates a provider from immutable configuration.
     *
     * @param config provider configuration carrying the developer-supplied models
     */
    public OpenAiCompatibleProvider(OpenAiCompatibleConfig config) {
        this.config = Objects.requireNonNull(config, "config");
        this.client = createClient(config);
        this.capabilities = config.models();
        this.asyncExecutor = config.asyncExecutor() == null
                ? DEFAULT_ASYNC_EXECUTOR
                : config.asyncExecutor();
    }

    /**
     * Convenience factory equivalent to {@code new OpenAiCompatibleProvider(config)}.
     *
     * @param config provider configuration carrying the developer-supplied models
     * @return a new provider
     */
    public static OpenAiCompatibleProvider of(OpenAiCompatibleConfig config) {
        return new OpenAiCompatibleProvider(config);
    }

    @Override
    public String providerId() {
        return config.providerId();
    }

    @Override
    public String displayName() {
        return config.displayName();
    }

    /**
     * @return exactly the models supplied through {@link OpenAiCompatibleConfig#models()}
     */
    @Override
    public List<ModelCapabilities> capabilities() {
        return capabilities;
    }

    /**
     * Reports whether any developer-supplied model supports the modality.
     *
     * @param modality modality to test
     * @return {@code true} when at least one configured model supports it
     */
    @Override
    public boolean supports(Modality modality) {
        return capabilities.stream().anyMatch(model -> model.supports(modality));
    }

    /**
     * Submits a text-to-video job using the configured submit path, the request's model id, prompt,
     * duration and resolution. No model-specific duration snapping or resolution mapping is
     * applied. The requested model, duration and format are remembered so later polls can build a
     * local artifact even when the provider response omits them.
     *
     * @param request normalized video request
     * @return the pending or running generation task
     */
    @Override
    public GenerationTask submit(VideoGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        try {
            ObjectNode payload = JsonSupport.object();
            mergeProviderOptions(payload, request.providerOptions());
            payload.put("model", request.modelId());
            payload.put("prompt", request.prompt());
            addNegativePrompt(payload, request.negativePrompt());
            payload.put("seconds", Long.toString(request.duration().getSeconds()));
            payload.put("size", request.format().resolution().toString());
            addReferenceUrls(payload, request.references(), request.providerOptions(), false);
            JsonNode response = client.postJson(uri(config.endpointPaths().videoSubmitPath()),
                    headers(), payload);
            String taskId = JsonSupport.firstText(response, "", "/id");
            if (taskId.isBlank()) {
                throw invalidResponse("OpenAI video submit response did not contain an id");
            }
            String rawStatus = JsonSupport.firstText(response, "queued", "/status");
            GenerationTask.Status status = videoStatus(rawStatus);
            if (status == GenerationTask.Status.FAILED
                    || status == GenerationTask.Status.CANCELED
                    || status == GenerationTask.Status.EXPIRED) {
                throw videoFailure(taskId, rawStatus, response, status);
            }
            VideoSubmission submission = new VideoSubmission(
                    request.modelId(), request.duration(), request.format().resolution(),
                    request.format().container(), Instant.now());
            videoSubmissions.put(taskId, submission);
            String modelId = JsonSupport.firstText(response, request.modelId(), "/model");
            if (status == GenerationTask.Status.SUCCEEDED) {
                return fetch(taskId);
            }
            return videoTask(taskId, modelId, status, videoMetadata(rawStatus, modelId, response),
                    List.of(), GenerationUsage.empty(), submission.submittedAt());
        } catch (ProviderException exception) {
            throw redact(exception);
        }
    }

    /**
     * Polls an OpenAI video job. A completed job downloads its content into the configured output
     * directory and returns a succeeded task with a local artifact; failed, cancelled and expired
     * jobs raise {@link ProviderException}.
     *
     * @param taskId provider task id returned by {@link #submit(VideoGenerationRequest)}
     * @return the current generation task
     */
    @Override
    public GenerationTask fetch(String taskId) {
        Objects.requireNonNull(taskId, "taskId");
        if (taskId.isBlank()) {
            throw new IllegalArgumentException("taskId must not be blank");
        }
        try {
            JsonNode response = client.getJson(videoUri(taskId), headers());
            VideoSubmission submission = videoSubmissions.get(taskId);
            String rawStatus = JsonSupport.firstText(response, "", "/status");
            GenerationTask.Status status = videoStatus(rawStatus);
            String modelId = JsonSupport.firstText(response,
                    submission == null ? "" : submission.modelId(), "/model");
            Instant submittedAt = submission == null ? Instant.now() : submission.submittedAt();
            if (status.terminal()) {
                forgetVideoSubmission(taskId, submission);
            }
            if (status == GenerationTask.Status.FAILED
                    || status == GenerationTask.Status.CANCELED
                    || status == GenerationTask.Status.EXPIRED) {
                throw videoFailure(taskId, rawStatus, response, status);
            }
            if (status == GenerationTask.Status.SUCCEEDED) {
                Duration duration = submission == null
                        ? responseSeconds(response)
                        : submission.duration();
                Resolution resolution = resolution(response, submission);
                Path file = downloadVideo(taskId, submission);
                Duration artifactDuration = duration == null || duration.isZero() ? null : duration;
                MediaArtifact artifact = ProviderFiles.video(file, artifactDuration, resolution,
                        ArtifactFiles.checksumAttributes(file));
                return videoTask(taskId, modelId, status, videoMetadata(rawStatus, modelId, response),
                        List.of(artifact),
                        GenerationUsage.video(duration == null ? Duration.ZERO : duration),
                        submittedAt);
            }
            return videoTask(taskId, modelId, status, videoMetadata(rawStatus, modelId, response),
                    List.of(), GenerationUsage.empty(), submittedAt);
        } catch (ProviderException exception) {
            throw redact(exception);
        }
    }

    /**
     * Generates one or more images using the request's exact resolution, or the
     * {@code providerOptions["size"]} value when supplied. Requests carrying references use the
     * multipart edit endpoint when image editing is enabled. When an asynchronous image
     * specification is configured, the adapter submits a job, polls it and returns the downloaded
     * or decoded artifacts through the normal synchronous result. Base64 payloads are decoded
     * locally; URL payloads are downloaded under the configured {@link DownloadPolicy}.
     *
     * @param request normalized image request
     * @return generated images with their local file artifacts
     */
    @Override
    public ImageGenerationResult generate(ImageGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        try {
            Path directory = requireOutputDirectory();
            int count = request.format().count();
            Resolution requestedResolution = request.format().resolution();
            String sizeOverride = providerOption(request.providerOptions(), "size");
            String size = sizeOverride == null ? requestedResolution.toString() : sizeOverride;
            Resolution resolution = parseResolution(size, requestedResolution);
            String extension = imageExtension(request.format().container());
            String mimeType = imageMimeType(extension);
            AsyncTaskSpec async = config.asyncImage();
            if (async != null) {
                return generateAsyncImage(request, async, directory, size, count, extension,
                        mimeType, resolution);
            }
            if (!request.references().isEmpty()) {
                return generateEditedImage(request, directory, size, count, extension, mimeType,
                        resolution);
            }
            ObjectNode payload = imageGenerationPayload(request, size, count);
            JsonNode response = client.postJson(uri(config.endpointPaths().imageGenerationPath()),
                    headers(), payload);
            List<ImagePayload> payloads = imagePayloads(response);
            List<MediaArtifact> images = createImageArtifacts(payloads, directory, extension,
                    mimeType, resolution);
            return imageResult(images, size, request.modelId(), Map.of());
        } catch (ProviderException exception) {
            throw redact(exception);
        }
    }

    /**
     * Generates images asynchronously on the configured executor. The returned future completes
     * with the same result as {@link #generate(ImageGenerationRequest)}; synchronous and
     * asynchronous provider protocols are both supported without blocking the calling thread.
     *
     * @param request normalized image request
     * @return a future completed with the generated images
     */
    @Override
    public CompletableFuture<ImageGenerationResult> generateAsync(ImageGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(() -> generate(request), asyncExecutor);
    }

    /**
     * Synthesizes speech and writes the raw provider response to the output directory. The voice
     * comes from {@link AudioFormat#voiceId()} or {@code providerOptions["voice"]}; requests that
     * supply neither fail with {@link ProviderFailure.Category#INVALID_REQUEST}. When an
     * asynchronous speech specification is configured, the adapter submits a job, polls it and
     * returns the downloaded or decoded artifact through the normal synchronous result.
     *
     * @param request normalized speech request
     * @return the local audio artifact
     */
    @Override
    public AudioGenerationResult generate(AudioGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        try {
            Path directory = requireOutputDirectory();
            AudioFormat format = request.format();
            String responseFormat = audioResponseFormat(format.container());
            String voice = requireVoice(request);
            AsyncTaskSpec async = config.asyncAudio();
            if (async != null) {
                return generateAsyncAudio(request, async, directory, responseFormat, voice);
            }
            ObjectNode payload = audioPayload(request, format, responseFormat, voice);
            HttpResult result = client.post(uri(config.endpointPaths().audioSpeechPath()),
                    headers(), "application/json", JsonSupport.write(payload));
            if (!result.successful()) {
                throw new ProviderException(HttpErrors.map(result.statusCode(),
                        result.bodyAsString(), result.header("x-request-id")));
            }
            Path file = ArtifactFiles.writeBytes(
                    ArtifactFiles.outputFile(directory, "media-speech", responseFormat),
                    result.body());
            MediaArtifact artifact = ProviderFiles.audio(
                    file, audioMimeType(responseFormat), request.targetDuration(),
                    ArtifactFiles.checksumAttributes(file));
            Map<String, String> metadata = new LinkedHashMap<>();
            metadata.put("voice", voice);
            metadata.put("responseFormat", responseFormat);
            return new AudioGenerationResult(artifact,
                    GenerationUsage.audio(request.targetDuration(), request.text().length()),
                    metadata);
        } catch (ProviderException exception) {
            throw redact(exception);
        }
    }

    /**
     * Synthesizes speech asynchronously on the configured executor. The returned future completes
     * with the same result as {@link #generate(AudioGenerationRequest)}; synchronous and
     * asynchronous provider protocols are both supported without blocking the calling thread.
     *
     * @param request normalized speech request
     * @return a future completed with the generated audio
     */
    @Override
    public CompletableFuture<AudioGenerationResult> generateAsync(AudioGenerationRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(() -> generate(request), asyncExecutor);
    }

    /**
     * Creates embeddings for every requested text, preserving the provider's index order. The
     * request's model id, input texts, dimensions and distance-metric selection are sent as-is.
     *
     * @param request normalized embedding request
     * @return vectors in input-text order
     */
    @Override
    public EmbeddingResult embed(EmbeddingRequest request) {
        Objects.requireNonNull(request, "request");
        try {
            ObjectNode payload = JsonSupport.object();
            mergeProviderOptions(payload, request.providerOptions());
            payload.put("model", request.modelId());
            ArrayNode input = payload.putArray("input");
            for (String text : request.texts()) {
                input.add(text);
            }
            payload.put("dimensions", request.dimensions());
            payload.put("encoding_format", "float");
            JsonNode response = client.postJson(uri(config.endpointPaths().embeddingsPath()),
                    headers(), payload);
            JsonNode data = response.path("data");
            if (!data.isArray() || data.isEmpty()) {
                throw invalidResponse("OpenAI embedding response did not contain any vectors");
            }
            int expected = request.texts().size();
            if (data.size() != expected) {
                throw invalidResponse("OpenAI embedding response contained " + data.size()
                        + " vectors for " + expected + " texts");
            }
            JsonNode[] slots = new JsonNode[expected];
            for (int position = 0; position < data.size(); position++) {
                JsonNode item = data.get(position);
                int index = JsonSupport.intValue(item, "/index", position);
                if (index < 0 || index >= expected) {
                    throw invalidResponse("OpenAI embedding index " + index + " is out of range");
                }
                if (slots[index] != null) {
                    throw invalidResponse("OpenAI embedding response repeated index " + index);
                }
                slots[index] = item;
            }
            List<EmbeddingVector> vectors = new ArrayList<>(expected);
            for (int index = 0; index < expected; index++) {
                JsonNode item = slots[index];
                if (item == null) {
                    throw invalidResponse("OpenAI embedding response omitted index " + index);
                }
                vectors.add(new EmbeddingVector(
                        request.texts().get(index), embeddingValues(item, index)));
            }
            int tokens = JsonSupport.intValue(response, "/usage/input_tokens",
                    JsonSupport.intValue(response, "/usage/prompt_tokens", 0));
            Map<String, String> metadata = new LinkedHashMap<>();
            metadata.put("model", request.modelId());
            metadata.put("encodingFormat", "float");
            return new EmbeddingResult(vectors, GenerationUsage.embedding(tokens), metadata);
        } catch (ProviderException exception) {
            throw redact(exception);
        }
    }

    private static JsonHttpClient createClient(OpenAiCompatibleConfig config) {
        Duration timeout = config.timeout();
        HttpClient httpClient = config.httpClient();
        Duration effectiveTimeout = timeout == null ? JsonHttpClient.DEFAULT_TIMEOUT : timeout;
        if (httpClient != null) {
            return new JsonHttpClient(httpClient, effectiveTimeout, config.downloadPolicy(),
                    config.egressPolicy());
        }
        Duration connectTimeout = effectiveTimeout.compareTo(Duration.ofSeconds(20)) < 0
                ? effectiveTimeout
                : Duration.ofSeconds(20);
        HttpClient.Redirect redirects = config.egressPolicy().requiresRedirectValidation()
                ? HttpClient.Redirect.NEVER
                : HttpClient.Redirect.NORMAL;
        return new JsonHttpClient(HttpClient.newBuilder()
                .followRedirects(redirects)
                .connectTimeout(connectTimeout)
                .build(), effectiveTimeout, config.downloadPolicy(), config.egressPolicy());
    }

    private ImageGenerationResult generateAsyncImage(ImageGenerationRequest request,
                                                     AsyncTaskSpec spec, Path directory,
                                                     String size, int count, String extension,
                                                     String mimeType, Resolution resolution) {
        ObjectNode payload = imageGenerationPayload(request, size, count);
        addReferenceUrls(payload, request.references(), request.providerOptions(), true);
        String submitPath = spec.effectiveSubmitPath(
                config.endpointPaths().asyncImageSubmitPath());
        String fetchTemplate = spec.effectiveFetchPathTemplate(
                config.endpointPaths().asyncImageFetchPathTemplate());
        AsyncOutcome outcome = submitAndPoll(spec, submitPath, fetchTemplate, payload, "image");
        List<ImagePayload> payloads = asyncImagePayloads(outcome.response(), spec);
        List<MediaArtifact> images = createImageArtifacts(payloads, directory, extension, mimeType,
                resolution);
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("size", size);
        metadata.put("model", request.modelId());
        metadata.put("taskId", outcome.taskId());
        return imageResult(images, size, request.modelId(), metadata);
    }

    private ImageGenerationResult generateEditedImage(ImageGenerationRequest request,
                                                      Path directory, String size, int count,
                                                      String extension, String mimeType,
                                                      Resolution resolution) {
        if (!config.imageEditingEnabled()) {
            throw invalidRequest("image-edit-disabled",
                    "Image requests with references require image editing, but it is disabled");
        }
        List<MediaReference> imageReferences = request.references().stream()
                .filter(reference -> reference.role().isImage())
                .toList();
        if (imageReferences.isEmpty()) {
            throw invalidRequest("image-reference-required",
                    "Image edit requests must contain at least one image reference");
        }
        MultipartBody body = new MultipartBody();
        body.text("model", request.modelId());
        body.text("prompt", request.prompt());
        if (config.negativePromptField() != null && !request.negativePrompt().isBlank()) {
            body.text(config.negativePromptField(), request.negativePrompt());
        }
        body.text("size", size);
        body.text("n", Integer.toString(count));
        body.text("response_format", "b64_json");
        for (int index = 0; index < imageReferences.size(); index++) {
            ReferenceBytes reference = readReference(imageReferences.get(index), index + 1);
            body.file("image", reference.filename(), reference.contentType(), reference.bytes());
        }
        HttpResult result = client.postBytes(uri(config.endpointPaths().imageEditPath()),
                headers(), body.contentType(), body.bytes());
        if (!result.successful()) {
            throw new ProviderException(HttpErrors.map(result.statusCode(),
                    result.bodyAsString(), result.header("x-request-id")));
        }
        if (result.bodyAsString().isBlank()) {
            throw invalidResponse("OpenAI image edit response was empty");
        }
        JsonNode response = JsonSupport.parse(result.bodyAsString());
        List<ImagePayload> payloads = imagePayloads(response);
        List<MediaArtifact> images = createImageArtifacts(payloads, directory, extension,
                mimeType, resolution);
        return imageResult(images, size, request.modelId(), Map.of());
    }

    private AudioGenerationResult generateAsyncAudio(AudioGenerationRequest request,
                                                     AsyncTaskSpec spec, Path directory,
                                                     String responseFormat, String voice) {
        AudioFormat format = request.format();
        ObjectNode payload = audioPayload(request, format, responseFormat, voice);
        addReferenceUrls(payload, request.references(), request.providerOptions(), true);
        String submitPath = spec.effectiveSubmitPath(config.endpointPaths().asyncTtsSubmitPath());
        String fetchTemplate = spec.effectiveFetchPathTemplate(
                config.endpointPaths().asyncTtsFetchPathTemplate());
        AsyncOutcome outcome = submitAndPoll(spec, submitPath, fetchTemplate, payload, "audio");
        List<String> base64Values = pointerValues(outcome.response(), spec.resultBase64Pointer());
        List<String> urlValues = pointerValues(outcome.response(), spec.resultUrlPointer());
        Path file;
        if (!base64Values.isEmpty()) {
            file = ArtifactFiles.writeBase64(directory, "media-speech", responseFormat,
                    base64Values.get(0));
        } else if (!urlValues.isEmpty()) {
            URI resultUri = parseUri(urlValues.get(0));
            config.downloadPolicy().check(resultUri);
            file = ArtifactFiles.download(client, resultUri, directory, "media-speech",
                    responseFormat, downloadHeaders(resultUri), config.downloadPolicy());
        } else {
            throw invalidResponse("Asynchronous audio task " + outcome.taskId()
                    + " contained no result url or base64 payload");
        }
        MediaArtifact artifact = ProviderFiles.audio(file, audioMimeType(responseFormat),
                request.targetDuration(), ArtifactFiles.checksumAttributes(file));
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("voice", voice);
        metadata.put("responseFormat", responseFormat);
        metadata.put("taskId", outcome.taskId());
        return new AudioGenerationResult(artifact,
                GenerationUsage.audio(request.targetDuration(), request.text().length()),
                metadata);
    }

    private AsyncOutcome submitAndPoll(AsyncTaskSpec spec, String submitPath,
                                       String fetchTemplate, ObjectNode payload,
                                       String operation) {
        Instant started = Instant.now();
        JsonNode submit = client.postJson(uri(submitPath), headers(), payload);
        String taskId = JsonSupport.text(submit, spec.taskIdPointer(), "");
        if (taskId.isBlank()) {
            throw invalidResponse("Asynchronous " + operation + " submit response did not contain"
                    + " a task id at " + spec.taskIdPointer());
        }
        Instant deadline = started.plus(spec.timeout());
        while (true) {
            JsonNode response = client.getJson(templateUri(fetchTemplate, taskId), headers());
            String rawStatus = JsonSupport.text(response, spec.statusPointer(), "");
            if (spec.isSuccess(rawStatus)) {
                return new AsyncOutcome(taskId, response);
            }
            if (spec.isFailure(rawStatus)) {
                throw asyncFailure(operation, taskId, rawStatus, response);
            }
            Instant now = Instant.now();
            if (!now.isBefore(deadline)) {
                throw new ProviderException(ProviderFailure.of(
                        ProviderFailure.Category.TIMEOUT, "async-timeout",
                        "Asynchronous " + operation + " task " + taskId
                                + " did not finish within " + spec.timeout()));
            }
            long remaining = Math.max(1L, Duration.between(now, deadline).toMillis());
            long sleepMillis = Math.max(1L, Math.min(spec.pollInterval().toMillis(), remaining));
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new ProviderException(ProviderFailure.of(
                        ProviderFailure.Category.CANCELED, "interrupted",
                        "Interrupted while polling asynchronous " + operation + " task " + taskId));
            }
        }
    }

    private ProviderException asyncFailure(String operation, String taskId, String rawStatus,
                                           JsonNode response) {
        String normalizedStatus = rawStatus == null ? "" : rawStatus.trim().toLowerCase(Locale.ROOT);
        String code = JsonSupport.firstText(response,
                "async_" + normalizedStatus,
                "/error/code", "/error/type", "/code");
        String message = JsonSupport.firstText(response,
                "Asynchronous " + operation + " task " + taskId
                        + " ended with status " + rawStatus,
                "/error/message", "/message");
        ProviderFailure.Category category;
        if (normalizedStatus.contains("cancel")) {
            category = ProviderFailure.Category.CANCELED;
        } else if (normalizedStatus.contains("expire")) {
            category = ProviderFailure.Category.TIMEOUT;
        } else {
            category = taskFailureCategory(code, message);
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("taskId", taskId);
        details.put("status", rawStatus == null ? "" : rawStatus);
        return new ProviderException(new ProviderFailure(category, code, message,
                category == ProviderFailure.Category.TIMEOUT, "", details));
    }

    private ObjectNode imageGenerationPayload(ImageGenerationRequest request, String size,
                                              int count) {
        ObjectNode payload = JsonSupport.object();
        mergeProviderOptions(payload, request.providerOptions());
        payload.put("model", request.modelId());
        payload.put("prompt", request.prompt());
        addNegativePrompt(payload, request.negativePrompt());
        payload.put("size", size);
        payload.put("n", count);
        payload.put("response_format", "b64_json");
        return payload;
    }

    private void addNegativePrompt(ObjectNode payload, String negativePrompt) {
        if (negativePrompt == null || negativePrompt.isBlank()
                || config.negativePromptField() == null) {
            return;
        }
        payload.put(config.negativePromptField(), negativePrompt);
    }

    private ObjectNode audioPayload(AudioGenerationRequest request, AudioFormat format,
                                    String responseFormat, String voice) {
        ObjectNode payload = JsonSupport.object();
        mergeProviderOptions(payload, request.providerOptions());
        payload.put("model", request.modelId());
        payload.put("input", request.text());
        payload.put("voice", voice);
        payload.put("response_format", responseFormat);
        payload.put("speed", format.speed());
        return payload;
    }

    private static String requireVoice(AudioGenerationRequest request) {
        String voice = request.format().voiceId();
        if (voice == null || voice.isBlank()) {
            voice = providerOption(request.providerOptions(), "voice");
        }
        if (voice == null) {
            throw invalidRequest("voice-required",
                    "Audio requests must provide AudioFormat.voiceId or providerOptions[\"voice\"]");
        }
        return voice;
    }

    private ImageGenerationResult imageResult(List<MediaArtifact> images, String size,
                                             String modelId, Map<String, String> extraMetadata) {
        Map<String, String> metadata = new LinkedHashMap<>(extraMetadata);
        metadata.put("size", size);
        metadata.put("model", modelId);
        return new ImageGenerationResult(images, GenerationUsage.image(images.size()), metadata);
    }

    private List<ImagePayload> imagePayloads(JsonNode response) {
        JsonNode data = response.path("data");
        if (!data.isArray() || data.isEmpty()) {
            throw invalidResponse("OpenAI image response did not contain any images");
        }
        List<ImagePayload> payloads = new ArrayList<>(data.size());
        for (int index = 0; index < data.size(); index++) {
            JsonNode item = data.get(index);
            String base64 = JsonSupport.text(item, "/b64_json", "");
            String url = JsonSupport.text(item, "/url", "");
            if (base64.isBlank() && url.isBlank()) {
                throw invalidResponse("OpenAI image response item " + index
                        + " contained neither b64_json nor url");
            }
            Map<String, String> attributes = new LinkedHashMap<>();
            String revisedPrompt = JsonSupport.text(item, "/revised_prompt", "");
            if (!revisedPrompt.isBlank()) {
                attributes.put("revised_prompt", revisedPrompt);
            }
            payloads.add(new ImagePayload(base64, url, attributes));
        }
        return payloads;
    }

    private List<ImagePayload> asyncImagePayloads(JsonNode response, AsyncTaskSpec spec) {
        List<String> base64Values = pointerValues(response, spec.resultBase64Pointer());
        List<String> urlValues = pointerValues(response, spec.resultUrlPointer());
        List<ImagePayload> payloads = new ArrayList<>();
        if (!base64Values.isEmpty()) {
            for (String value : base64Values) {
                payloads.add(new ImagePayload(value, "", Map.of()));
            }
        } else if (!urlValues.isEmpty()) {
            for (String value : urlValues) {
                payloads.add(new ImagePayload("", value, Map.of()));
            }
        } else {
            throw invalidResponse(
                    "Asynchronous image task contained no result url or base64 payload");
        }
        return payloads;
    }

    private List<MediaArtifact> createImageArtifacts(List<ImagePayload> payloads, Path directory,
                                                     String extension, String mimeType,
                                                     Resolution resolution) {
        List<MediaArtifact> images = new ArrayList<>(payloads.size());
        for (int index = 0; index < payloads.size(); index++) {
            ImagePayload payload = payloads.get(index);
            String prefix = "media-image-" + (index + 1);
            Path file;
            if (!payload.base64().isBlank()) {
                file = ArtifactFiles.writeBase64(directory, prefix, extension, payload.base64());
            } else {
                URI uri = parseUri(payload.url());
                config.downloadPolicy().check(uri);
                file = ArtifactFiles.download(client, uri, directory, prefix, extension,
                        downloadHeaders(uri), config.downloadPolicy());
            }
            Map<String, String> attributes = new LinkedHashMap<>(payload.attributes());
            attributes.put(ArtifactFiles.SHA256_ATTRIBUTE, ArtifactFiles.sha256Hex(file));
            images.add(new MediaArtifact(file.toAbsolutePath().toUri(), Modality.IMAGE, mimeType,
                    Optional.empty(), Optional.ofNullable(resolution),
                    ArtifactFiles.size(file), attributes));
        }
        return images;
    }

    private static List<String> pointerValues(JsonNode response, Optional<String> pointer) {
        if (response == null || pointer.isEmpty()) {
            return List.of();
        }
        JsonNode value = response.at(pointer.get());
        if (value.isTextual()) {
            String text = value.asText();
            return text.isBlank() ? List.of() : List.of(text);
        }
        if (value.isArray()) {
            List<String> values = new ArrayList<>(value.size());
            for (JsonNode item : value) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    values.add(item.asText());
                }
            }
            return values;
        }
        return List.of();
    }

    private ReferenceBytes readReference(MediaReference reference, int index) {
        URI location = reference.location();
        String scheme = location.getScheme() == null
                ? ""
                : location.getScheme().toLowerCase(Locale.ROOT);
        String mimeType = reference.mimeType();
        String filename = "reference-" + index + "." + ArtifactFiles.extensionForMime(mimeType);
        if ("file".equals(scheme)) {
            Path path;
            try {
                path = Path.of(location);
            } catch (IllegalArgumentException exception) {
                throw invalidRequest("invalid-reference",
                        "Reference " + reference.id() + " is not a readable local file");
            }
            if (!Files.isRegularFile(path)) {
                throw invalidRequest("invalid-reference",
                        "Reference " + reference.id() + " does not exist or is not a file");
            }
            try {
                return new ReferenceBytes(Files.readAllBytes(path), filename, mimeType);
            } catch (IOException exception) {
                throw invalidRequest("invalid-reference",
                        "Reference " + reference.id() + " could not be read");
            }
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            config.downloadPolicy().check(location);
            byte[] bytes = client.downloadBytes(location, downloadHeaders(location),
                    config.downloadPolicy());
            return new ReferenceBytes(bytes, filename, mimeType);
        }
        throw invalidRequest("unsupported-reference-scheme",
                "Reference " + reference.id() + " uses unsupported URI scheme '"
                        + DownloadPolicy.safeScheme(location.getScheme()) + "'");
    }

    private void addReferenceUrls(ObjectNode payload, List<MediaReference> references,
                                  Map<String, String> options, boolean failWhenUnconfigured) {
        if (references == null || references.isEmpty()) {
            return;
        }
        String field = providerOption(options, OPTION_REFERENCE_URLS_FIELD);
        if (field == null) {
            field = config.referenceUrlsField();
        }
        if (field == null) {
            if (failWhenUnconfigured) {
                throw invalidRequest("reference-url-field-required",
                        "This protocol requires reference URLs; configure "
                                + "OpenAiCompatibleConfig.referenceUrlsField or set providerOptions[\""
                                + OPTION_REFERENCE_URLS_FIELD + "\"] to the payload field name");
            }
            return;
        }
        ArrayNode urls = payload.putArray(field);
        for (MediaReference reference : references) {
            urls.add(resolveReferenceUrl(reference).toString());
        }
    }

    private URI resolveReferenceUrl(MediaReference reference) {
        URI location = reference.location();
        String scheme = location.getScheme() == null
                ? ""
                : location.getScheme().toLowerCase(Locale.ROOT);
        if ("http".equals(scheme) || "https".equals(scheme)) {
            config.downloadPolicy().check(location);
            return location;
        }
        if ("file".equals(scheme)) {
            AssetUploader uploader = config.assetUploader();
            if (uploader == null) {
                throw invalidRequest("asset-uploader-required",
                        "Reference " + reference.id() + " is a local file but no AssetUploader is"
                                + " configured; configure OpenAiCompatibleConfig.assetUploader");
            }
            URI uploaded = uploader.upload(location, reference.mimeType(), config.providerId());
            String uploadedScheme = uploaded == null || uploaded.getScheme() == null
                    ? ""
                    : uploaded.getScheme().toLowerCase(Locale.ROOT);
            if (!"http".equals(uploadedScheme) && !"https".equals(uploadedScheme)) {
                throw invalidRequest("asset-uploader-invalid",
                        "AssetUploader did not return an HTTP(S) URI for reference "
                                + reference.id());
            }
            config.downloadPolicy().check(uploaded);
            return uploaded;
        }
        throw invalidRequest("unsupported-reference-scheme",
                "Reference " + reference.id() + " uses unsupported URI scheme '"
                        + DownloadPolicy.safeScheme(location.getScheme()) + "'");
    }

    private static URI parseUri(String value) {
        try {
            return URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw invalidResponse("Provider response contained an invalid url");
        }
    }

    private Path downloadVideo(String taskId, VideoSubmission submission) {
        Path directory = requireOutputDirectory();
        String extension = submission == null || submission.container().isBlank()
                ? "mp4"
                : ArtifactFiles.sanitize(submission.container());
        Path target = ArtifactFiles.outputFile(directory, "media-video", extension);
        URI uri = videoContentUri(taskId);
        config.downloadPolicy().check(uri);
        return client.download(uri, target, headers(), config.downloadPolicy());
    }

    private void forgetVideoSubmission(String taskId, VideoSubmission submission) {
        if (submission != null) {
            videoSubmissions.remove(taskId, submission);
        }
    }

    private ProviderException videoFailure(String taskId, String rawStatus, JsonNode response,
                                           GenerationTask.Status status) {
        String code = JsonSupport.firstText(response,
                "video_" + status.name().toLowerCase(Locale.ROOT),
                "/error/code", "/error/type", "/code");
        String message = JsonSupport.firstText(response,
                "Video task " + taskId + " ended with status " + rawStatus,
                "/error/message", "/message");
        ProviderFailure.Category category = switch (status) {
            case CANCELED -> ProviderFailure.Category.CANCELED;
            case EXPIRED -> ProviderFailure.Category.TIMEOUT;
            default -> taskFailureCategory(code, message);
        };
        Map<String, String> details = new LinkedHashMap<>();
        details.put("taskId", taskId);
        details.put("status", rawStatus == null ? "" : rawStatus);
        return new ProviderException(new ProviderFailure(category, code, message,
                category == ProviderFailure.Category.TIMEOUT, "", details));
    }

    private static ProviderFailure.Category taskFailureCategory(String code, String message) {
        String combined = ((code == null ? "" : code) + " " + (message == null ? "" : message))
                .toLowerCase(Locale.ROOT);
        if (combined.contains("content policy") || combined.contains("moderation")
                || combined.contains("sensitive") || combined.contains("审核")
                || combined.contains("违规") || combined.contains("risk_control")) {
            return ProviderFailure.Category.CONTENT_POLICY;
        }
        if (combined.contains("invalid") || combined.contains("unprocessable")) {
            return ProviderFailure.Category.INVALID_REQUEST;
        }
        return ProviderFailure.Category.UNKNOWN;
    }

    private GenerationTask videoTask(String taskId, String modelId,
                                      GenerationTask.Status status,
                                      Map<String, String> metadata,
                                      List<MediaArtifact> artifacts,
                                      GenerationUsage usage,
                                      Instant submittedAt) {
        return new GenerationTask(taskId, config.providerId(), modelId, Modality.VIDEO, status,
                artifacts, usage, Optional.empty(), submittedAt, Instant.now(), metadata);
    }

    private static Map<String, String> videoMetadata(String rawStatus, String modelId,
                                                     JsonNode response) {
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("status", rawStatus == null ? "" : rawStatus);
        metadata.put("model", modelId);
        String progress = JsonSupport.text(response, "/progress", "");
        if (!progress.isBlank()) {
            metadata.put("progress", progress);
        }
        return metadata;
    }

    private static GenerationTask.Status videoStatus(String rawStatus) {
        String value = rawStatus == null ? "" : rawStatus.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "completed", "succeeded", "success" -> GenerationTask.Status.SUCCEEDED;
            case "failed", "error" -> GenerationTask.Status.FAILED;
            case "cancelled", "canceled" -> GenerationTask.Status.CANCELED;
            case "expired" -> GenerationTask.Status.EXPIRED;
            case "in_progress", "processing", "running" -> GenerationTask.Status.RUNNING;
            default -> GenerationTask.Status.PENDING;
        };
    }

    private static Duration responseSeconds(JsonNode response) {
        JsonNode node = response.at("/seconds");
        if (node.isNumber()) {
            return Duration.ofSeconds(node.asLong());
        }
        if (node.isTextual() && !node.asText().isBlank()) {
            try {
                return Duration.ofSeconds(Long.parseLong(node.asText().trim()));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Resolution resolution(JsonNode response, VideoSubmission submission) {
        String size = JsonSupport.text(response, "/size", "");
        if (!size.isBlank()) {
            try {
                return Resolution.parse(size);
            } catch (IllegalArgumentException ignored) {
                // Fall through to the remembered request resolution.
            }
        }
        return submission == null ? null : submission.resolution();
    }

    private static Resolution parseResolution(String size, Resolution fallback) {
        try {
            return Resolution.parse(size);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private static String imageExtension(String container) {
        String value = container == null ? "png" : container.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return "png";
        }
        return switch (value) {
            case "jpeg", "jpg" -> "jpg";
            default -> ArtifactFiles.sanitize(value);
        };
    }

    private static String imageMimeType(String extension) {
        return switch (extension) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            case "png" -> "image/png";
            default -> "image/" + extension;
        };
    }

    private static String audioResponseFormat(String container) {
        String value = container == null ? "" : container.trim().toLowerCase(Locale.ROOT);
        return value.isEmpty() ? "wav" : value;
    }

    private static String audioMimeType(String format) {
        return switch (format) {
            case "wav", "wave" -> "audio/wav";
            case "opus" -> "audio/opus";
            case "flac" -> "audio/flac";
            case "aac" -> "audio/aac";
            case "mp3", "mpeg" -> "audio/mpeg";
            default -> "application/octet-stream";
        };
    }

    private static float[] embeddingValues(JsonNode item, int index) {
        JsonNode values = item.path("embedding");
        if (!values.isArray() || values.isEmpty()) {
            throw invalidResponse("OpenAI embedding item " + index + " contained no values");
        }
        float[] vector = new float[values.size()];
        for (int position = 0; position < values.size(); position++) {
            vector[position] = (float) values.get(position).asDouble();
        }
        return vector;
    }

    private Path requireOutputDirectory() {
        Path directory = config.outputDirectory();
        if (directory == null) {
            throw new IllegalStateException(
                    "OpenAiCompatibleConfig.outputDirectory is required to download generated media");
        }
        return directory;
    }

    private String resolveApiKey() {
        SecretProvider secretProvider = config.secretProvider();
        if (secretProvider == null) {
            return config.apiKey();
        }
        String value;
        try {
            value = secretProvider.resolve(config.secretName());
        } catch (RuntimeException exception) {
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.AUTHENTICATION, "secret-resolution-failed",
                    "SecretProvider failed to resolve secret '" + config.secretName() + "'"));
        }
        if (value == null || value.isBlank()) {
            throw new ProviderException(ProviderFailure.of(
                    ProviderFailure.Category.AUTHENTICATION, "secret-unavailable",
                    "SecretProvider returned no value for secret '" + config.secretName() + "'"));
        }
        resolvedSecret.set(value);
        return value;
    }

    private Map<String, String> headers() {
        Map<String, String> additional = config.additionalHeaders();
        String apiKey = resolveApiKey();
        if (additional.isEmpty()) {
            return Map.of("Authorization", "Bearer " + apiKey);
        }
        Map<String, String> headers = new LinkedHashMap<>(additional.size() + 1);
        headers.put("Authorization", "Bearer " + apiKey);
        headers.putAll(additional);
        return headers;
    }

    private Map<String, String> downloadHeaders(URI uri) {
        URI base = URI.create(config.baseUrl());
        boolean sameOrigin = uri.getScheme() != null
                && uri.getScheme().equalsIgnoreCase(base.getScheme())
                && uri.getHost() != null
                && uri.getHost().equalsIgnoreCase(base.getHost())
                && effectivePort(uri) == effectivePort(base);
        return sameOrigin ? headers() : Map.of();
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private URI uri(String path) {
        URI uri = URI.create(config.baseUrl() + path);
        config.downloadPolicy().checkEndpoint(uri);
        return uri;
    }

    private URI videoUri(String taskId) {
        return templateUri(config.endpointPaths().videoFetchPathTemplate(), taskId);
    }

    private URI videoContentUri(String taskId) {
        return URI.create(config.baseUrl() + config.endpointPaths().videoContentPathTemplate()
                .replace(EndpointPaths.TASK_ID_PLACEHOLDER, encodePathSegment(taskId)));
    }

    private URI templateUri(String template, String taskId) {
        return uri(template.replace(EndpointPaths.TASK_ID_PLACEHOLDER,
                encodePathSegment(taskId)));
    }

    private static String encodePathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private ProviderException redact(ProviderException exception) {
        try {
            List<String> secrets = new ArrayList<>();
            String resolved = resolvedSecret.get();
            if (resolved != null) {
                secrets.add(resolved);
            }
            if (config.apiKey() != null) {
                secrets.add(config.apiKey());
            }
            config.additionalHeaders().forEach((name, value) -> {
                if (isSensitiveHeader(name)) {
                    secrets.add(value);
                }
            });
            if (secrets.isEmpty()) {
                return exception;
            }
            ProviderFailure failure = exception.failure();
            String message = redact(failure.message(), secrets);
            String code = redact(failure.code(), secrets);
            String requestId = redact(failure.providerRequestId(), secrets);
            Map<String, String> details = new LinkedHashMap<>();
            failure.details().forEach((name, value) -> details.put(name, redact(value, secrets)));
            if (message.equals(failure.message())
                    && code.equals(failure.code())
                    && requestId.equals(failure.providerRequestId())
                    && details.equals(failure.details())) {
                return exception;
            }
            ProviderFailure sanitized = new ProviderFailure(failure.category(), code, message,
                    failure.retryable(), requestId, details);
            return new ProviderException(sanitized, exception);
        } finally {
            resolvedSecret.remove();
        }
    }

    private static boolean isSensitiveHeader(String name) {
        String normalized = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return normalized.contains("authorization")
                || normalized.contains("api-key")
                || normalized.contains("apikey")
                || normalized.contains("token")
                || normalized.contains("secret")
                || normalized.equals("key");
    }

    private static String redact(String value, List<String> secrets) {
        if (value == null) {
            return null;
        }
        String result = value;
        for (String secret : secrets) {
            if (secret != null && secret.length() >= 4) {
                result = result.replace(secret, "[redacted]");
            }
        }
        return result;
    }

    private static void mergeProviderOptions(ObjectNode payload, Map<String, String> options) {
        if (options == null) {
            return;
        }
        options.forEach((name, value) -> {
            if (name != null && !name.isBlank() && value != null
                    && !name.startsWith(CONTROL_OPTION_PREFIX)) {
                payload.put(name, value);
            }
        });
    }

    private static String providerOption(Map<String, String> options, String name) {
        if (options == null) {
            return null;
        }
        String value = options.get(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ProviderException invalidResponse(String message) {
        return invalidRequest("invalid-response", message);
    }

    private static ProviderException invalidRequest(String code, String message) {
        return new ProviderException(ProviderFailure.of(
                ProviderFailure.Category.INVALID_REQUEST, code, message));
    }

    private record VideoSubmission(String modelId, Duration duration, Resolution resolution,
                                   String container, Instant submittedAt) {
    }

    private record ImagePayload(String base64, String url, Map<String, String> attributes) {
    }

    private record ReferenceBytes(byte[] bytes, String filename, String contentType) {
    }

    private record AsyncOutcome(String taskId, JsonNode response) {
    }
}
