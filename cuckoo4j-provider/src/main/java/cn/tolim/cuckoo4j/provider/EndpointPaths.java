package cn.tolim.cuckoo4j.provider;

import java.util.Optional;

/**
 * Immutable endpoint path configuration for the OpenAI-compatible protocol adapter.
 *
 * <p>All paths and templates are relative to {@link OpenAiCompatibleConfig#baseUrl()}: they must
 * start with {@code /} and are appended verbatim. Task-scoped paths are templates that contain the
 * {@value #TASK_ID_PLACEHOLDER} placeholder, which is replaced with the URL-encoded provider task
 * id at request time.</p>
 *
 * <p>The default values describe the common OpenAI-compatible layout. Gateways, proxies and
 * vendor-flavoured endpoints can override any path through {@link Builder}. Asynchronous image and
 * speech endpoints are disabled by default; supplying an asynchronous
 * {@link AsyncTaskSpec} together with the corresponding submit and fetch templates enables
 * them.</p>
 */
public record EndpointPaths(
        String videoSubmitPath,
        String videoFetchPathTemplate,
        String videoContentPathTemplate,
        String imageGenerationPath,
        String imageEditPath,
        String audioSpeechPath,
        String embeddingsPath,
        Optional<String> asyncImageSubmitPath,
        Optional<String> asyncImageFetchPathTemplate,
        Optional<String> asyncTtsSubmitPath,
        Optional<String> asyncTtsFetchPathTemplate) {

    /** Placeholder replaced with the encoded provider task id in fetch and content templates. */
    public static final String TASK_ID_PLACEHOLDER = "{taskId}";

    /** Default path used to submit a video generation job, {@value}. */
    public static final String DEFAULT_VIDEO_SUBMIT_PATH = "/videos";

    /** Default template used to fetch a video generation job, {@value}. */
    public static final String DEFAULT_VIDEO_FETCH_PATH_TEMPLATE = "/videos/{taskId}";

    /** Default template used to download completed video content, {@value}. */
    public static final String DEFAULT_VIDEO_CONTENT_PATH_TEMPLATE = "/videos/{taskId}/content";

    /** Default path used to generate images, {@value}. */
    public static final String DEFAULT_IMAGE_GENERATION_PATH = "/images/generations";

    /** Default path used to edit images with multipart uploads, {@value}. */
    public static final String DEFAULT_IMAGE_EDIT_PATH = "/images/edits";

    /** Default path used for speech synthesis, {@value}. */
    public static final String DEFAULT_AUDIO_SPEECH_PATH = "/audio/speech";

    /** Default path used for embeddings, {@value}. */
    public static final String DEFAULT_EMBEDDINGS_PATH = "/embeddings";

    private static final EndpointPaths DEFAULTS = builder().build();

    public EndpointPaths {
        videoSubmitPath = requirePath(videoSubmitPath, "videoSubmitPath");
        videoFetchPathTemplate = requireTemplate(videoFetchPathTemplate, "videoFetchPathTemplate");
        videoContentPathTemplate =
                requireTemplate(videoContentPathTemplate, "videoContentPathTemplate");
        imageGenerationPath = requirePath(imageGenerationPath, "imageGenerationPath");
        imageEditPath = requirePath(imageEditPath, "imageEditPath");
        audioSpeechPath = requirePath(audioSpeechPath, "audioSpeechPath");
        embeddingsPath = requirePath(embeddingsPath, "embeddingsPath");
        asyncImageSubmitPath = optionalPath(asyncImageSubmitPath, "asyncImageSubmitPath");
        asyncImageFetchPathTemplate =
                optionalTemplate(asyncImageFetchPathTemplate, "asyncImageFetchPathTemplate");
        asyncTtsSubmitPath = optionalPath(asyncTtsSubmitPath, "asyncTtsSubmitPath");
        asyncTtsFetchPathTemplate =
                optionalTemplate(asyncTtsFetchPathTemplate, "asyncTtsFetchPathTemplate");
    }

    /**
     * @return the documentation defaults for every synchronous path and no asynchronous templates
     */
    public static EndpointPaths defaults() {
        return DEFAULTS;
    }

    /**
     * @return a new builder pre-populated with the documentation defaults and no asynchronous
     *         templates
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return the effective asynchronous image submit path, when declared here
     */
    public Optional<String> asyncImageSubmitPath() {
        return asyncImageSubmitPath;
    }

    /**
     * @return the effective asynchronous image fetch template, when declared here
     */
    public Optional<String> asyncImageFetchPathTemplate() {
        return asyncImageFetchPathTemplate;
    }

    /**
     * @return the effective asynchronous text-to-speech submit path, when declared here
     */
    public Optional<String> asyncTtsSubmitPath() {
        return asyncTtsSubmitPath;
    }

    /**
     * @return the effective asynchronous text-to-speech fetch template, when declared here
     */
    public Optional<String> asyncTtsFetchPathTemplate() {
        return asyncTtsFetchPathTemplate;
    }

    private static String requirePath(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("/")) {
            throw new IllegalArgumentException(name + " must start with '/': " + value);
        }
        return trimmed;
    }

    private static String requireTemplate(String value, String name) {
        String path = requirePath(value, name);
        if (!path.contains(TASK_ID_PLACEHOLDER)) {
            throw new IllegalArgumentException(
                    name + " must contain " + TASK_ID_PLACEHOLDER + ": " + value);
        }
        return path;
    }

    private static Optional<String> optionalPath(Optional<String> value, String name) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(requirePath(value.get(), name));
    }

    private static Optional<String> optionalTemplate(Optional<String> value, String name) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(requireTemplate(value.get(), name));
    }

    /**
     * Fluent builder for {@link EndpointPaths}. Every setter is optional; unset values keep the
     * documentation defaults. Asynchronous paths remain disabled until both the submit path and the
     * fetch template of a modality are supplied.
     */
    public static final class Builder {

        private String videoSubmitPath = DEFAULT_VIDEO_SUBMIT_PATH;
        private String videoFetchPathTemplate = DEFAULT_VIDEO_FETCH_PATH_TEMPLATE;
        private String videoContentPathTemplate = DEFAULT_VIDEO_CONTENT_PATH_TEMPLATE;
        private String imageGenerationPath = DEFAULT_IMAGE_GENERATION_PATH;
        private String imageEditPath = DEFAULT_IMAGE_EDIT_PATH;
        private String audioSpeechPath = DEFAULT_AUDIO_SPEECH_PATH;
        private String embeddingsPath = DEFAULT_EMBEDDINGS_PATH;
        private String asyncImageSubmitPath;
        private String asyncImageFetchPathTemplate;
        private String asyncTtsSubmitPath;
        private String asyncTtsFetchPathTemplate;

        private Builder() {
        }

        /**
         * Sets the video job submission path.
         *
         * @param value relative path starting with {@code /}
         * @return this builder
         */
        public Builder videoSubmitPath(String value) {
            this.videoSubmitPath = value;
            return this;
        }

        /**
         * Sets the video job fetch template.
         *
         * @param value relative template containing {@value #TASK_ID_PLACEHOLDER}
         * @return this builder
         */
        public Builder videoFetchPathTemplate(String value) {
            this.videoFetchPathTemplate = value;
            return this;
        }

        /**
         * Sets the video content download template.
         *
         * @param value relative template containing {@value #TASK_ID_PLACEHOLDER}
         * @return this builder
         */
        public Builder videoContentPathTemplate(String value) {
            this.videoContentPathTemplate = value;
            return this;
        }

        /**
         * Sets the synchronous image generation path.
         *
         * @param value relative path starting with {@code /}
         * @return this builder
         */
        public Builder imageGenerationPath(String value) {
            this.imageGenerationPath = value;
            return this;
        }

        /**
         * Sets the multipart image edit path.
         *
         * @param value relative path starting with {@code /}
         * @return this builder
         */
        public Builder imageEditPath(String value) {
            this.imageEditPath = value;
            return this;
        }

        /**
         * Sets the speech synthesis path.
         *
         * @param value relative path starting with {@code /}
         * @return this builder
         */
        public Builder audioSpeechPath(String value) {
            this.audioSpeechPath = value;
            return this;
        }

        /**
         * Sets the embedding path.
         *
         * @param value relative path starting with {@code /}
         * @return this builder
         */
        public Builder embeddingsPath(String value) {
            this.embeddingsPath = value;
            return this;
        }

        /**
         * Sets the asynchronous image submission path.
         *
         * @param value relative path starting with {@code /}, or {@code null} to disable
         * @return this builder
         */
        public Builder asyncImageSubmitPath(String value) {
            this.asyncImageSubmitPath = value;
            return this;
        }

        /**
         * Sets the asynchronous image fetch template.
         *
         * @param value relative template containing {@value #TASK_ID_PLACEHOLDER}, or
         *              {@code null} to disable
         * @return this builder
         */
        public Builder asyncImageFetchPathTemplate(String value) {
            this.asyncImageFetchPathTemplate = value;
            return this;
        }

        /**
         * Sets the asynchronous text-to-speech submission path.
         *
         * @param value relative path starting with {@code /}, or {@code null} to disable
         * @return this builder
         */
        public Builder asyncTtsSubmitPath(String value) {
            this.asyncTtsSubmitPath = value;
            return this;
        }

        /**
         * Sets the asynchronous text-to-speech fetch template.
         *
         * @param value relative template containing {@value #TASK_ID_PLACEHOLDER}, or
         *              {@code null} to disable
         * @return this builder
         */
        public Builder asyncTtsFetchPathTemplate(String value) {
            this.asyncTtsFetchPathTemplate = value;
            return this;
        }

        /**
         * @return the immutable endpoint paths
         * @throws IllegalArgumentException if a path does not start with {@code /} or a template
         *                                  omits {@value #TASK_ID_PLACEHOLDER}
         */
        public EndpointPaths build() {
            return new EndpointPaths(videoSubmitPath, videoFetchPathTemplate,
                    videoContentPathTemplate, imageGenerationPath, imageEditPath, audioSpeechPath,
                    embeddingsPath,
                    Optional.ofNullable(asyncImageSubmitPath),
                    Optional.ofNullable(asyncImageFetchPathTemplate),
                    Optional.ofNullable(asyncTtsSubmitPath),
                    Optional.ofNullable(asyncTtsFetchPathTemplate));
        }
    }

    /**
     * Validates that the supplied object is a valid relative path.
     *
     * @param value path to validate
     * @param name  field name used in the error message
     * @return the trimmed path
     */
    static String checkedPath(String value, String name) {
        return requirePath(value, name);
    }

    /**
     * Validates that the supplied object is a valid task template.
     *
     * @param value template to validate
     * @param name  field name used in the error message
     * @return the trimmed template
     */
    static String checkedTemplate(String value, String name) {
        return requireTemplate(value, name);
    }
}