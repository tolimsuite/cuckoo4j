package cn.tolim.cuckoo4j.media.video;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.media.VideoPostProcessor;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.media.ExecutionResult;
import cn.tolim.cuckoo4j.media.FfmpegCommandExecutor;
import cn.tolim.cuckoo4j.media.MediaFiles;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * FFmpeg-backed video post-processor.
 *
 * <p>Operations are applied in the order they are supplied. Every operation is one complete
 * FFmpeg invocation whose output feeds the next operation; the final invocation writes
 * {@code target}. Output is always re-encoded as H.264 video and AAC audio in an MP4 container
 * with {@code yuv420p} chroma subsampling, so provider outputs with differing codecs and
 * parameters converge on a predictable format.</p>
 *
 * <p>Retiming uses {@code setpts} for video and a chained, pitch-preserving {@code atempo} filter
 * for audio. The retime factor and {@link PostProcessOperation.MuxAudio#stretchFactor()} are
 * output/input duration multipliers, so values above one slow the media down.</p>
 *
 * <p>Tone mapping uses the FFmpeg zscale/tonemap chain
 * {@code zscale=t=linear,format=gbrpf32le,zscale=p=<primaries>,
 * tonemap=tonemap=hable:desat=0:peak=<peakNits>,zscale=t=<transfer>:m=<matrix>:r=tv,
 * format=yuv420p}. An empty target primaries, transfer or matrix falls back to BT.709, the SDR
 * volume that the chain produces; zscale consequently tags the encoded frames with the resulting
 * color characteristics. The default profile encodes 8-bit {@code yuv420p}; developers can supply
 * {@link VideoEncodingProfile#hevc10BitHdr()} for 10-bit PQ/BT.2020 output.</p>
 *
 * <p>Variable frame rate output is requested with the {@code -fps_mode vfr} output option
 * ({@code -fps_mode cfr} when the operation is disabled). It is an output option, so it never
 * replaces a filter selected by another operation. Motion interpolation renders
 * {@code minterpolate=fps=<n>:mi_mode=<algorithm>} and passes developer-supplied algorithm names
 * through to FFmpeg. Subtitle burn-in renders the {@code subtitles} filter; soft subtitles are
 * muxed as an MP4 {@code mov_text} stream with an optional language tag, while bitmap subtitle
 * formats that cannot be represented as {@code mov_text} are rejected with a clear message.
 * Soft subtitle operations are deferred to the final mux pass, so they survive other video/audio
 * operations that follow in the same list.</p>
 *
 * <p>{@link #concat(List, Path, Duration)} normalizes every source exactly like plain
 * {@link #concat(List, Path)} and then joins the normalized streams with chained {@code xfade}
 * video transitions and {@code acrossfade} audio transitions. Every source must have a known
 * duration and the cross-fade must be shorter than every source, because the transition offsets
 * are derived from those durations.</p>
 *
 * <p>Sources must be local files. Stream presence, duration, resolution and frame rate are
 * discovered with a metadata-only FFmpeg probe. When the probe produces no usable diagnostics the
 * processor assumes that both a video and an audio stream exist and lets FFmpeg report a concrete
 * failure if they do not.</p>
 */
public final class FfmpegVideoPostProcessor implements VideoPostProcessor {

    private static final double DEFAULT_MUX_LOUDNESS_LUFS = -16.0;
    private static final double DEFAULT_LOUDNESS_TRUE_PEAK = -1.5;
    private static final double DEFAULT_LOUDNESS_RANGE = 11.0;
    private static final String DEFAULT_CONCAT_FRAME_RATE = "30";
    private static final Resolution DEFAULT_CONCAT_RESOLUTION = new Resolution(1280, 720);
    private static final String DEFAULT_SDR_PRIMARIES = "bt709";
    private static final String DEFAULT_SDR_TRANSFER = "bt709";
    private static final String DEFAULT_SDR_MATRIX = "bt709";
    private static final String TONEMAP_ALGORITHM = "hable";
    private static final String TONEMAP_DESATURATION = "0";
    private static final String CROSSFADE_TRANSITION = "fade";
    private static final String MOV_TEXT_SUBTITLE_CODEC = "mov_text";
    private static final Set<String> IMAGE_SUBTITLE_EXTENSIONS =
            Set.of("sup", "pgs", "idx", "vobsub");

    private static final Pattern DURATION_PATTERN =
            Pattern.compile("Duration:\\s*(\\d+):(\\d{2}):(\\d{2}(?:\\.\\d+)?)");
    private static final Pattern RESOLUTION_PATTERN = Pattern.compile("(\\d{2,5})x(\\d{2,5})");
    private static final Pattern FRAME_RATE_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?) fps");
    private static final Pattern SAFE_COLOR_PATTERN = Pattern.compile("[A-Za-z0-9#@._-]+");
    private static final Pattern SAFE_FILTER_TOKEN_PATTERN =
            Pattern.compile("[A-Za-z0-9_.+-]+");

    private final FfmpegCommandExecutor ffmpeg;
    private final VideoEncodingProfile encodingProfile;

    /**
     * Creates a processor that executes FFmpeg through the supplied command executor.
     *
     * @param ffmpeg FFmpeg command executor; a fake executor can be supplied in tests
     */
    public FfmpegVideoPostProcessor(FfmpegCommandExecutor ffmpeg) {
        this(ffmpeg, VideoEncodingProfile.h264());
    }

    /**
     * Creates a processor with a developer-selected encoding profile.
     *
     * @param ffmpeg           FFmpeg executor
     * @param encodingProfile  encoder/muxer profile, for example H.264 SDR or HEVC 10-bit HDR
     */
    public FfmpegVideoPostProcessor(
            FfmpegCommandExecutor ffmpeg, VideoEncodingProfile encodingProfile) {
        this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
        this.encodingProfile = Objects.requireNonNull(encodingProfile, "encodingProfile");
    }

    /**
     * Applies the operations sequentially to a local video file and writes the result to
     * {@code target}.
     *
     * @param source local video file URI
     * @param target exact output path; parent directories are created when missing
     * @param operations video operations to apply in order
     * @return an artifact describing the written MP4 file
     * @throws MediaProcessingException when the source is not a local file, an operation does not
     *                                  belong to video processing, a subtitle file is not local,
     *                                  or FFmpeg fails
     */
    @Override
    public MediaArtifact process(URI source, Path target, List<PostProcessOperation> operations) {
        Objects.requireNonNull(target, "target");
        List<PostProcessOperation> validated = validate(operations);
        Path input = MediaFiles.requireLocalFile(source);
        if (input.toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize())) {
            throw new MediaProcessingException("Source and target must be different files: " + target);
        }
        MediaFiles.ensureParent(target);

        Probe probe = probe(input);
        if (!probe.hasVideo()) {
            throw new MediaProcessingException("Source has no video stream: " + input);
        }
        boolean hasAudio = probe.hasAudio();
        Metadata metadata = new Metadata(probe.duration(), probe.resolution());
        String current = input.toString();

        List<PostProcessOperation.BurnSubtitles> softSubtitles = validated.stream()
                .filter(operation -> operation instanceof PostProcessOperation.BurnSubtitles subtitles
                        && !subtitles.burnIn())
                .map(PostProcessOperation.BurnSubtitles.class::cast)
                .toList();
        if (softSubtitles.size() > 1) {
            throw new MediaProcessingException(
                    "Only one soft subtitle track is supported per process call");
        }
        List<PostProcessOperation> sequential = validated.stream()
                .filter(operation -> !(operation instanceof PostProcessOperation.BurnSubtitles subtitles)
                        || subtitles.burnIn())
                .toList();
        PostProcessOperation.BurnSubtitles softSubtitle =
                softSubtitles.isEmpty() ? null : softSubtitles.getFirst();

        Path workspace = null;
        boolean targetWritten = false;
        try {
            for (int index = 0; index < sequential.size(); index++) {
                PostProcessOperation operation = sequential.get(index);
                if (isNoOp(operation, hasAudio)) {
                    continue;
                }
                boolean last = index == sequential.size() - 1;
                Path output;
                if (last && softSubtitle == null) {
                    output = target;
                    targetWritten = true;
                } else {
                    if (workspace == null) {
                        workspace = createWorkspace();
                    }
                    output = MediaFiles.allocate(workspace, "step-" + (index + 1),
                            encodingProfile.container());
                }
                ffmpeg.execute(operationArguments(operation, current, output, hasAudio));
                current = output.toString();
                if (operation instanceof PostProcessOperation.MuxAudio) {
                    hasAudio = true;
                }
                metadata = metadata.apply(operation);
            }
            if (softSubtitle != null) {
                ffmpeg.execute(softSubtitleArguments(current, softSubtitle, target, hasAudio));
                targetWritten = true;
            }
            if (!targetWritten) {
                ffmpeg.execute(transcodeArguments(current, target, hasAudio));
            }
        } finally {
            deleteWorkspace(workspace);
        }
        return MediaFiles.video(target, metadata.duration().orElse(null),
                metadata.resolution().orElse(null));
    }

    /**
     * Concatenates two or more local videos in the supplied order.
     *
     * <p>A single source is transcoded to the target; an empty list is rejected. Multiple sources
     * are re-encoded through a {@code concat} filter graph. Every input is normalized to a common
     * resolution, frame rate, pixel format, sample rate and channel layout so that heterogeneous
     * provider outputs can be joined. Inputs without an audio track receive a silent track when
     * their duration is known; otherwise the concatenation falls back to video only.</p>
     *
     * @param sources local video file URIs in playback order
     * @param target exact output path; parent directories are created when missing
     * @return an artifact describing the written MP4 file
     * @throws MediaProcessingException when the list is empty, a source is not a local file, or
     *                                  FFmpeg fails
     */
    @Override
    public MediaArtifact concat(List<URI> sources, Path target) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(target, "target");
        if (sources.isEmpty()) {
            throw new MediaProcessingException("concat requires at least one video source");
        }
        if (sources.size() == 1) {
            return process(sources.get(0), target, List.of());
        }

        List<Path> files = new ArrayList<>(sources.size());
        for (URI source : sources) {
            files.add(MediaFiles.requireLocalFile(source));
        }
        MediaFiles.ensureParent(target);

        List<Probe> probes = new ArrayList<>(files.size());
        for (int index = 0; index < files.size(); index++) {
            Probe probe = probe(files.get(index));
            if (!probe.hasVideo()) {
                throw new MediaProcessingException("Source has no video stream: " + files.get(index));
            }
            probes.add(probe);
        }

        Optional<Resolution> knownResolution = knownResolution(probes);
        Resolution commonResolution = knownResolution.orElse(DEFAULT_CONCAT_RESOLUTION);
        String frameRate = commonFrameRate(probes);
        boolean anyMissingAudio = probes.stream().anyMatch(value -> !value.hasAudio());
        boolean allDurationsKnown = probes.stream().allMatch(value -> value.duration().isPresent());
        boolean withAudio = !anyMissingAudio || allDurationsKnown;

        String filter = concatFilter(probes, commonResolution, frameRate, withAudio);
        List<String> arguments = new ArrayList<>();
        for (Path file : files) {
            arguments.add("-i");
            arguments.add(file.toString());
        }
        arguments.add("-filter_complex");
        arguments.add(filter);
        arguments.add("-map");
        arguments.add("[v]");
        if (withAudio) {
            arguments.add("-map");
            arguments.add("[a]");
        } else {
            arguments.add("-an");
        }
        appendEncoding(arguments, withAudio);
        arguments.add(target.toString());
        ffmpeg.execute(arguments);

        return MediaFiles.video(target, totalDuration(probes).orElse(null),
                knownResolution.orElse(null));
    }

    /**
     * Concatenates local videos with a cross-fade between consecutive segments.
     *
     * <p>{@code null} and zero durations delegate to {@link #concat(List, Path)} unchanged, and a
     * single source is transcoded because there is nothing to cross-fade. Two or more sources
     * with probeable durations are built into one filter graph that normalizes every input to a
     * common resolution, frame rate, stereo 48 kHz audio and {@code yuv420p}, then joins the
     * normalized streams with chained {@code xfade} ({@code transition=fade}) video transitions
     * and matching {@code acrossfade} audio transitions. The inputs are consumed in the supplied
     * order. The resulting artifact duration discounts every transition overlap.</p>
     *
     * @param sources local video file URIs in playback order
     * @param target exact output path; parent directories are created when missing
     * @param crossfade transition duration; {@code null} or zero disables cross-fading
     * @return an artifact describing the written MP4 file
     * @throws MediaProcessingException when the list is empty, the cross-fade is negative, a
     *                                  source is not a local file, a duration is unknown, the
     *                                  cross-fade is not shorter than a source, or FFmpeg fails
     */
    @Override
    public MediaArtifact concat(List<URI> sources, Path target, Duration crossfade) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(target, "target");
        if (crossfade == null || crossfade.isZero()) {
            return concat(sources, target);
        }
        if (crossfade.isNegative()) {
            throw new MediaProcessingException("Crossfade duration must be positive: " + crossfade);
        }
        if (sources.isEmpty()) {
            throw new MediaProcessingException("concat requires at least one video source");
        }
        if (sources.size() == 1) {
            return process(sources.get(0), target, List.of());
        }

        List<Path> files = new ArrayList<>(sources.size());
        for (URI source : sources) {
            files.add(MediaFiles.requireLocalFile(source));
        }
        MediaFiles.ensureParent(target);

        List<Probe> probes = new ArrayList<>(files.size());
        List<Duration> durations = new ArrayList<>(files.size());
        for (int index = 0; index < files.size(); index++) {
            Path file = files.get(index);
            Probe probe = probe(file);
            if (!probe.hasVideo()) {
                throw new MediaProcessingException("Source has no video stream: " + file);
            }
            Duration duration = probe.duration().orElseThrow(() -> new MediaProcessingException(
                    "Crossfade requires a known duration for every source: " + file));
            if (duration.compareTo(crossfade) <= 0) {
                throw new MediaProcessingException("Crossfade duration " + crossfade
                        + " must be shorter than every source duration; " + file
                        + " is " + duration);
            }
            probes.add(probe);
            durations.add(duration);
        }

        Optional<Resolution> knownResolution = knownResolution(probes);
        Resolution commonResolution = knownResolution.orElse(DEFAULT_CONCAT_RESOLUTION);
        String frameRate = commonFrameRate(probes);
        String filter = crossfadeFilter(probes, commonResolution, frameRate, crossfade);

        List<String> arguments = new ArrayList<>();
        for (Path file : files) {
            arguments.add("-i");
            arguments.add(file.toString());
        }
        arguments.add("-filter_complex");
        arguments.add(filter);
        arguments.add("-map");
        arguments.add("[v]");
        arguments.add("-map");
        arguments.add("[a]");
        appendEncoding(arguments, true);
        arguments.add(target.toString());
        ffmpeg.execute(arguments);

        Duration overlap = crossfade.multipliedBy(sources.size() - 1L);
        Duration total = durations.stream().reduce(Duration.ZERO, Duration::plus).minus(overlap);
        return MediaFiles.video(target, total, knownResolution.orElse(null));
    }

    private static List<PostProcessOperation> validate(List<PostProcessOperation> operations) {
        Objects.requireNonNull(operations, "operations");
        List<PostProcessOperation> validated = new ArrayList<>(operations.size());
        for (PostProcessOperation operation : operations) {
            if (operation == null) {
                throw new MediaProcessingException("Post-process operation must not be null");
            }
            switch (operation) {
                case PostProcessOperation.ResizeImage ignored -> throw unsupported(operation);
                case PostProcessOperation.CropImage ignored -> throw unsupported(operation);
                case PostProcessOperation.PadImage ignored -> throw unsupported(operation);
                case PostProcessOperation.AutoOrient ignored -> throw unsupported(operation);
                case PostProcessOperation.ApplyIccProfile ignored -> throw unsupported(operation);
                case PostProcessOperation.SmartCrop ignored -> throw unsupported(operation);
                case PostProcessOperation.RubberbandRetime ignored -> throw unsupported(operation);
                case PostProcessOperation.RemoveSilence ignored -> throw unsupported(operation);
                case PostProcessOperation.TruePeakLimit ignored -> throw unsupported(operation);
                case PostProcessOperation.TruePeakLimitOversampled ignored -> throw unsupported(operation);
                case PostProcessOperation.ChannelLayout ignored -> throw unsupported(operation);
                case PostProcessOperation.Crossfade ignored -> throw new MediaProcessingException(
                        "Crossfade is only valid when concatenating video sources: " + operation);
                case PostProcessOperation.Pad pad -> requireSafeColor(pad.color());
                case PostProcessOperation.ToneMap toneMap -> {
                    requireSafeFilterToken("target primaries", toneMap.targetPrimaries());
                    requireSafeFilterToken("target transfer", toneMap.targetTransfer());
                    requireSafeFilterToken("target matrix", toneMap.targetMatrix());
                }
                case PostProcessOperation.MotionInterpolation interpolation ->
                        requireSafeFilterToken("motion interpolation algorithm",
                                interpolation.algorithm());
                case PostProcessOperation.BurnSubtitles subtitles -> validateSubtitles(subtitles);
                default -> {
                    // All remaining operations are valid for video.
                }
            }
            validated.add(operation);
        }
        return List.copyOf(validated);
    }

    private static MediaProcessingException unsupported(PostProcessOperation operation) {
        return new MediaProcessingException("Operation " + operation.getClass().getSimpleName()
                + " is not valid for video post-processing: " + operation);
    }

    private static void requireSafeColor(String color) {
        if (!SAFE_COLOR_PATTERN.matcher(color).matches()) {
            throw new MediaProcessingException("Unsupported pad color: " + color);
        }
    }

    private static void requireSafeFilterToken(String field, String value) {
        if (!value.isEmpty() && !SAFE_FILTER_TOKEN_PATTERN.matcher(value).matches()) {
            throw new MediaProcessingException(
                    "Unsupported " + field + " for an FFmpeg filter: " + value);
        }
    }

    private static void validateSubtitles(PostProcessOperation.BurnSubtitles subtitles) {
        Path file = MediaFiles.requireLocalFile(subtitles.subtitles());
        if (!subtitles.burnIn() && IMAGE_SUBTITLE_EXTENSIONS.contains(MediaFiles.extensionOf(file))) {
            throw new MediaProcessingException("Cannot mux "
                    + MediaFiles.extensionOf(file)
                    + " subtitles as an MP4 mov_text stream; burn them in with burnIn=true: " + file);
        }
    }

    private static boolean isNoOp(PostProcessOperation operation, boolean hasAudio) {
        return switch (operation) {
            case PostProcessOperation.Retime retime -> retime.factor() == 1.0;
            case PostProcessOperation.NormalizeLoudness ignored -> !hasAudio;
            case PostProcessOperation.ResampleAudio ignored -> !hasAudio;
            default -> false;
        };
    }

    private List<String> operationArguments(PostProcessOperation operation, String input,
                                            Path output, boolean hasAudio) {
        List<String> arguments = new ArrayList<>();
        if (operation instanceof PostProcessOperation.Trim trim) {
            arguments.add("-ss");
            arguments.add(seconds(trim.start()));
        }
        arguments.add("-i");
        arguments.add(input);
        switch (operation) {
            case PostProcessOperation.Retime retime -> {
                arguments.add("-vf");
                arguments.add("setpts=PTS*" + number(retime.factor()));
                if (hasAudio) {
                    arguments.add("-af");
                    arguments.add(atempoChain(retime.factor()));
                }
            }
            case PostProcessOperation.Trim trim -> {
                arguments.add("-t");
                arguments.add(seconds(trim.duration()));
            }
            case PostProcessOperation.SetFrameRate frameRate -> {
                arguments.add("-vf");
                arguments.add("fps=" + frameRate.framesPerSecond());
            }
            case PostProcessOperation.Scale scale -> {
                arguments.add("-vf");
                arguments.add("scale=" + scale.resolution().width() + ":"
                        + scale.resolution().height() + ":flags=lanczos");
            }
            case PostProcessOperation.Crop crop -> {
                arguments.add("-vf");
                arguments.add(cropFilter(crop.aspectRatio()));
            }
            case PostProcessOperation.Pad pad -> {
                arguments.add("-vf");
                arguments.add(padFilter(pad.aspectRatio(), pad.color()));
            }
            case PostProcessOperation.MuxAudio mux -> {
                return muxArguments(arguments, mux, output);
            }
            case PostProcessOperation.NormalizeLoudness loudness -> {
                if (hasAudio) {
                    arguments.add("-af");
                    arguments.add(loudnorm(loudness.targetLufs()));
                }
            }
            case PostProcessOperation.ResampleAudio resample -> {
                if (hasAudio) {
                    arguments.add("-af");
                    arguments.add("aresample=" + resample.sampleRate());
                    arguments.add("-ac");
                    arguments.add(Integer.toString(resample.channels()));
                }
            }
            case PostProcessOperation.ToneMap toneMap -> {
                arguments.add("-vf");
                arguments.add(toneMapFilter(toneMap));
            }
            case PostProcessOperation.SetVariableFrameRate variableFrameRate -> {
                arguments.add("-fps_mode");
                arguments.add(variableFrameRate.enabled() ? "vfr" : "cfr");
            }
            case PostProcessOperation.BurnSubtitles subtitles -> {
                return subtitlesArguments(arguments, subtitles, output, hasAudio);
            }
            case PostProcessOperation.MotionInterpolation interpolation -> {
                arguments.add("-vf");
                arguments.add("minterpolate=fps=" + interpolation.targetFramesPerSecond()
                        + ":mi_mode=" + interpolation.algorithm());
            }
            case PostProcessOperation.Crossfade ignored -> throw new MediaProcessingException(
                    "Crossfade is only valid when concatenating video sources: " + operation);
            case PostProcessOperation.RubberbandRetime ignored -> throw unsupported(operation);
            case PostProcessOperation.RemoveSilence ignored -> throw unsupported(operation);
            case PostProcessOperation.TruePeakLimit ignored -> throw unsupported(operation);
            case PostProcessOperation.TruePeakLimitOversampled ignored -> throw unsupported(operation);
            case PostProcessOperation.ChannelLayout ignored -> throw unsupported(operation);
            case PostProcessOperation.ResizeImage ignored -> throw unsupported(operation);
            case PostProcessOperation.CropImage ignored -> throw unsupported(operation);
            case PostProcessOperation.PadImage ignored -> throw unsupported(operation);
            case PostProcessOperation.AutoOrient ignored -> throw unsupported(operation);
            case PostProcessOperation.ApplyIccProfile ignored -> throw unsupported(operation);
            case PostProcessOperation.SmartCrop ignored -> throw unsupported(operation);
        }
        arguments.add("-map");
        arguments.add("0:v:0");
        if (hasAudio) {
            arguments.add("-map");
            arguments.add("0:a:0?");
        } else {
            arguments.add("-an");
        }
        appendEncoding(arguments, hasAudio);
        arguments.add(output.toString());
        return arguments;
    }

    private List<String> muxArguments(List<String> arguments, PostProcessOperation.MuxAudio mux,
                                            Path output) {
        Path audio = MediaFiles.requireLocalFile(mux.audio());
        arguments.add("-i");
        arguments.add(audio.toString());
        boolean filterAudio = mux.stretchFactor() != 1.0 || mux.normalizeLoudness();
        if (filterAudio) {
            List<String> filters = new ArrayList<>(2);
            if (mux.stretchFactor() != 1.0) {
                filters.add(atempoChain(mux.stretchFactor()));
            }
            if (mux.normalizeLoudness()) {
                filters.add(loudnorm(DEFAULT_MUX_LOUDNESS_LUFS));
            }
            arguments.add("-filter_complex");
            arguments.add("[1:a:0]" + String.join(",", filters) + "[muxed]");
            arguments.add("-map");
            arguments.add("0:v:0");
            if (!mux.replaceOriginalAudio()) {
                arguments.add("-map");
                arguments.add("0:a?");
            }
            arguments.add("-map");
            arguments.add("[muxed]");
        } else {
            arguments.add("-map");
            arguments.add("0:v:0");
            if (!mux.replaceOriginalAudio()) {
                arguments.add("-map");
                arguments.add("0:a?");
            }
            arguments.add("-map");
            arguments.add("1:a:0");
        }
        appendEncoding(arguments, true);
        arguments.add(output.toString());
        return arguments;
    }

    private List<String> subtitlesArguments(List<String> arguments,
                                                   PostProcessOperation.BurnSubtitles subtitles,
                                                   Path output, boolean hasAudio) {
        Path subtitleFile = MediaFiles.requireLocalFile(subtitles.subtitles());
        if (subtitles.burnIn()) {
            arguments.add("-vf");
            arguments.add("subtitles=" + escapeFilterValue(subtitleFile));
        } else {
            arguments.add("-i");
            arguments.add(subtitleFile.toString());
        }
        arguments.add("-map");
        arguments.add("0:v:0");
        if (hasAudio) {
            arguments.add("-map");
            arguments.add("0:a:0?");
        } else {
            arguments.add("-an");
        }
        if (!subtitles.burnIn()) {
            arguments.add("-map");
            arguments.add("1:s:0");
            arguments.add("-c:s");
            arguments.add(MOV_TEXT_SUBTITLE_CODEC);
            if (!subtitles.language().isEmpty()) {
                arguments.add("-metadata:s:s:0");
                arguments.add("language=" + subtitles.language());
            }
        }
        appendEncoding(arguments, hasAudio);
        arguments.add(output.toString());
        return arguments;
    }

    private List<String> softSubtitleArguments(
            String input, PostProcessOperation.BurnSubtitles subtitles, Path target, boolean hasAudio) {
        Path subtitleFile = MediaFiles.requireLocalFile(subtitles.subtitles());
        List<String> arguments = new ArrayList<>();
        arguments.add("-i");
        arguments.add(input);
        arguments.add("-i");
        arguments.add(subtitleFile.toString());
        arguments.add("-map");
        arguments.add("0:v:0");
        if (hasAudio) {
            arguments.add("-map");
            arguments.add("0:a:0?");
            arguments.add("-c:a");
            arguments.add("copy");
        } else {
            arguments.add("-an");
        }
        arguments.add("-map");
        arguments.add("1:s:0");
        arguments.add("-c:v");
        arguments.add("copy");
        arguments.add("-c:s");
        arguments.add(MOV_TEXT_SUBTITLE_CODEC);
        if (!subtitles.language().isEmpty()) {
            arguments.add("-metadata:s:s:0");
            arguments.add("language=" + subtitles.language());
        }
        arguments.addAll(encodingProfile.outputOptions());
        arguments.add("-f");
        arguments.add(encodingProfile.container());
        arguments.add(target.toString());
        return arguments;
    }

    private List<String> transcodeArguments(String input, Path target, boolean hasAudio) {
        List<String> arguments = new ArrayList<>();
        arguments.add("-i");
        arguments.add(input);
        arguments.add("-map");
        arguments.add("0:v:0");
        if (hasAudio) {
            arguments.add("-map");
            arguments.add("0:a:0?");
        } else {
            arguments.add("-an");
        }
        appendEncoding(arguments, hasAudio);
        arguments.add(target.toString());
        return arguments;
    }

    private void appendEncoding(List<String> arguments, boolean hasAudio) {
        arguments.add("-c:v");
        arguments.add(encodingProfile.videoCodec());
        arguments.addAll(encodingProfile.videoOptions());
        arguments.add("-pix_fmt");
        arguments.add(encodingProfile.pixelFormat());
        if (hasAudio) {
            arguments.add("-c:a");
            arguments.add(encodingProfile.audioCodec());
            arguments.add("-b:a");
            arguments.add(encodingProfile.audioBitrate());
        }
        arguments.addAll(encodingProfile.outputOptions());
        arguments.add("-f");
        arguments.add(encodingProfile.container());
    }

    private static String cropFilter(AspectRatio aspectRatio) {
        String ratio = aspectRatio.width() + "/" + aspectRatio.height();
        String inverse = aspectRatio.height() + "/" + aspectRatio.width();
        return "crop=w=2*trunc(min(iw\\,ih*" + ratio + ")/2)"
                + ":h=2*trunc(min(ih\\,iw*" + inverse + ")/2)"
                + ":x=(iw-ow)/2:y=(ih-oh)/2";
    }

    private static String padFilter(AspectRatio aspectRatio, String color) {
        String ratio = aspectRatio.width() + "/" + aspectRatio.height();
        String inverse = aspectRatio.height() + "/" + aspectRatio.width();
        return "pad=w=2*trunc(max(iw\\,ih*" + ratio + ")/2)"
                + ":h=2*trunc(max(ih\\,iw*" + inverse + ")/2)"
                + ":x=(ow-iw)/2:y=(oh-ih)/2:color=" + color;
    }

    /**
     * Builds the HDR-to-SDR tone-mapping chain. Linearisation and tone mapping happen in 32-bit
     * float RGB so the {@code tonemap} filter receives the linear light it expects; the final
     * zscale conversion encodes the mapped values with the requested transfer, matrix and TV
     * range. Blank components fall back to BT.709 because the chain must end in a defined SDR
     * volume.
     */
    private String toneMapFilter(PostProcessOperation.ToneMap toneMap) {
        String primaries = blankToDefault(toneMap.targetPrimaries(), DEFAULT_SDR_PRIMARIES);
        String transfer = blankToDefault(toneMap.targetTransfer(), DEFAULT_SDR_TRANSFER);
        String matrix = blankToDefault(toneMap.targetMatrix(), DEFAULT_SDR_MATRIX);
        return "zscale=t=linear,format=gbrpf32le,zscale=p=" + primaries
                + ",tonemap=tonemap=" + TONEMAP_ALGORITHM + ":desat=" + TONEMAP_DESATURATION
                + ":peak=" + number(toneMap.peakNits())
                + ",zscale=t=" + transfer + ":m=" + matrix + ":r=tv,format="
                + encodingProfile.pixelFormat();
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    /**
     * Quotes and escapes a file path for use as a single FFmpeg filter option value. The quotes
     * protect filtergraph delimiters, while the backslash escapes the {@code :} and {@code '}
     * characters that the filter option parser consumes.
     */
    private static String escapeFilterValue(Path path) {
        String value = path.toAbsolutePath().normalize().toString().replace('\\', '/');
        StringBuilder escaped = new StringBuilder(value.length() + 8);
        escaped.append('\'');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '\\', '\'', ':' -> escaped.append('\\').append(character);
                default -> escaped.append(character);
            }
        }
        escaped.append('\'');
        return escaped.toString();
    }

    private static String loudnorm(double targetLufs) {
        return "loudnorm=I=" + number(targetLufs)
                + ":TP=" + number(DEFAULT_LOUDNESS_TRUE_PEAK)
                + ":LRA=" + number(DEFAULT_LOUDNESS_RANGE);
    }

    /**
     * Builds a pitch-preserving atempo chain. The supplied factor is an output/input duration
     * multiplier, so the playback speed multiplier is its inverse. Single atempo filters are
     * limited to the {@code [0.5, 2.0]} range, hence the chain for extreme factors.
     */
    private static String atempoChain(double stretchFactor) {
        double speed = 1.0 / stretchFactor;
        List<String> stages = new ArrayList<>();
        while (speed < 0.5 - 1.0e-9) {
            stages.add("atempo=0.5");
            speed /= 0.5;
        }
        while (speed > 2.0 + 1.0e-9) {
            stages.add("atempo=2");
            speed /= 2.0;
        }
        stages.add("atempo=" + number(speed));
        return String.join(",", stages);
    }

    private static String number(double value) {
        String text = Double.toString(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    private static String seconds(Duration duration) {
        long millis = duration.toMillis();
        long whole = millis / 1000;
        int fraction = (int) (millis % 1000);
        if (fraction == 0) {
            return Long.toString(whole);
        }
        String digits = String.format(Locale.ROOT, "%03d", fraction);
        int end = digits.length();
        while (end > 0 && digits.charAt(end - 1) == '0') {
            end--;
        }
        return whole + "." + digits.substring(0, end);
    }

    private Probe probe(Path source) {
        ExecutionResult result = ffmpeg.run(List.of("-i", source.toString()));
        String diagnostics = result.stderr().isBlank() ? result.stdout() : result.stderr();
        return Probe.parse(diagnostics);
    }

    private static Optional<Resolution> knownResolution(List<Probe> probes) {
        return probes.stream()
                .map(Probe::resolution)
                .flatMap(Optional::stream)
                .findFirst()
                .map(FfmpegVideoPostProcessor::evenResolution);
    }

    private static String commonFrameRate(List<Probe> probes) {
        return probes.stream()
                .map(Probe::frameRate)
                .flatMap(Optional::stream)
                .findFirst()
                .orElse(DEFAULT_CONCAT_FRAME_RATE);
    }

    private String concatFilter(List<Probe> probes, Resolution resolution, String frameRate,
                                       boolean withAudio) {
        StringBuilder filter = new StringBuilder();
        for (int index = 0; index < probes.size(); index++) {
            if (filter.length() > 0) {
                filter.append(';');
            }
            appendConcatVideoGraph(filter, index, resolution, frameRate);
            if (withAudio) {
                filter.append(';');
                appendConcatAudioGraph(filter, index, probes.get(index));
            }
        }
        filter.append(';');
        for (int index = 0; index < probes.size(); index++) {
            filter.append("[v").append(index).append(']');
            if (withAudio) {
                filter.append("[a").append(index).append(']');
            }
        }
        filter.append("concat=n=").append(probes.size())
                .append(":v=1:a=").append(withAudio ? 1 : 0)
                .append(withAudio ? "[v][a]" : "[v]");
        return filter.toString();
    }

    /**
     * Builds the cross-fade graph: one normalization chain per input, then chained video
     * {@code xfade} transitions and matching audio {@code acrossfade} transitions. The offset of
     * every transition is the duration accumulated so far minus the cross-fade duration, which is
     * the point where the next segment starts overlapping the composed stream.
     */
    private String crossfadeFilter(List<Probe> probes, Resolution resolution, String frameRate,
                                          Duration crossfade) {
        StringBuilder filter = new StringBuilder();
        for (int index = 0; index < probes.size(); index++) {
            if (filter.length() > 0) {
                filter.append(';');
            }
            appendConcatVideoGraph(filter, index, resolution, frameRate);
            filter.append(';');
            appendConcatAudioGraph(filter, index, probes.get(index));
        }
        String transitionDuration = seconds(crossfade);
        Duration accumulated = probes.get(0).duration().orElseThrow();
        for (int index = 1; index < probes.size(); index++) {
            Duration offset = accumulated.minus(crossfade);
            String videoInput = index == 1 ? "[v0]" : "[vx" + (index - 1) + "]";
            String videoOutput = index == probes.size() - 1 ? "[v]" : "[vx" + index + "]";
            filter.append(';').append(videoInput)
                    .append("[v").append(index).append(']')
                    .append("xfade=transition=").append(CROSSFADE_TRANSITION)
                    .append(":duration=").append(transitionDuration)
                    .append(":offset=").append(seconds(offset))
                    .append(videoOutput);
            accumulated = accumulated.plus(probes.get(index).duration().orElseThrow())
                    .minus(crossfade);
        }
        for (int index = 1; index < probes.size(); index++) {
            String audioInput = index == 1 ? "[a0]" : "[ax" + (index - 1) + "]";
            String audioOutput = index == probes.size() - 1 ? "[a]" : "[ax" + index + "]";
            filter.append(';').append(audioInput)
                    .append("[a").append(index).append(']')
                    .append("acrossfade=d=").append(transitionDuration)
                    .append(":c1=tri:c2=tri")
                    .append(audioOutput);
        }
        return filter.toString();
    }

    private void appendConcatVideoGraph(StringBuilder filter, int index, Resolution resolution,
                                               String frameRate) {
        filter.append('[').append(index).append(":v:0]")
                .append("scale=").append(resolution.width()).append(':').append(resolution.height())
                .append(":force_original_aspect_ratio=decrease,")
                .append("pad=").append(resolution.width()).append(':').append(resolution.height())
                .append(":(ow-iw)/2:(oh-ih)/2,setsar=1,fps=").append(frameRate)
                .append(",setpts=PTS-STARTPTS,format=").append(encodingProfile.pixelFormat())
                .append("[v").append(index).append(']');
    }

    private static void appendConcatAudioGraph(StringBuilder filter, int index, Probe probe) {
        if (probe.hasAudio()) {
            filter.append('[').append(index).append(":a:0]")
                    .append("aresample=48000,asetpts=PTS-STARTPTS,")
                    .append("aformat=sample_fmts=fltp:channel_layouts=stereo[a")
                    .append(index).append(']');
        } else {
            filter.append("anullsrc=channel_layout=stereo:sample_rate=48000,atrim=duration=")
                    .append(seconds(probe.duration().orElseThrow()))
                    .append(",asetpts=PTS-STARTPTS[a").append(index).append(']');
        }
    }

    private static Optional<Duration> totalDuration(List<Probe> probes) {
        Duration total = Duration.ZERO;
        for (Probe probe : probes) {
            Optional<Duration> duration = probe.duration();
            if (duration.isEmpty()) {
                return Optional.empty();
            }
            total = total.plus(duration.get());
        }
        return Optional.of(total);
    }

    private static Resolution evenResolution(Resolution resolution) {
        return new Resolution(
                Math.max(2, resolution.width() - resolution.width() % 2),
                Math.max(2, resolution.height() - resolution.height() % 2));
    }

    private static Duration scaled(Duration duration, double factor) {
        return Duration.ofMillis(Math.max(0L, Math.round(duration.toMillis() * factor)));
    }

    private static Resolution cropResolution(Resolution input, AspectRatio aspectRatio) {
        double ratio = aspectRatio.ratio();
        int width = evenFloor(Math.min(input.width(), input.height() * ratio));
        int height = evenFloor(Math.min(input.height(), input.width() / ratio));
        return new Resolution(Math.max(2, width), Math.max(2, height));
    }

    private static Resolution padResolution(Resolution input, AspectRatio aspectRatio) {
        double ratio = aspectRatio.ratio();
        int width = evenFloor(Math.max(input.width(), input.height() * ratio));
        int height = evenFloor(Math.max(input.height(), input.width() / ratio));
        return new Resolution(Math.max(2, width), Math.max(2, height));
    }

    private static int evenFloor(double value) {
        return (int) (Math.floor(value / 2.0) * 2.0);
    }

    private static Path createWorkspace() {
        try {
            return Files.createTempDirectory("cuckoo4j-video-");
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot create a temporary video workspace", exception);
        }
    }

    private static void deleteWorkspace(Path workspace) {
        if (workspace == null) {
            return;
        }
        try (Stream<Path> paths = Files.walk(workspace)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort cleanup; a leftover temporary file must not fail the operation.
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }

    /**
     * Values discovered from FFmpeg's input diagnostics. When no stream information is available
     * both stream kinds are assumed present so the processing command gets a chance to run.
     */
    private record Probe(
            Optional<Duration> duration,
            Optional<Resolution> resolution,
            Optional<String> frameRate,
            boolean hasVideo,
            boolean hasAudio) {

        static Probe parse(String diagnostics) {
            Optional<Duration> duration = Optional.empty();
            Optional<Resolution> resolution = Optional.empty();
            Optional<String> frameRate = Optional.empty();
            boolean video = false;
            boolean audio = false;
            boolean sawStream = false;
            if (diagnostics != null) {
                for (String line : diagnostics.split("\\R")) {
                    if (!line.contains("Stream #")) {
                        continue;
                    }
                    sawStream = true;
                    if (line.contains(": Video:")) {
                        video = true;
                        if (resolution.isEmpty()) {
                            resolution = parseResolution(line);
                        }
                        if (frameRate.isEmpty()) {
                            frameRate = parseFrameRate(line);
                        }
                    } else if (line.contains(": Audio:")) {
                        audio = true;
                    }
                }
                duration = parseDuration(diagnostics);
            }
            if (!sawStream) {
                return new Probe(duration, resolution, frameRate, true, true);
            }
            return new Probe(duration, resolution, frameRate, video, audio);
        }

        private static Optional<Duration> parseDuration(String text) {
            Matcher matcher = DURATION_PATTERN.matcher(text);
            if (!matcher.find()) {
                return Optional.empty();
            }
            long hours = Long.parseLong(matcher.group(1));
            long minutes = Long.parseLong(matcher.group(2));
            double seconds = Double.parseDouble(matcher.group(3));
            return Optional.of(Duration.ofHours(hours)
                    .plusMinutes(minutes)
                    .plusNanos(Math.round(seconds * 1_000_000_000d)));
        }

        private static Optional<Resolution> parseResolution(String line) {
            Matcher matcher = RESOLUTION_PATTERN.matcher(line);
            if (!matcher.find()) {
                return Optional.empty();
            }
            return Optional.of(new Resolution(
                    Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2))));
        }

        private static Optional<String> parseFrameRate(String line) {
            Matcher matcher = FRAME_RATE_PATTERN.matcher(line);
            if (!matcher.find()) {
                return Optional.empty();
            }
            return Optional.of(number(Double.parseDouble(matcher.group(1))));
        }
    }

    /**
     * Best-known output metadata, updated as operations are applied.
     */
    private record Metadata(Optional<Duration> duration, Optional<Resolution> resolution) {

        Metadata apply(PostProcessOperation operation) {
            return switch (operation) {
                case PostProcessOperation.Retime retime -> new Metadata(
                        duration.map(value -> scaled(value, retime.factor())), resolution);
                case PostProcessOperation.Trim trim -> new Metadata(
                        Optional.of(trim.duration()), resolution);
                case PostProcessOperation.SetFrameRate ignored -> this;
                case PostProcessOperation.Scale scale -> new Metadata(
                        duration, Optional.of(scale.resolution()));
                case PostProcessOperation.Crop crop -> new Metadata(duration,
                        resolution.map(value -> cropResolution(value, crop.aspectRatio())));
                case PostProcessOperation.Pad pad -> new Metadata(duration,
                        resolution.map(value -> padResolution(value, pad.aspectRatio())));
                case PostProcessOperation.MuxAudio ignored -> this;
                case PostProcessOperation.NormalizeLoudness ignored -> this;
                case PostProcessOperation.ResampleAudio ignored -> this;
                case PostProcessOperation.ToneMap ignored -> this;
                case PostProcessOperation.SetVariableFrameRate ignored -> this;
                case PostProcessOperation.BurnSubtitles ignored -> this;
                case PostProcessOperation.MotionInterpolation ignored -> this;
                case PostProcessOperation.TruePeakLimitOversampled ignored -> this;
                case PostProcessOperation.Crossfade ignored -> throw new MediaProcessingException(
                        "Crossfade is only valid when concatenating video sources: " + operation);
                case PostProcessOperation.RubberbandRetime ignored -> throw unsupported(operation);
                case PostProcessOperation.RemoveSilence ignored -> throw unsupported(operation);
                case PostProcessOperation.TruePeakLimit ignored -> throw unsupported(operation);
                case PostProcessOperation.ChannelLayout ignored -> throw unsupported(operation);
                case PostProcessOperation.ResizeImage ignored -> throw unsupported(operation);
                case PostProcessOperation.CropImage ignored -> throw unsupported(operation);
                case PostProcessOperation.PadImage ignored -> throw unsupported(operation);
                case PostProcessOperation.AutoOrient ignored -> throw unsupported(operation);
                case PostProcessOperation.ApplyIccProfile ignored -> throw unsupported(operation);
                case PostProcessOperation.SmartCrop ignored -> throw unsupported(operation);
            };
        }
    }
}