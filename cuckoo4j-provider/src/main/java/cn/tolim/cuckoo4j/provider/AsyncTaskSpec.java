package cn.tolim.cuckoo4j.provider;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Developer-supplied description of an asynchronous image or speech protocol.
 *
 * <p>The adapter uses the specification to submit a job, poll its status and extract the final
 * artifact. Nothing in this record is vendor-specific: JSON pointers, status vocabularies, polling
 * cadence and timeouts are all supplied by the application.</p>
 *
 * <p>The submit path and fetch template may be declared here or in {@link EndpointPaths}. A path
 * declared here takes precedence over the endpoint default. At least one of
 * {@link #resultUrlPointer()} and {@link #resultBase64Pointer()} must be configured; when both are
 * present the adapter prefers base64 payloads.</p>
 *
 * <p>Status matching is case-insensitive. A status that appears in neither vocabulary keeps the
 * job running until the configured timeout.</p>
 */
public record AsyncTaskSpec(
        Optional<String> submitPath,
        Optional<String> fetchPathTemplate,
        String taskIdPointer,
        String statusPointer,
        Optional<String> resultUrlPointer,
        Optional<String> resultBase64Pointer,
        Set<String> successStatuses,
        Set<String> failureStatuses,
        Duration pollInterval,
        Duration timeout) {

    /** Default JSON pointer used to read the task id, {@value}. */
    public static final String DEFAULT_TASK_ID_POINTER = "/id";

    /** Default JSON pointer used to read the task status, {@value}. */
    public static final String DEFAULT_STATUS_POINTER = "/status";

    /** Default polling interval, one second. */
    public static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(1);

    /** Default asynchronous timeout, five minutes. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(5);

    private static final Set<String> DEFAULT_SUCCESS_STATUSES =
            Set.of("succeeded", "success", "completed", "done", "finished");
    private static final Set<String> DEFAULT_FAILURE_STATUSES =
            Set.of("failed", "error", "cancelled", "canceled", "expired");

    public AsyncTaskSpec {
        submitPath = optionalPath(submitPath, "submitPath");
        fetchPathTemplate = optionalTemplate(fetchPathTemplate, "fetchPathTemplate");
        taskIdPointer = requirePointer(taskIdPointer, "taskIdPointer");
        statusPointer = requirePointer(statusPointer, "statusPointer");
        resultUrlPointer = optionalPointer(resultUrlPointer, "resultUrlPointer");
        resultBase64Pointer = optionalPointer(resultBase64Pointer, "resultBase64Pointer");
        if (resultUrlPointer.isEmpty() && resultBase64Pointer.isEmpty()) {
            throw new IllegalArgumentException(
                    "resultUrlPointer or resultBase64Pointer must be configured");
        }
        successStatuses = normalizeStatuses(successStatuses, "successStatuses");
        failureStatuses = normalizeStatuses(failureStatuses, "failureStatuses");
        Set<String> overlap = new LinkedHashSet<>(successStatuses);
        overlap.retainAll(failureStatuses);
        if (!overlap.isEmpty()) {
            throw new IllegalArgumentException(
                    "successStatuses and failureStatuses overlap: " + overlap);
        }
        Objects.requireNonNull(pollInterval, "pollInterval");
        if (pollInterval.isZero() || pollInterval.isNegative()) {
            throw new IllegalArgumentException("pollInterval must be positive");
        }
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
    }

    /**
     * @return a builder with generic pointer defaults and no paths
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Reports whether the supplied provider status is a documented success status.
     *
     * @param rawStatus provider status, may be {@code null}
     * @return {@code true} for a case-insensitive success match
     */
    public boolean isSuccess(String rawStatus) {
        return rawStatus != null
                && successStatuses.contains(rawStatus.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Reports whether the supplied provider status is a documented failure status.
     *
     * @param rawStatus provider status, may be {@code null}
     * @return {@code true} for a case-insensitive failure match
     */
    public boolean isFailure(String rawStatus) {
        return rawStatus != null
                && failureStatuses.contains(rawStatus.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Resolves the submit path, falling back to the endpoint default.
     *
     * @param fallback endpoint-level submit path, may be empty
     * @return the effective relative path
     * @throws IllegalStateException when neither source declares a path
     */
    public String effectiveSubmitPath(Optional<String> fallback) {
        return submitPath.or(() -> fallback).orElseThrow(() -> new IllegalStateException(
                "Asynchronous jobs require a submit path in AsyncTaskSpec or EndpointPaths"));
    }

    /**
     * Resolves the fetch template, falling back to the endpoint default.
     *
     * @param fallback endpoint-level fetch template, may be empty
     * @return the effective relative template
     * @throws IllegalStateException when neither source declares a template
     */
    public String effectiveFetchPathTemplate(Optional<String> fallback) {
        return fetchPathTemplate.or(() -> fallback).orElseThrow(() -> new IllegalStateException(
                "Asynchronous jobs require a fetch template in AsyncTaskSpec or EndpointPaths"));
    }

    private static Optional<String> optionalPath(Optional<String> value, String name) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(EndpointPaths.checkedPath(value.get(), name));
    }

    private static Optional<String> optionalTemplate(Optional<String> value, String name) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(EndpointPaths.checkedTemplate(value.get(), name));
    }

    private static Optional<String> optionalPointer(Optional<String> value, String name) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(requirePointer(value.get(), name));
    }

    private static String requirePointer(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        String trimmed = value.trim();
        if (!trimmed.startsWith("/")) {
            throw new IllegalArgumentException(name + " must be a JSON pointer starting with '/': "
                    + value);
        }
        return trimmed;
    }

    private static Set<String> normalizeStatuses(Set<String> values, String name) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException(name + " must contain at least one status");
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(name + " must not contain blank statuses");
            }
            normalized.add(value.trim().toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableSet(normalized);
    }

    /**
     * Fluent builder for {@link AsyncTaskSpec}.
     */
    public static final class Builder {

        private String submitPath;
        private String fetchPathTemplate;
        private String taskIdPointer = DEFAULT_TASK_ID_POINTER;
        private String statusPointer = DEFAULT_STATUS_POINTER;
        private String resultUrlPointer;
        private String resultBase64Pointer;
        private Set<String> successStatuses = DEFAULT_SUCCESS_STATUSES;
        private Set<String> failureStatuses = DEFAULT_FAILURE_STATUSES;
        private Duration pollInterval = DEFAULT_POLL_INTERVAL;
        private Duration timeout = DEFAULT_TIMEOUT;

        private Builder() {
        }

        /**
         * Overrides the asynchronous submit path for this modality.
         *
         * @param value relative path starting with {@code /}, or {@code null} to use the endpoint
         *              default
         * @return this builder
         */
        public Builder submitPath(String value) {
            this.submitPath = value;
            return this;
        }

        /**
         * Overrides the asynchronous fetch template for this modality.
         *
         * @param value relative template containing {@value EndpointPaths#TASK_ID_PLACEHOLDER},
         *              or {@code null} to use the endpoint default
         * @return this builder
         */
        public Builder fetchPathTemplate(String value) {
            this.fetchPathTemplate = value;
            return this;
        }

        /**
         * Sets the JSON pointer used to read the provider task id.
         *
         * @param value JSON pointer starting with {@code /}; defaults to
         *              {@value #DEFAULT_TASK_ID_POINTER}
         * @return this builder
         */
        public Builder taskIdPointer(String value) {
            this.taskIdPointer = value;
            return this;
        }

        /**
         * Sets the JSON pointer used to read the provider task status.
         *
         * @param value JSON pointer starting with {@code /}; defaults to
         *              {@value #DEFAULT_STATUS_POINTER}
         * @return this builder
         */
        public Builder statusPointer(String value) {
            this.statusPointer = value;
            return this;
        }

        /**
         * Sets the JSON pointer used to read the final artifact URL.
         *
         * @param value JSON pointer starting with {@code /}, or {@code null} when the protocol
         *              returns base64 instead
         * @return this builder
         */
        public Builder resultUrlPointer(String value) {
            this.resultUrlPointer = value;
            return this;
        }

        /**
         * Sets the JSON pointer used to read the final artifact as base64.
         *
         * @param value JSON pointer starting with {@code /}, or {@code null} when the protocol
         *              returns a URL instead
         * @return this builder
         */
        public Builder resultBase64Pointer(String value) {
            this.resultBase64Pointer = value;
            return this;
        }

        /**
         * Sets the status vocabulary that marks a successful job.
         *
         * @param value statuses matched case-insensitively, must not be empty
         * @return this builder
         */
        public Builder successStatuses(Set<String> value) {
            this.successStatuses = value;
            return this;
        }

        /**
         * Sets the status vocabulary that marks a failed job.
         *
         * @param value statuses matched case-insensitively, must not be empty
         * @return this builder
         */
        public Builder failureStatuses(Set<String> value) {
            this.failureStatuses = value;
            return this;
        }

        /**
         * Sets the delay between status polls.
         *
         * @param value positive polling interval; defaults to
         *              {@link #DEFAULT_POLL_INTERVAL}
         * @return this builder
         */
        public Builder pollInterval(Duration value) {
            this.pollInterval = value;
            return this;
        }

        /**
         * Sets the maximum wall-clock time spent submitting and polling.
         *
         * @param value positive timeout; defaults to {@link #DEFAULT_TIMEOUT}
         * @return this builder
         */
        public Builder timeout(Duration value) {
            this.timeout = value;
            return this;
        }

        /**
         * @return the immutable asynchronous task specification
         * @throws IllegalArgumentException if a pointer is invalid, a status vocabulary is empty
         *                                  or overlaps the other vocabulary, no result pointer is
         *                                  configured, or a duration is not positive
         */
        public AsyncTaskSpec build() {
            return new AsyncTaskSpec(
                    Optional.ofNullable(submitPath),
                    Optional.ofNullable(fetchPathTemplate),
                    taskIdPointer,
                    statusPointer,
                    Optional.ofNullable(resultUrlPointer),
                    Optional.ofNullable(resultBase64Pointer),
                    successStatuses,
                    failureStatuses,
                    pollInterval,
                    timeout);
        }
    }
}