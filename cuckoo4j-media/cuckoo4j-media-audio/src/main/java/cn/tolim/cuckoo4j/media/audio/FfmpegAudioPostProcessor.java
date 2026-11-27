package cn.tolim.cuckoo4j.media.audio;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.media.AudioPostProcessor;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.media.ExecutionResult;
import cn.tolim.cuckoo4j.media.FfmpegCommandExecutor;
import cn.tolim.cuckoo4j.media.MediaFiles;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * FFmpeg-backed {@link AudioPostProcessor}.
 *
 * <p>Every operation is translated into an audio filter and all filters are applied in list order
 * in one FFmpeg pass. Retiming uses the {@code atempo} filter, which preserves pitch. A single
 * {@code atempo} instance only accepts factors between {@code 0.5} and {@code 2.0}, so factors
 * outside that range are split into a chain of stages whose product is {@code 1 / factor}.</p>
 *
 * <p>The extended operations map onto dedicated FFmpeg filters:</p>
 * <ul>
 *   <li>{@link PostProcessOperation.RubberbandRetime} uses {@code rubberband=tempo=...}. The
 *       rubberband filter is only present in FFmpeg builds compiled with librubberband; when the
 *       local build lacks it the operation fails with a {@link MediaProcessingException} instead of
 *       silently falling back to {@code atempo}. Availability is probed once per processor
 *       instance.</li>
 *   <li>{@link PostProcessOperation.RemoveSilence} uses {@code silenceremove} with both start and
 *       stop trimming, so leading, trailing and internal silence are removed.</li>
 *   <li>{@link PostProcessOperation.TruePeakLimit} uses {@code alimiter}. FFmpeg expresses the
 *       limiter ceiling as a linear amplitude, so dBTP is converted with
 *       {@code 10^(dBTP / 20)}. alimiter accepts limits from {@code 0.0625} (-24.08 dBFS) to
 *       {@code 1.0}; lower ceilings are rejected rather than clamped. Auto-leveling is disabled so
 *       quiet passages are not boosted. alimiter operates on sample peaks; this backend does not
 *       oversample for inter-sample true-peak detection.</li>
 *   <li>{@link PostProcessOperation.ChannelLayout} uses {@code aformat=channel_layouts=...} to
 *       force the requested layout.</li>
 * </ul>
 *
 * <p>The processor only touches the file system for local source validation, target parent
 * creation and single-source concatenation copies; media encoding is delegated to the injected
 * {@link FfmpegCommandExecutor}, which also makes the class fully testable without FFmpeg.</p>
 */
public final class FfmpegAudioPostProcessor implements AudioPostProcessor {

    private static final double ATEMPO_MIN = 0.5;
    private static final double ATEMPO_MAX = 2.0;
    private static final int MAX_ATEMPO_STAGES = 64;
    private static final String LOUDNORM_TRUE_PEAK = "-1.5";
    private static final String LOUDNORM_RANGE = "11";
    private static final int CONCAT_SAMPLE_RATE = 48_000;
    private static final String CONCAT_CHANNEL_LAYOUT = "stereo";
    private static final String RUBBERBAND_FILTER = "rubberband";
    private static final double ALIMITER_MIN_LIMIT = 0.0625;
    private static final int AMPLITUDE_DECIMALS = 6;
    private static final Pattern SAFE_CHANNEL_LAYOUT = Pattern.compile("[A-Za-z0-9._+()-]+");

    private final FfmpegCommandExecutor ffmpeg;
    private final boolean allowAtempoFallback;
    private Boolean rubberbandAvailable;

    /**
     * Creates a processor that delegates all encoding work to the supplied executor.
     *
     * @param ffmpeg FFmpeg command executor
     */
    public FfmpegAudioPostProcessor(FfmpegCommandExecutor ffmpeg) {
        this(ffmpeg, false);
    }

