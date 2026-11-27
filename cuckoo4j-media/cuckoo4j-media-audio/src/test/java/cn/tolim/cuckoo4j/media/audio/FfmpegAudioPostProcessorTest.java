package cn.tolim.cuckoo4j.media.audio;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.media.CommandExecutor;
import cn.tolim.cuckoo4j.media.ExecutionResult;
import cn.tolim.cuckoo4j.media.FfmpegCommandExecutor;
import cn.tolim.cuckoo4j.media.FfmpegLocator;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FfmpegAudioPostProcessorTest {

    private static final Path FFMPEG = Path.of("/opt/cuckoo4j/bin/ffmpeg");
    private static final String RUBBERBAND_FILTER_LISTING = """
            Filters:
              T.. = Timeline support
              ... aformat          A->A       Convert the input audio format.
              ... rubberband       A->A       Apply time-stretching and pitch-shifting.
            """;

    @TempDir
    Path tempDir;

    private final RecordingExecutor executor = new RecordingExecutor();
    private final FfmpegAudioPostProcessor processor =
            new FfmpegAudioPostProcessor(new FfmpegCommandExecutor(FFMPEG, executor));

    @Test
    void retimeFactorTwoSlowsDownWithReciprocalAtempo() throws IOException {
        Path target = target("nested/deep/half-speed.wav");

        MediaArtifact artifact = processor.process(source("input.wav").toUri(), target,
                List.of(new PostProcessOperation.Retime(2.0)));

        List<String> command = executor.onlyCommand();
        String filter = filterOf(command);
        assertEquals(List.of("atempo=0.5"), filterStages(filter));
        assertEquals(1.0 / 2.0, atempoProduct(filter), 1e-12);
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertTrue(command.contains("-vn"));
        assertTrue(Files.isDirectory(target.getParent()));
        assertEquals(target.toAbsolutePath(), Path.of(artifact.location()));
        assertEquals(Modality.AUDIO, artifact.modality());
        assertEquals("audio/wav", artifact.mimeType());
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void retimeFactorQuarterChainsTwoTempoStages() throws IOException {
        MediaArtifact artifact = processor.process(source("input.wav").toUri(), target("fast.wav"),
                List.of(new PostProcessOperation.Retime(0.25)));

        String filter = filterOf(executor.onlyCommand());
        assertEquals(List.of("atempo=2.0", "atempo=2.0"), filterStages(filter));
        assertEquals(1.0 / 0.25, atempoProduct(filter), 1e-12);
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void retimeFactorFourChainsTwoTempoStages() throws IOException {
        MediaArtifact artifact = processor.process(source("input.wav").toUri(), target("slow.wav"),
                List.of(new PostProcessOperation.Retime(4.0)));

        String filter = filterOf(executor.onlyCommand());
        assertEquals(List.of("atempo=0.5", "atempo=0.5"), filterStages(filter));
        assertEquals(1.0 / 4.0, atempoProduct(filter), 1e-12);
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void trimNormalizeAndResampleBecomeOneOrderedFilterChain() throws IOException {
        Path target = target("cleaned.mp3");

        MediaArtifact artifact = processor.process(source("raw.mp3").toUri(), target, List.of(
                new PostProcessOperation.Trim(Duration.ofMillis(1500), Duration.ofMillis(2500)),
                new PostProcessOperation.NormalizeLoudness(-16.0),
                new PostProcessOperation.ResampleAudio(44100, 1)));

        List<String> command = executor.onlyCommand();
        assertEquals("atrim=start=1.5:duration=2.5,asetpts=PTS-STARTPTS,"
                + "loudnorm=I=-16.0:TP=-1.5:LRA=11,aresample=44100", filterOf(command));
        assertEquals("1", valueAfter(command, "-ac"));
        assertTrue(command.contains("-vn"));
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertEquals(Optional.of(Duration.ofMillis(2500)), artifact.duration());
        assertEquals("audio/mpeg", artifact.mimeType());
    }

    @Test
    void operationsRunInListOrderAndRetimeScalesTrimmedDuration() throws IOException {
        MediaArtifact artifact = processor.process(source("input.wav").toUri(), target("ordered.wav"),
                List.of(
                        new PostProcessOperation.Retime(2.0),
                        new PostProcessOperation.Trim(Duration.ZERO, Duration.ofSeconds(3)),
                        new PostProcessOperation.Retime(0.5)));

        String filter = filterOf(executor.onlyCommand());
        assertEquals(List.of("atempo=0.5", "atrim=start=0:duration=3",
                "asetpts=PTS-STARTPTS", "atempo=2.0"), List.of(filter.split(",")));
        assertEquals(Optional.of(Duration.ofMillis(1500)), artifact.duration());
    }

    @Test
    void rubberbandRetimeProbesAvailabilityAndUsesReciprocalTempo() throws IOException {
        RecordingExecutor recording = withRubberband();
        FfmpegAudioPostProcessor rubberbandProcessor =
                new FfmpegAudioPostProcessor(new FfmpegCommandExecutor(FFMPEG, recording));
        Path target = target("rubberband-half-speed.wav");

        MediaArtifact artifact = rubberbandProcessor.process(source("input.wav").toUri(), target,
                List.of(new PostProcessOperation.RubberbandRetime(2.0)));

        assertEquals(2, recording.commands().size(), recording.commands().toString());
        assertTrue(recording.commands().get(0).contains("-filters"),
                recording.commands().toString());
        List<String> command = recording.commands().get(1);
        assertEquals("rubberband=tempo=0.5", filterOf(command));
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertTrue(command.contains("-vn"));
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void rubberbandRetimeScalesKnownTrimDurationWithOutputOverInputFactor() throws IOException {
        RecordingExecutor recording = withRubberband();
        FfmpegAudioPostProcessor rubberbandProcessor =
                new FfmpegAudioPostProcessor(new FfmpegCommandExecutor(FFMPEG, recording));

        MediaArtifact artifact = rubberbandProcessor.process(source("input.wav").toUri(),
                target("rubberband-fast.wav"), List.of(
                        new PostProcessOperation.Trim(Duration.ZERO, Duration.ofSeconds(4)),
                        new PostProcessOperation.RubberbandRetime(0.5)));

        String filter = filterOf(recording.commands().get(1));
        assertEquals(List.of("atrim=start=0:duration=4", "asetpts=PTS-STARTPTS",
                "rubberband=tempo=2"), filterStages(filter));
        assertEquals(Optional.of(Duration.ofSeconds(2)), artifact.duration());
    }

    @Test
    void rubberbandCanFallBackToAtempoWhenExplicitlyAllowed() throws IOException {
        RecordingExecutor recording = new RecordingExecutor();
        FfmpegAudioPostProcessor fallbackProcessor = new FfmpegAudioPostProcessor(
                new FfmpegCommandExecutor(FFMPEG, recording), true);
        Path target = target("rubberband-fallback.wav");

        MediaArtifact artifact = fallbackProcessor.process(source("input.wav").toUri(), target,
                List.of(new PostProcessOperation.RubberbandRetime(2.0)));

        List<String> command = recording.commands().stream()
                .filter(arguments -> !arguments.contains("-filters"))
                .findFirst()
                .orElseThrow();
        String filter = filterOf(command);
        assertEquals(List.of("atempo=0.5"), filterStages(filter));
        assertEquals("atempo", artifact.attributes().get("cuckoo4j.rubberbandFallback"));
    }

    @Test
    void oversampledTruePeakLimiterResamplesAroundAlimiter() throws IOException {
        Path target = target("oversampled-peak.wav");

        processor.process(source("input.wav").toUri(), target,
                List.of(new PostProcessOperation.TruePeakLimitOversampled(-1.0, 192_000, 48_000)));

        List<String> stages = filterStages(filterOf(executor.onlyCommand()));
        assertTrue(stages.contains("aresample=192000"), stages.toString());
        assertTrue(stages.stream().anyMatch(stage -> stage.startsWith("alimiter=limit=")),
                stages.toString());
        assertEquals("aresample=48000", stages.getLast());
    }

    @Test
    void rubberbandRetimeFailsClearlyWhenFilterIsUnavailable() throws IOException {
        Path target = target("missing-rubberband.wav");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source("input.wav").toUri(), target,
                        List.of(new PostProcessOperation.RubberbandRetime(2.0))));

        assertTrue(exception.getMessage().contains("rubberband"), exception.getMessage());
        assertTrue(exception.getMessage().contains("librubberband"), exception.getMessage());
        assertTrue(exception.getMessage().contains("no fallback"), exception.getMessage());
        assertEquals(1, executor.commands().size());
        assertTrue(executor.commands().get(0).contains("-filters"));
        assertTrue(executor.commands().stream().noneMatch(command -> command.contains("-af")));
    }

    @Test
    void rubberbandAvailabilityProbeFailureIsReported() throws IOException {
        RecordingExecutor failingProbe = new RecordingExecutor(command ->
                command.contains("-filters")
                        ? new ExecutionResult(1, "", "filter discovery failed", Duration.ZERO)
                        : new ExecutionResult(0, "", "", Duration.ZERO));
        FfmpegAudioPostProcessor failingProcessor = new FfmpegAudioPostProcessor(
                new FfmpegCommandExecutor(FFMPEG, failingProbe));

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> failingProcessor.process(source("input.wav").toUri(),
                        target("probe-failure.wav"),
                        List.of(new PostProcessOperation.RubberbandRetime(2.0))));

        assertTrue(exception.getMessage().contains("Cannot determine"),
                exception.getMessage());
        assertTrue(exception.getMessage().contains("filter discovery failed"),
                exception.getMessage());
        assertEquals(1, failingProbe.commands().size());
    }

    @Test
    void rubberbandExecutionFailureIsTranslatedToTheAvailabilityError() throws IOException {
        RecordingExecutor recording = new RecordingExecutor(command -> {
            if (command.contains("-filters")) {
                return new ExecutionResult(0, RUBBERBAND_FILTER_LISTING, "", Duration.ZERO);
            }
            return new ExecutionResult(1, "", "No such filter: 'rubberband'", Duration.ZERO);
        });
        FfmpegAudioPostProcessor failingProcessor = new FfmpegAudioPostProcessor(
                new FfmpegCommandExecutor(FFMPEG, recording));

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> failingProcessor.process(source("input.wav").toUri(),
                        target("filter-load-failure.wav"),
                        List.of(new PostProcessOperation.RubberbandRetime(2.0))));

        assertTrue(exception.getMessage().contains("librubberband"), exception.getMessage());
        assertTrue(exception.getMessage().contains("no fallback"), exception.getMessage());
        assertTrue(exception.getCause().getMessage().contains("No such filter"),
                exception.getCause().getMessage());
        assertEquals(2, recording.commands().size());
    }

    @Test
    void removeSilenceChainsSilenceremoveBetweenTrimAndResample() throws IOException {
        MediaArtifact artifact = processor.process(source("raw.wav").toUri(), target("clean.wav"),
                List.of(
                        new PostProcessOperation.Trim(Duration.ofSeconds(1), Duration.ofSeconds(2)),
                        new PostProcessOperation.RemoveSilence(-35.0, Duration.ofMillis(500)),
                        new PostProcessOperation.ResampleAudio(44100, 2)));

        List<String> command = executor.onlyCommand();
        assertEquals("atrim=start=1:duration=2,asetpts=PTS-STARTPTS,"
                + "silenceremove=start_periods=1:start_duration=0.5:start_threshold=-35dB"
                + ":stop_periods=-1:stop_duration=0.5:stop_threshold=-35dB,"
                + "aresample=44100", filterOf(command));
        assertEquals("2", valueAfter(command, "-ac"));
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void removeSilenceFormatsFractionalThresholdAndMinimumDuration() throws IOException {
        processor.process(source("raw.wav").toUri(), target("fractional.wav"),
                List.of(new PostProcessOperation.RemoveSilence(-47.5, Duration.ofMillis(1250))));

        assertEquals("silenceremove=start_periods=1:start_duration=1.25:start_threshold=-47.5dB"
                + ":stop_periods=-1:stop_duration=1.25:stop_threshold=-47.5dB",
                filterOf(executor.onlyCommand()));
    }

    @Test
    void truePeakLimitConvertsDbtpToLinearAlimiterLimit() throws IOException {
        processor.process(source("loud.wav").toUri(), target("minus-one.wav"),
                List.of(new PostProcessOperation.TruePeakLimit(-1.0)));
        assertEquals("alimiter=limit=0.891251:level=0",
                filterOf(executor.commands().get(0)));

        processor.process(source("loud.wav").toUri(), target("alimiter-floor.wav"),
                List.of(new PostProcessOperation.TruePeakLimit(-24.0824)));
        assertEquals("alimiter=limit=0.0625:level=0",
                filterOf(executor.commands().get(1)));
    }

    @Test
    void truePeakLimitRejectsCeilingsBelowAlimiterRange() throws IOException {
        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source("loud.wav").toUri(), target("too-quiet.wav"),
                        List.of(new PostProcessOperation.TruePeakLimit(-30.0))));

        assertTrue(exception.getMessage().contains("alimiter"), exception.getMessage());
        assertTrue(exception.getMessage().contains("0.0625"), exception.getMessage());
        assertTrue(exception.getMessage().contains("-24.08"), exception.getMessage());
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void channelLayoutForcesAformatChannelLayout() throws IOException {
        processor.process(source("stereo.wav").toUri(), target("mono.wav"),
                List.of(new PostProcessOperation.ChannelLayout("mono")));
        assertEquals("aformat=channel_layouts=mono", filterOf(executor.onlyCommand()));

        processor.process(source("stereo.wav").toUri(), target("surround.wav"),
                List.of(new PostProcessOperation.ChannelLayout("5.1(side)")));
        assertEquals("aformat=channel_layouts=5.1(side)",
                filterOf(executor.commands().get(1)));
    }

    @Test
    void channelLayoutAfterResampleOverridesTheOutputChannelOption() throws IOException {
        processor.process(source("stereo.wav").toUri(), target("relaid.wav"), List.of(
                new PostProcessOperation.ResampleAudio(44100, 1),
                new PostProcessOperation.ChannelLayout("stereo")));

        List<String> command = executor.onlyCommand();
        assertEquals("aresample=44100,aformat=channel_layouts=stereo", filterOf(command));
        assertFalse(command.contains("-ac"), command.toString());
    }

    @Test
    void blankChannelLayoutIsRejectedAtConstruction() {
        assertThrows(IllegalArgumentException.class,
                () -> new PostProcessOperation.ChannelLayout("   "));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void unsafeChannelLayoutIsRejectedBeforeFfmpegRuns() throws IOException {
        PostProcessOperation.ChannelLayout layout =
                new PostProcessOperation.ChannelLayout("stereo,volume=0");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source("input.wav").toUri(), target("unsafe.wav"),
                        List.of(layout)));

        assertTrue(exception.getMessage().contains("channel layout"), exception.getMessage());
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void newAudioOperationsComposeInListOrder() throws IOException {
        RecordingExecutor recording = withRubberband();
        FfmpegAudioPostProcessor rubberbandProcessor =
                new FfmpegAudioPostProcessor(new FfmpegCommandExecutor(FFMPEG, recording));

        rubberbandProcessor.process(source("input.wav").toUri(), target("chain.wav"), List.of(
                new PostProcessOperation.RubberbandRetime(2.0),
                new PostProcessOperation.RemoveSilence(-40.0, Duration.ofMillis(250)),
                new PostProcessOperation.ChannelLayout("stereo"),
                new PostProcessOperation.TruePeakLimit(-1.0)));

        String filter = filterOf(recording.commands().get(1));
        assertEquals(List.of("rubberband=tempo=0.5",
                "silenceremove=start_periods=1:start_duration=0.25:start_threshold=-40dB"
                        + ":stop_periods=-1:stop_duration=0.25:stop_threshold=-40dB",
                "aformat=channel_layouts=stereo",
                "alimiter=limit=0.891251:level=0"), filterStages(filter));
    }

    @Test
    void concatenatesSourcesInOrderIntoExactTarget() throws IOException {
        Path first = source("first.wav");
        Path second = source("second.wav");
        Path third = source("third.wav");
        Path target = target("joined.wav");

        MediaArtifact artifact = processor.concat(
                List.of(first.toUri(), second.toUri(), third.toUri()), target);

        List<String> command = executor.onlyCommand();
        int firstIndex = command.indexOf(first.toString());
        int secondIndex = command.indexOf(second.toString());
        int thirdIndex = command.indexOf(third.toString());
        assertTrue(firstIndex >= 0, command.toString());
        assertTrue(firstIndex < secondIndex && secondIndex < thirdIndex, command.toString());

        String graph = valueAfter(command, "-filter_complex");
        assertTrue(graph.contains("[0:a]"), graph);
        assertTrue(graph.contains("[1:a]"), graph);
        assertTrue(graph.contains("[2:a]"), graph);
        assertTrue(graph.contains("concat=n=3:v=0:a=1[aout]"), graph);
        assertEquals("[aout]", valueAfter(command, "-map"));
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertEquals(target.toAbsolutePath(), Path.of(artifact.location()));
        assertEquals(Modality.AUDIO, artifact.modality());
        assertEquals("audio/wav", artifact.mimeType());
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void singleSourceConcatCopiesFileThroughWithoutFfmpeg() throws IOException {
        Path source = source("clip.wav");
        Path target = target("copy.wav");

        MediaArtifact artifact = processor.concat(List.of(source.toUri()), target);

        assertTrue(executor.commands().isEmpty());
        assertArrayEquals(Files.readAllBytes(source), Files.readAllBytes(target));
        assertEquals(target.toAbsolutePath(), Path.of(artifact.location()));
        assertEquals("audio/wav", artifact.mimeType());
        assertTrue(artifact.duration().isEmpty());
    }

    @Test
    void emptyConcatIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> processor.concat(List.of(), target("empty.wav")));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void rejectsVideoAndImageOnlyOperations() throws IOException {
        Path source = source("input.wav");
        Path target = target("out.wav");
        List<PostProcessOperation> unsupported = List.of(
                new PostProcessOperation.SetFrameRate(30),
                new PostProcessOperation.Scale(Resolution.HD_720),
                new PostProcessOperation.Crop(AspectRatio.WIDESCREEN_16_9),
                PostProcessOperation.Pad.centered(AspectRatio.SQUARE),
                PostProcessOperation.MuxAudio.simple(URI.create("file:///tmp/voice.wav")),
                new PostProcessOperation.ResizeImage(100, 100),
                new PostProcessOperation.CropImage(AspectRatio.SQUARE),
                PostProcessOperation.PadImage.centered(AspectRatio.SQUARE));

        for (PostProcessOperation operation : unsupported) {
            MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                    () -> processor.process(source.toUri(), target, List.of(operation)));
            assertTrue(exception.getMessage().contains(operation.getClass().getSimpleName()),
                    exception.getMessage());
        }
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void rejectsRemainingUnsupportedOperations() throws IOException {
        Path source = source("input.wav");
        Path target = target("out.wav");
        List<PostProcessOperation> unsupported = List.of(
                new PostProcessOperation.ToneMap("bt709", "bt709", "bt709", 100),
                new PostProcessOperation.SetVariableFrameRate(true),
                new PostProcessOperation.BurnSubtitles(
                        URI.create("file:///tmp/subtitles.srt"), "eng", true),
                new PostProcessOperation.Crossfade(Duration.ofMillis(250)),
                new PostProcessOperation.MotionInterpolation("mci", 60),
                new PostProcessOperation.AutoOrient(),
                new PostProcessOperation.ApplyIccProfile(
                        URI.create("file:///tmp/profile.icc"), 0),
                new PostProcessOperation.SmartCrop(
                        AspectRatio.SQUARE, Resolution.HD_720, "center"));

        for (PostProcessOperation operation : unsupported) {
            MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                    () -> processor.process(source.toUri(), target, List.of(operation)));
            assertTrue(exception.getMessage().contains(operation.getClass().getSimpleName()),
                    exception.getMessage());
        }
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void reportsFfmpegFailureAsMediaProcessingException() throws IOException {
        RecordingExecutor failing = new RecordingExecutor(
                new ExecutionResult(1, "", "conversion failed", Duration.ZERO));
        FfmpegAudioPostProcessor failingProcessor = new FfmpegAudioPostProcessor(
                new FfmpegCommandExecutor(FFMPEG, failing));

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> failingProcessor.process(source("broken.wav").toUri(), target("broken.wav"),
                        List.of(new PostProcessOperation.Retime(2.0))));

        assertTrue(exception.getMessage().contains("conversion failed"));
        assertEquals(1, failing.commands().size());
    }

    @Test
    void realQualityOperationsEncodeWhenFfmpegIsAvailable() {
        Assumptions.assumeTrue(FfmpegLocator.isAvailable(), "FFmpeg is not installed");
        FfmpegCommandExecutor ffmpeg = FfmpegCommandExecutor.create();
        Path source = tempDir.resolve("quality-source.wav");
        ffmpeg.execute(List.of(
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=1",
                "-c:a", "pcm_s16le", source.toString()));

        Path target = tempDir.resolve("quality-output.wav");
        FfmpegAudioPostProcessor real = new FfmpegAudioPostProcessor(ffmpeg);
        real.process(source.toUri(), target, List.of(
                new PostProcessOperation.TruePeakLimitOversampled(-1.0, 192_000, 48_000),
                new PostProcessOperation.ChannelLayout("stereo")));

        assertTrue(Files.isRegularFile(target));

        Path fallbackTarget = tempDir.resolve("rubberband-fallback-real.wav");
        FfmpegAudioPostProcessor fallback = new FfmpegAudioPostProcessor(ffmpeg, true);
        MediaArtifact artifact = fallback.process(source.toUri(), fallbackTarget,
                List.of(new PostProcessOperation.RubberbandRetime(1.5)));
        assertTrue(Files.isRegularFile(fallbackTarget));
        if (artifact.attributes().containsKey("cuckoo4j.rubberbandFallback")) {
            assertEquals("atempo", artifact.attributes().get("cuckoo4j.rubberbandFallback"));
        }
    }

    @Test
    void processesAndConcatenatesRealAudioWhenFfmpegIsAvailable() {
        Assumptions.assumeTrue(FfmpegLocator.isAvailable(), "ffmpeg is not installed");

        FfmpegCommandExecutor ffmpeg = FfmpegCommandExecutor.create();
        Path first = tempDir.resolve("tone-a.wav");
        Path second = tempDir.resolve("tone-b.wav");
        generateTone(ffmpeg, first, 440);
        generateTone(ffmpeg, second, 660);
        FfmpegAudioPostProcessor real = new FfmpegAudioPostProcessor(ffmpeg);

        Path stretched = target("stretched.wav");
        MediaArtifact retimed = real.process(first.toUri(), stretched, List.of(
                new PostProcessOperation.Retime(2.0),
                new PostProcessOperation.Trim(Duration.ZERO, Duration.ofSeconds(1)),
                new PostProcessOperation.NormalizeLoudness(-16.0),
                new PostProcessOperation.ResampleAudio(22050, 1)));
        assertTrue(Files.isRegularFile(stretched));
        assertEquals(Optional.of(Duration.ofSeconds(1)), retimed.duration());

        Path joined = target("joined.wav");
        MediaArtifact concatenated = real.concat(List.of(stretched.toUri(), second.toUri()), joined);
        assertTrue(Files.isRegularFile(joined));
        assertEquals(Modality.AUDIO, concatenated.modality());
    }

    private Path source(String name) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, "fake audio payload for " + name);
        return file;
    }

    private Path target(String relative) {
        return tempDir.resolve("out").resolve(relative);
    }

    private static void generateTone(FfmpegCommandExecutor ffmpeg, Path file, int frequency) {
        ffmpeg.execute(List.of("-f", "lavfi", "-i",
                "sine=frequency=" + frequency + ":duration=1", "-ar", "48000", "-ac", "1",
                file.toString()));
    }

    private static String filterOf(List<String> command) {
        int index = command.indexOf("-af");
        assertTrue(index >= 0 && index + 1 < command.size(),
                "expected an -af filter in " + command);
        return command.get(index + 1);
    }

    private static String valueAfter(List<String> command, String option) {
        int index = command.indexOf(option);
        assertTrue(index >= 0 && index + 1 < command.size(),
                "expected " + option + " in " + command);
        return command.get(index + 1);
    }

    private static List<String> filterStages(String filter) {
        return List.of(filter.split(","));
    }

    private static double atempoProduct(String filter) {
        double product = 1.0;
        for (String stage : filter.split(",")) {
            if (stage.startsWith("atempo=")) {
                product *= Double.parseDouble(stage.substring("atempo=".length()));
            }
        }
        return product;
    }

    private static RecordingExecutor withRubberband() {
        return new RecordingExecutor(command -> command.contains("-filters")
                ? new ExecutionResult(0, RUBBERBAND_FILTER_LISTING, "", Duration.ZERO)
                : new ExecutionResult(0, "", "", Duration.ZERO));
    }

    private static final class RecordingExecutor implements CommandExecutor {

        private final List<List<String>> commands = new ArrayList<>();
        private final Function<List<String>, ExecutionResult> responder;

        RecordingExecutor() {
            this(command -> new ExecutionResult(0, "", "", Duration.ZERO));
        }

        RecordingExecutor(ExecutionResult result) {
            this(command -> result);
        }

        RecordingExecutor(Function<List<String>, ExecutionResult> responder) {
            this.responder = responder;
        }

        @Override
        public ExecutionResult execute(List<String> command, Duration timeout) {
            commands.add(List.copyOf(command));
            return responder.apply(command);
        }

        List<List<String>> commands() {
            return List.copyOf(commands);
        }

        List<String> onlyCommand() {
            assertEquals(1, commands.size(), "expected exactly one command: " + commands);
            return commands.get(0);
        }
    }
}