    /**
     * Creates a processor with an explicit rubberband fallback policy.
     *
     * @param ffmpeg              FFmpeg command executor
     * @param allowAtempoFallback when true, a missing rubberband filter falls back to pitch-
     *                            preserving atempo and marks the returned artifact; when false,
     *                            the operation fails clearly
     */
    public FfmpegAudioPostProcessor(
            FfmpegCommandExecutor ffmpeg, boolean allowAtempoFallback) {
        this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
        this.allowAtempoFallback = allowAtempoFallback;
    }

    /**
     * Applies audio operations to a local source in list order and writes the exact target file.
     *
     * <p>The returned artifact carries a duration only when the operations make it calculable
     * without probing the source: a trim defines a window and later retimes scale that window.
     * Otherwise the duration is absent rather than guessed.</p>
     *
     * @param source     local file URI of the input audio
     * @param target     output file to create
     * @param operations operations to apply; may be empty
     * @return artifact describing the written target
     * @throws MediaProcessingException when the source is not a local file, an operation is not an
     *                                  audio operation, or FFmpeg fails
     */
    @Override
    public MediaArtifact process(URI source, Path target, List<PostProcessOperation> operations) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(operations, "operations");

        FilterPlan plan = FilterPlan.of(operations);
        Path input = MediaFiles.requireLocalFile(source);
        MediaFiles.ensureParent(target);
        boolean usedAtempoFallback = false;
        if (plan.requiresRubberband()) {
            if (isRubberbandAvailable()) {
                // Use the high-quality filter.
            } else if (allowAtempoFallback) {
                plan = FilterPlan.of(operations, true);
                usedAtempoFallback = true;
            } else {
                throw rubberbandUnavailable(null);
            }
        }

        List<String> arguments = new ArrayList<>(8);
        arguments.add("-i");
        arguments.add(input.toString());
        arguments.add("-vn");
        if (!plan.filters().isEmpty()) {
            arguments.add("-af");
            arguments.add(String.join(",", plan.filters()));
        }
        if (plan.outputChannels() > 0) {
            arguments.add("-ac");
            arguments.add(Integer.toString(plan.outputChannels()));
        }
        arguments.add(target.toString());

        try {
            ffmpeg.execute(arguments);
        } catch (MediaProcessingException exception) {
            if (plan.requiresRubberband() && reportsMissingFilter(exception)) {
                throw rubberbandUnavailable(exception);
            }
            throw exception;
        }
        MediaArtifact artifact = MediaFiles.audio(target, durationAfter(operations).orElse(null),
                MediaFiles.extensionOf(target));
        if (usedAtempoFallback) {
            return new MediaArtifact(
                    artifact.location(), artifact.modality(), artifact.mimeType(),
                    artifact.duration(), artifact.resolution(), artifact.sizeBytes(),
                    java.util.Map.of("cuckoo4j.rubberbandFallback", "atempo"));
        }
        return artifact;
    }

    /**
     * Checks FFmpeg's filter listing once per processor instance. The result is cached so repeated
     * operations do not spawn an extra process.
     */
    private synchronized boolean isRubberbandAvailable() {
        if (rubberbandAvailable == null) {
            rubberbandAvailable = ffmpegListsRubberband();
        }
        return rubberbandAvailable;
    }

    private synchronized void requireRubberbandFilter() {
        if (!isRubberbandAvailable()) {
            throw rubberbandUnavailable(null);
        }
    }

    private boolean ffmpegListsRubberband() {
        ExecutionResult result = ffmpeg.run(List.of("-filters"));
        if (!result.successful()) {
            throw new MediaProcessingException("Cannot determine whether FFmpeg provides the "
                    + RUBBERBAND_FILTER + " filter (exit code " + result.exitCode() + "): "
                    + diagnosticsOf(result));
        }
        return listsRubberband(result.stdout() + "\n" + result.stderr());
    }

    private static String diagnosticsOf(ExecutionResult result) {
        return result.stderr().isBlank() ? result.stdout() : result.stderr();
    }

    private static boolean listsRubberband(String listing) {
        for (String line : listing.split("\\R")) {
            String[] tokens = line.trim().split("\\s+");
            if (tokens.length >= 2 && RUBBERBAND_FILTER.equals(tokens[1])) {
                return true;
            }
        }
        return false;
    }

    private MediaProcessingException rubberbandUnavailable(Throwable cause) {
        String message = "RubberbandRetime requires FFmpeg's optional " + RUBBERBAND_FILTER
                + " filter (librubberband), but " + ffmpeg.ffmpegPath()
                + " does not provide it. Install an FFmpeg build compiled with librubberband or "
                + "use Retime (atempo); no fallback was applied.";
        return cause == null ? new MediaProcessingException(message)
                : new MediaProcessingException(message, cause);
    }

    private static boolean reportsMissingFilter(MediaProcessingException exception) {
        String message = exception.getMessage();
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("no such filter") || lower.contains("unknown filter")
                || lower.contains("filter not found");
    }

    /**
     * Concatenates local audio files in order into one re-encoded target.
     *
     * <p>A single source whose extension already matches the target is copied through without
     * invoking FFmpeg. Two or more sources are aligned to a shared sample rate, sample format and
     * channel layout and joined with the FFmpeg {@code concat} audio filter, so the output uses one
     * common codec. The concatenated duration is not probed and therefore absent from the
     * artifact.</p>
     *
     * @param sources local file URIs in playback order; must not be empty
     * @param target  output file to create
     * @return artifact describing the written target
     * @throws IllegalArgumentException when {@code sources} is empty
     * @throws MediaProcessingException when a source is not a local file or FFmpeg fails
     */
    @Override
    public MediaArtifact concat(List<URI> sources, Path target) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(target, "target");
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("concat requires at least one audio source");
        }

        List<Path> inputs = sources.stream().map(MediaFiles::requireLocalFile).toList();
        MediaFiles.ensureParent(target);
        if (inputs.size() == 1) {
            Path input = inputs.get(0);
            if (MediaFiles.extensionOf(input).equals(MediaFiles.extensionOf(target))) {
                copy(input, target);
            } else {
                transcode(input, target);
            }
        } else {
            concatenate(inputs, target);
        }
        return MediaFiles.audio(target, null, MediaFiles.extensionOf(target));
    }

    private void transcode(Path source, Path target) {
        ffmpeg.execute(List.of("-i", source.toString(), "-vn", target.toString()));
    }

    private static void copy(Path source, Path target) {
        try {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            throw new MediaProcessingException(
                    "Cannot copy audio source " + source + " to " + target, exception);
        }
    }

    private void concatenate(List<Path> inputs, Path target) {
        List<String> arguments = new ArrayList<>(inputs.size() * 2 + 6);
        for (Path input : inputs) {
            arguments.add("-i");
            arguments.add(input.toString());
        }
        arguments.add("-vn");
        arguments.add("-filter_complex");
        arguments.add(concatGraph(inputs.size()));
        arguments.add("-map");
        arguments.add("[aout]");
        arguments.add(target.toString());
        ffmpeg.execute(arguments);
    }

    private static String concatGraph(int count) {
        StringBuilder graph = new StringBuilder();
        for (int index = 0; index < count; index++) {
            graph.append('[').append(index).append(":a]")
                    .append("aresample=").append(CONCAT_SAMPLE_RATE)
                    .append(",aformat=sample_fmts=fltp:channel_layouts=")
                    .append(CONCAT_CHANNEL_LAYOUT)
                    .append("[a").append(index).append("];");
        }
        graph.append("[a0]");
        for (int index = 1; index < count; index++) {
            graph.append("[a").append(index).append(']');
        }
        graph.append("concat=n=").append(count).append(":v=0:a=1[aout]");
        return graph.toString();
    }

    private static Optional<Duration> durationAfter(List<PostProcessOperation> operations) {
        Duration known = null;
        for (PostProcessOperation operation : operations) {
            if (operation instanceof PostProcessOperation.Trim trim) {
                known = trim.duration();
            } else if (operation instanceof PostProcessOperation.Retime retime && known != null) {
                known = scale(known, retime.factor());
            } else if (operation instanceof PostProcessOperation.RubberbandRetime rubberband
                    && known != null) {
                known = scale(known, rubberband.factor());
            } else if (operation instanceof PostProcessOperation.RemoveSilence) {
                // Silence removal changes the duration by an amount known only after decoding.
                known = null;
            }
        }
        return Optional.ofNullable(known);
    }

    private static Duration scale(Duration duration, double factor) {
        long nanos = Math.round(duration.toNanos() * factor);
        return Duration.ofNanos(nanos);
    }

    private static MediaProcessingException unsupported(PostProcessOperation operation) {
        return new MediaProcessingException("Unsupported audio post-process operation: "
                + operation.getClass().getSimpleName() + " (" + operation + ")");
    }

    /**
     * Translated filters plus the channel count requested by the last resampling operation, which
     * is applied as an output option, and whether the chain needs FFmpeg's optional rubberband
     * filter.
     */
    private record FilterPlan(List<String> filters, int outputChannels, boolean requiresRubberband) {

        static FilterPlan of(List<PostProcessOperation> operations) {
            return of(operations, false);
        }

        static FilterPlan of(List<PostProcessOperation> operations, boolean allowAtempoFallback) {
            List<String> filters = new ArrayList<>();
            int channels = 0;
            boolean requiresRubberband = false;
            for (PostProcessOperation operation : operations) {
                Objects.requireNonNull(operation, "operation");
                switch (operation) {
                    case PostProcessOperation.Retime retime ->
                            appendRetime(filters, retime.factor());
                    case PostProcessOperation.RubberbandRetime rubberband -> {
                        if (rubberband.factor() != 1.0) {
                            if (allowAtempoFallback) {
                                appendRetime(filters, rubberband.factor());
                            } else {
                                filters.add(rubberbandFilter(rubberband.factor()));
                                requiresRubberband = true;
                            }
                        }
                    }
                    case PostProcessOperation.Trim trim -> appendTrim(filters, trim);
                    case PostProcessOperation.RemoveSilence silence ->
                            appendRemoveSilence(filters, silence);
                    case PostProcessOperation.NormalizeLoudness loudness ->
                            filters.add("loudnorm=I=" + loudness.targetLufs()
                                    + ":TP=" + LOUDNORM_TRUE_PEAK + ":LRA=" + LOUDNORM_RANGE);
                    case PostProcessOperation.ResampleAudio resample -> {
                        filters.add("aresample=" + resample.sampleRate());
                        channels = resample.channels();
                    }
                    case PostProcessOperation.TruePeakLimit limit ->
                            filters.add(truePeakLimiter(limit.dbtp()));
                    case PostProcessOperation.TruePeakLimitOversampled limit -> {
                        filters.add("aresample=" + limit.oversampleRate());
                        filters.add(truePeakLimiter(limit.dbtp()));
                        filters.add("aresample=" + limit.outputSampleRate());
                    }
                    case PostProcessOperation.ChannelLayout channelLayout -> {
                        appendChannelLayout(filters, channelLayout);
                        // aformat enforces the layout; an earlier -ac must not override it later.
                        channels = 0;
                    }
                    default -> throw unsupported(operation);
                }
            }
            return new FilterPlan(List.copyOf(filters), channels, requiresRubberband);
        }
    }

    /**
     * Converts an output/input duration factor into rubberband's tempo value. As with {@code
     * atempo}, a tempo above one is faster, so the tempo is the reciprocal of the retime factor.
     */
    private static String rubberbandFilter(double factor) {
        double tempo = 1.0 / factor;
        if (!Double.isFinite(tempo)) {
            throw new MediaProcessingException("RubberbandRetime factor " + decimal(factor)
                    + " cannot be converted to a finite rubberband tempo");
        }
        return RUBBERBAND_FILTER + "=tempo=" + decimal(tempo);
    }

    /**
     * Emits a single {@code silenceremove} pass that trims leading silence, restarts after each
     * internal silence period and stops trimming at the end. Thresholds are passed in dB.
     */
    private static void appendRemoveSilence(List<String> filters,
                                            PostProcessOperation.RemoveSilence silence) {
        String duration = seconds(silence.minimumSilence());
        String threshold = decimal(silence.thresholdDb()) + "dB";
        filters.add("silenceremove=start_periods=1:start_duration=" + duration
                + ":start_threshold=" + threshold
                + ":stop_periods=-1:stop_duration=" + duration
                + ":stop_threshold=" + threshold);
    }

    /**
     * Converts a dBTP ceiling to the linear amplitude expected by {@code alimiter} and disables
     * automatic output leveling. alimiter's limit option accepts {@code [0.0625, 1.0]}, which
     * corresponds to {@code [-24.08, 0]} dBFS; lower ceilings cannot be expressed and are rejected
     * instead of being silently clamped.
     */
    private static String truePeakLimiter(double dbtp) {
        BigDecimal limit = BigDecimal.valueOf(Math.pow(10.0, dbtp / 20.0))
                .setScale(AMPLITUDE_DECIMALS, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        if (limit.compareTo(BigDecimal.valueOf(ALIMITER_MIN_LIMIT)) < 0) {
            throw new MediaProcessingException("TruePeakLimit " + decimal(dbtp) + " dBTP maps to "
                    + "alimiter limit " + limit.toPlainString() + ", below FFmpeg alimiter's "
                    + "minimum of 0.0625 (-24.08 dBFS); request a ceiling of at least -24.08 dBTP");
        }
        return "alimiter=limit=" + limit.toPlainString() + ":level=0";
    }

    private static void appendChannelLayout(List<String> filters,
                                            PostProcessOperation.ChannelLayout channelLayout) {
        String layout = channelLayout.layout();
        if (layout == null || layout.isBlank()
                || !SAFE_CHANNEL_LAYOUT.matcher(layout).matches()) {
            throw new MediaProcessingException("Unsupported FFmpeg channel layout: '" + layout
                    + "' (expected a layout name such as mono, stereo or 5.1)");
        }
        filters.add("aformat=channel_layouts=" + layout);
    }

    private static String decimal(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static void appendRetime(List<String> filters, double factor) {
        if (factor == 1.0) {
            return;
        }
        for (double stage : atempoStages(factor)) {
            filters.add("atempo=" + stage);
        }
    }

    /**
     * Decomposes a desired playback speed ({@code 1 / factor}) into {@code atempo} stages that each
     * stay inside the range accepted by a single filter instance. The product of the stages equals
     * the requested speed, so the output duration equals {@code input duration * factor}.
     */
    private static List<Double> atempoStages(double factor) {
        double tempo = 1.0 / factor;
        List<Double> stages = new ArrayList<>(2);
        while (tempo < ATEMPO_MIN) {
            stages.add(ATEMPO_MIN);
            checkStageCount(stages, factor);
            tempo /= ATEMPO_MIN;
        }
        while (tempo > ATEMPO_MAX) {
            stages.add(ATEMPO_MAX);
            checkStageCount(stages, factor);
            tempo /= ATEMPO_MAX;
        }
        stages.add(tempo);
        return List.copyOf(stages);
    }

    private static void checkStageCount(List<Double> stages, double factor) {
        if (stages.size() > MAX_ATEMPO_STAGES) {
            throw new MediaProcessingException("Retime factor " + factor
                    + " requires more than " + MAX_ATEMPO_STAGES + " atempo stages");
        }
    }

    private static void appendTrim(List<String> filters, PostProcessOperation.Trim trim) {
        filters.add("atrim=start=" + seconds(trim.start()) + ":duration=" + seconds(trim.duration()));
        filters.add("asetpts=PTS-STARTPTS");
    }

    private static String seconds(Duration duration) {
        long nanos = duration.toNanos();
        if (nanos % 1_000_000_000L == 0) {
            return Long.toString(nanos / 1_000_000_000L);
        }
        return BigDecimal.valueOf(nanos, 9).stripTrailingZeros().toPlainString();
    }
}