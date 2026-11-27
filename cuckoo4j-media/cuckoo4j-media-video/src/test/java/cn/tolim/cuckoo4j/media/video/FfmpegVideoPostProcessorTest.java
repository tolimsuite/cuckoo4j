package cn.tolim.cuckoo4j.media.video;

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
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FfmpegVideoPostProcessorTest {

    private static final String NO_DURATION_PROBE_DIAGNOSTICS = """
            Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 'source.mp4':
              Stream #0:0[0x1](und): Video: h264 (High) (avc1 / 0x31637661), \
            yuv420p(progressive), 1920x1080, 30 fps, 30 tbr, 15360 tbn
              Stream #0:1[0x2](und): Audio: aac (LC) (mp4a / 0x6134706D), 44100 Hz, \
            stereo, fltp, 128 kb/s
            """;

    private static final String HALF_SECOND_PROBE_DIAGNOSTICS = """
            Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 'source.mp4':
              Duration: 00:00:00.50, start: 0.000000, bitrate: 1500 kb/s
              Stream #0:0[0x1](und): Video: h264 (High) (avc1 / 0x31637661), \
            yuv420p(progressive), 1920x1080, 30 fps, 30 tbr, 15360 tbn
              Stream #0:1[0x2](und): Audio: aac (LC) (mp4a / 0x6134706D), 44100 Hz, \
            stereo, fltp, 128 kb/s
            """;

    @Test
    void retimeUsesSetptsAndPitchPreservingAtempo(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("out/retimed.mp4");

        MediaArtifact artifact = processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.Retime(2.0)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals("setpts=PTS*2", valueAfter(command, "-vf"));
        assertTrue(command.contains("atempo=0.5"), () -> "Missing atempo in " + command);
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertTrue(command.contains("yuv420p"));
        assertTrue(Files.exists(target));
        assertEquals(Modality.VIDEO, artifact.modality());
        assertEquals(target.toAbsolutePath().toUri(), artifact.location());
        assertEquals(Duration.ofSeconds(20), artifact.duration().orElseThrow());
    }

    @Test
    void videoOperationsProduceExpectedTrimFpsScaleCropAndPadOptions(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("processed.mp4");

        processor(executor).process(source.toUri(), target, List.of(
                new PostProcessOperation.Trim(Duration.ofMillis(1_500), Duration.ofSeconds(2)),
                new PostProcessOperation.SetFrameRate(24),
                new PostProcessOperation.Scale(new Resolution(1280, 720)),
                new PostProcessOperation.Crop(AspectRatio.WIDESCREEN_16_9),
                new PostProcessOperation.Pad(AspectRatio.SQUARE, "black")));

        List<List<String>> commands = executor.processingCommands();
        assertEquals(5, commands.size());

        assertEquals("1.5", valueAfter(commands.get(0), "-ss"));
        assertEquals("2", valueAfter(commands.get(0), "-t"));
        assertEquals("fps=24", valueAfter(commands.get(1), "-vf"));
        assertEquals("scale=1280:720:flags=lanczos", valueAfter(commands.get(2), "-vf"));

        String crop = valueAfter(commands.get(3), "-vf");
        assertTrue(crop.startsWith("crop="), () -> "Unexpected crop filter: " + crop);
        assertTrue(crop.contains("min(iw\\,ih*16/9)"), () -> "Unescaped crop expression: " + crop);
        assertTrue(crop.contains("min(ih\\,iw*9/16)"), () -> "Unescaped crop expression: " + crop);

        String pad = valueAfter(commands.get(4), "-vf");
        assertTrue(pad.startsWith("pad="), () -> "Unexpected pad filter: " + pad);
        assertTrue(pad.contains("max(iw\\,ih*1/1)"), () -> "Unescaped pad expression: " + pad);
        assertTrue(pad.contains("color=black"), () -> "Missing pad color: " + pad);
        assertEquals(target.toString(), commands.get(4).get(commands.get(4).size() - 1));
    }

    @Test
    void muxAudioUsesTwoInputsAndCorrectMaps(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path audio = source(directory, "voice.m4a");
        Path target = directory.resolve("muxed.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(PostProcessOperation.MuxAudio.simple(audio.toUri())));

        List<String> command = executor.singleProcessingCommand();
        assertEquals(2, countFlag(command, "-i"), () -> "Unexpected mux command: " + command);
        int firstInput = command.indexOf("-i");
        assertEquals(source.toString(), command.get(firstInput + 1));
        int secondInput = indexOf(command, "-i", firstInput + 1);
        assertTrue(secondInput > firstInput);
        assertEquals(audio.toString(), command.get(secondInput + 1));
        assertTrue(hasPair(command, "-map", "0:v:0"), () -> "Missing video map in " + command);
        assertTrue(hasPair(command, "-map", "1:a:0"), () -> "Missing audio map in " + command);
        assertTrue(Files.exists(target));
    }

    @Test
    void muxAudioAppliesAtempoLoudnormAndKeepsOriginalAudio(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path audio = source(directory, "voice.m4a");
        Path target = directory.resolve("muxed.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.MuxAudio(audio.toUri(), 2.0, true, false)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals("[1:a:0]atempo=0.5,loudnorm=I=-16:TP=-1.5:LRA=11[muxed]",
                valueAfter(command, "-filter_complex"));
        assertTrue(hasPair(command, "-map", "0:v:0"));
        assertTrue(hasPair(command, "-map", "0:a?"), () -> "Missing optional original audio map");
        assertTrue(hasPair(command, "-map", "[muxed]"));
    }

    @Test
    void concatUsesAllSourcesInOrderAndReturnsTargetFile(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path first = source(directory, "first.mp4");
        Path second = source(directory, "second.mp4");
        Path target = directory.resolve("joined.mp4");

        MediaArtifact artifact = processor(executor)
                .concat(List.of(first.toUri(), second.toUri()), target);

        List<String> command = executor.singleProcessingCommand();
        assertEquals(2, countFlag(command, "-i"));
        assertTrue(command.contains(first.toString()));
        assertTrue(command.contains(second.toString()));
        assertTrue(command.indexOf(first.toString()) < command.indexOf(second.toString()));
        String filter = valueAfter(command, "-filter_complex");
        assertTrue(filter.contains("concat=n=2:v=1:a=1[v][a]"),
                () -> "Unexpected concat graph: " + filter);
        assertEquals(2, executor.probeCount());
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertTrue(Files.exists(target));
        assertEquals(Modality.VIDEO, artifact.modality());
        assertEquals(target.toAbsolutePath().toUri(), artifact.location());
        assertEquals(Duration.ofSeconds(20), artifact.duration().orElseThrow());
        assertEquals(Optional.of(new Resolution(1920, 1080)), artifact.resolution());
    }

    @Test
    void concatRejectsEmptySources(@TempDir Path directory) {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).concat(List.of(), directory.resolve("empty.mp4")));
        assertTrue(exception.getMessage().contains("at least one"));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void concatOfSingleSourceTranscodesIt(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "only.mp4");
        Path target = directory.resolve("copied.mp4");

        MediaArtifact artifact = processor(executor).concat(List.of(source.toUri()), target);

        assertEquals(1, executor.processingCommands().size());
        assertEquals(Duration.ofSeconds(10), artifact.duration().orElseThrow());
        assertTrue(Files.exists(target));
    }

    @Test
    void imageOperationIsRejectedBeforeAnyFfmpegRun(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("rejected.mp4");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).process(source.toUri(), target,
                        List.of(new PostProcessOperation.ResizeImage(64, 64))));

        assertTrue(exception.getMessage().contains("ResizeImage"));
        assertTrue(exception.getMessage().contains("not valid for video"));
        assertTrue(executor.commands().isEmpty());
        assertFalse(Files.exists(target));
    }

    @Test
    void emptyOperationListTranscodesToTheExactTarget(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("nested/deeper/plain.mp4");

        MediaArtifact artifact = processor(executor)
                .process(source.toUri(), target, List.of());

        List<String> command = executor.singleProcessingCommand();
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertTrue(Files.exists(target));
        assertEquals(Duration.ofSeconds(10), artifact.duration().orElseThrow());
        assertEquals(Optional.of(new Resolution(1920, 1080)), artifact.resolution());
    }

    @Test
    void toneMapUsesZscaleTonemapChainWithSdrDefaults(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("tone-mapped.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.ToneMap("", "", "", 1_000)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals("zscale=t=linear,format=gbrpf32le,zscale=p=bt709,"
                        + "tonemap=tonemap=hable:desat=0:peak=1000,"
                        + "zscale=t=bt709:m=bt709:r=tv,format=yuv420p",
                valueAfter(command, "-vf"));
        assertTrue(Files.exists(target));
    }

    @Test
    void toneMapPassesExplicitHdrTargetsToTheFilter(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("hdr-target.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.ToneMap(
                        "bt2020", "smpte2084", "bt2020nc", 4_000)));

        String filter = valueAfter(executor.singleProcessingCommand(), "-vf");
        assertTrue(filter.contains("zscale=p=bt2020"), () -> "Missing primaries: " + filter);
        assertTrue(filter.contains("peak=4000"), () -> "Missing peak luminance: " + filter);
        assertTrue(filter.contains("zscale=t=smpte2084:m=bt2020nc:r=tv"),
                () -> "Missing target transfer/matrix: " + filter);
        assertTrue(Files.exists(target));
    }

    @Test
    void toneMapRejectsFilterInjectionTokensBeforeAnyFfmpegRun(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).process(source.toUri(), directory.resolve("bad.mp4"),
                        List.of(new PostProcessOperation.ToneMap(
                                "bt709:x", "", "", 100))));

        assertTrue(exception.getMessage().contains("Unsupported target primaries"));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void variableFrameRateAddsFpsModeWithoutReplacingFilters(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("vfr.mp4");

        processor(executor).process(source.toUri(), target, List.of(
                new PostProcessOperation.SetFrameRate(24),
                new PostProcessOperation.SetVariableFrameRate(true)));

        List<List<String>> commands = executor.processingCommands();
        assertEquals(2, commands.size());
        assertEquals("fps=24", valueAfter(commands.get(0), "-vf"));
        assertEquals("vfr", valueAfter(commands.get(1), "-fps_mode"));
        assertFalse(commands.get(1).contains("-vf"),
                () -> "VFR overwrote the filter chain: " + commands.get(1));
        assertTrue(Files.exists(target));
    }

    @Test
    void variableFrameRateDisabledForcesCfr(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("cfr.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.SetVariableFrameRate(false)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals("cfr", valueAfter(command, "-fps_mode"));
        assertFalse(command.contains("-vf"));
    }

    @Test
    void burnInSubtitlesUsesLocalFileAndSubtitlesFilter(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path subtitles = source(directory, "captions.srt");
        Path target = directory.resolve("burned.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.BurnSubtitles(subtitles.toUri(), "eng", true)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals(1, countFlag(command, "-i"));
        String filter = valueAfter(command, "-vf");
        assertTrue(filter.startsWith("subtitles='"), () -> "Unexpected filter: " + filter);
        assertTrue(filter.contains("captions.srt"), () -> "Missing subtitle path: " + filter);
        assertTrue(hasPair(command, "-map", "0:v:0"));
        assertFalse(command.contains("-c:s"), () -> "Burn-in must not add a subtitle stream");
        assertTrue(Files.exists(target));
    }

    @Test
    void softSubtitlesAreMuxedAsMovTextWithLanguage(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path subtitles = source(directory, "captions.srt");
        Path target = directory.resolve("soft.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.BurnSubtitles(subtitles.toUri(), "eng", false)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals(2, countFlag(command, "-i"));
        int firstInput = command.indexOf("-i");
        int secondInput = indexOf(command, "-i", firstInput + 1);
        assertEquals(source.toString(), command.get(firstInput + 1));
        assertEquals(subtitles.toString(), command.get(secondInput + 1));
        assertTrue(hasPair(command, "-map", "0:v:0"));
        assertTrue(hasPair(command, "-map", "0:a:0?"));
        assertTrue(hasPair(command, "-map", "1:s:0"));
        assertEquals("mov_text", valueAfter(command, "-c:s"));
        assertTrue(hasPair(command, "-metadata:s:s:0", "language=eng"));
        assertTrue(Files.exists(target));
    }

    @Test
    void softSubtitlesRejectBitmapFormatsClearly(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path subtitles = source(directory, "captions.sup");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).process(source.toUri(), directory.resolve("soft.mp4"),
                        List.of(new PostProcessOperation.BurnSubtitles(
                                subtitles.toUri(), "eng", false))));

        assertTrue(exception.getMessage().contains("mov_text"));
        assertTrue(exception.getMessage().contains("burnIn=true"));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void burnInSubtitlesRejectsNonLocalUriBeforeFfmpeg(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).process(source.toUri(), directory.resolve("remote.mp4"),
                        List.of(new PostProcessOperation.BurnSubtitles(
                                URI.create("https://example.com/captions.srt"), "eng", true))));

        assertTrue(exception.getMessage().contains("local file URI"));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void motionInterpolationUsesDeveloperAlgorithm(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("interpolated.mp4");

        processor(executor).process(source.toUri(), target,
                List.of(new PostProcessOperation.MotionInterpolation("blend", 60)));

        assertEquals("minterpolate=fps=60:mi_mode=blend",
                valueAfter(executor.singleProcessingCommand(), "-vf"));
        assertTrue(Files.exists(target));
    }

    @Test
    void motionInterpolationDefaultsAlgorithmAndRejectsUnsafeNames(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor defaultExecutor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        processor(defaultExecutor).process(source.toUri(), directory.resolve("default.mp4"),
                List.of(new PostProcessOperation.MotionInterpolation(null, 120)));
        assertEquals("minterpolate=fps=120:mi_mode=mci",
                valueAfter(defaultExecutor.singleProcessingCommand(), "-vf"));

        RecordingCommandExecutor rejectingExecutor = new RecordingCommandExecutor();
        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(rejectingExecutor).process(source.toUri(),
                        directory.resolve("invalid.mp4"),
                        List.of(new PostProcessOperation.MotionInterpolation("mci[bad]", 60))));

        assertTrue(exception.getMessage().contains("Unsupported motion interpolation algorithm"));
        assertTrue(rejectingExecutor.commands().isEmpty());
    }

    @Test
    void crossfadeConcatChainsXfadeAndAcrossfadeInSourceOrder(@TempDir Path directory)
            throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path first = source(directory, "first.mp4");
        Path second = source(directory, "second.mp4");
        Path third = source(directory, "third.mp4");
        Path target = directory.resolve("crossfaded.mp4");

        MediaArtifact artifact = processor(executor).concat(
                List.of(first.toUri(), second.toUri(), third.toUri()),
                target, Duration.ofSeconds(1));

        List<String> command = executor.singleProcessingCommand();
        assertEquals(3, countFlag(command, "-i"));
        assertTrue(command.indexOf(first.toString()) < command.indexOf(second.toString()));
        assertTrue(command.indexOf(second.toString()) < command.indexOf(third.toString()));
        String filter = valueAfter(command, "-filter_complex");
        assertTrue(filter.contains("[v0][v1]xfade=transition=fade:duration=1:offset=9[vx1]"),
                () -> "Missing first video transition: " + filter);
        assertTrue(filter.contains("[vx1][v2]xfade=transition=fade:duration=1:offset=18[v]"),
                () -> "Missing chained video transition: " + filter);
        assertTrue(filter.contains("[a0][a1]acrossfade=d=1:c1=tri:c2=tri[ax1]"),
                () -> "Missing first audio transition: " + filter);
        assertTrue(filter.contains("[ax1][a2]acrossfade=d=1:c1=tri:c2=tri[a]"),
                () -> "Missing chained audio transition: " + filter);
        assertFalse(filter.contains("concat=n="), () -> "Unexpected concat filter: " + filter);
        assertTrue(hasPair(command, "-map", "[v]"));
        assertTrue(hasPair(command, "-map", "[a]"));
        assertEquals(target.toString(), command.get(command.size() - 1));
        assertEquals(Duration.ofSeconds(28), artifact.duration().orElseThrow());
        assertEquals(Optional.of(new Resolution(1920, 1080)), artifact.resolution());
        assertTrue(Files.exists(target));
    }

    @Test
    void zeroCrossfadeFallsBackToPlainConcat(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path first = source(directory, "first.mp4");
        Path second = source(directory, "second.mp4");
        Path target = directory.resolve("plain.mp4");

        MediaArtifact artifact = processor(executor).concat(
                List.of(first.toUri(), second.toUri()), target, Duration.ZERO);

        String filter = valueAfter(executor.singleProcessingCommand(), "-filter_complex");
        assertTrue(filter.contains("concat=n=2:v=1:a=1[v][a]"), () -> "Unexpected graph: " + filter);
        assertFalse(filter.contains("xfade="), () -> "Unexpected cross-fade: " + filter);
        assertEquals(Duration.ofSeconds(20), artifact.duration().orElseThrow());
    }

    @Test
    void crossfadeRejectsSourcesWithoutKnownDurations(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor =
                new RecordingCommandExecutor(NO_DURATION_PROBE_DIAGNOSTICS);
        Path first = source(directory, "first.mp4");
        Path second = source(directory, "second.mp4");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).concat(List.of(first.toUri(), second.toUri()),
                        directory.resolve("unknown.mp4"), Duration.ofSeconds(1)));

        assertTrue(exception.getMessage().contains("known duration"));
        assertTrue(executor.processingCommands().isEmpty());
    }

    @Test
    void crossfadeRejectsDurationNotShorterThanSource(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor =
                new RecordingCommandExecutor(HALF_SECOND_PROBE_DIAGNOSTICS);
        Path first = source(directory, "first.mp4");
        Path second = source(directory, "second.mp4");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).concat(List.of(first.toUri(), second.toUri()),
                        directory.resolve("long.mp4"), Duration.ofSeconds(1)));

        assertTrue(exception.getMessage().contains("must be shorter"));
        assertTrue(executor.processingCommands().isEmpty());
    }

    @Test
    void crossfadeRejectsNegativeDuration(@TempDir Path directory) {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).concat(
                        List.of(source(directory, "first.mp4").toUri(),
                                source(directory, "second.mp4").toUri()),
                        directory.resolve("negative.mp4"), Duration.ofMillis(-1)));

        assertTrue(exception.getMessage().contains("must be positive"));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void crossfadeIsRejectedBySingleVideoProcessing(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor(executor).process(source.toUri(), directory.resolve("single.mp4"),
                        List.of(new PostProcessOperation.Crossfade(Duration.ofSeconds(1)))));

        assertTrue(exception.getMessage().contains("only valid when concatenating"));
        assertTrue(executor.commands().isEmpty());
    }

    @Test
    void unsupportedAudioAndImageOperationsAreRejectedBeforeFfmpeg(@TempDir Path directory)
            throws IOException {
        Path source = source(directory, "source.mp4");
        List<PostProcessOperation> unsupported = List.of(
                new PostProcessOperation.RubberbandRetime(1.5),
                new PostProcessOperation.RemoveSilence(-45, Duration.ofMillis(250)),
                new PostProcessOperation.TruePeakLimit(-1.0),
                new PostProcessOperation.ChannelLayout("stereo"),
                new PostProcessOperation.AutoOrient(),
                new PostProcessOperation.ApplyIccProfile(URI.create("file:///tmp/profile.icc"), 1),
                new PostProcessOperation.SmartCrop(
                        AspectRatio.SQUARE, new Resolution(512, 512), "center"));

        for (PostProcessOperation operation : unsupported) {
            RecordingCommandExecutor executor = new RecordingCommandExecutor();
            MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                    () -> processor(executor).process(source.toUri(),
                            directory.resolve("unsupported.mp4"), List.of(operation)),
                    () -> "Operation should be rejected: " + operation);
            assertTrue(exception.getMessage().contains("not valid for video"),
                    () -> "Unexpected message: " + exception.getMessage());
            assertTrue(executor.commands().isEmpty(),
                    () -> "FFmpeg ran for rejected operation: " + operation);
        }
    }

    @Test
    void hdrEncodingProfileUsesHevc10BitAndColorTags(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path target = directory.resolve("hdr.mp4");
        FfmpegVideoPostProcessor hdr = new FfmpegVideoPostProcessor(
                new FfmpegCommandExecutor(Path.of("ffmpeg"), executor),
                VideoEncodingProfile.hevc10BitHdr());

        hdr.process(source.toUri(), target,
                List.of(new PostProcessOperation.SetFrameRate(24)));

        List<String> command = executor.singleProcessingCommand();
        assertEquals("libx265", valueAfter(command, "-c:v"));
        assertEquals("yuv420p10le", valueAfter(command, "-pix_fmt"));
        assertTrue(hasPair(command, "-colorspace", "bt2020nc"), () -> "Missing HDR color tags: " + command);
        assertTrue(hasPair(command, "-color_trc", "smpte2084"), () -> "Missing PQ transfer: " + command);
        assertTrue(hasPair(command, "-tag:v", "hvc1"));
    }

    @Test
    void softSubtitlesSurviveOperationsThatFollowThem(@TempDir Path directory) throws IOException {
        RecordingCommandExecutor executor = new RecordingCommandExecutor();
        Path source = source(directory, "source.mp4");
        Path subtitles = source(directory, "captions.srt");
        Path target = directory.resolve("soft-after-processing.mp4");

        processor(executor).process(source.toUri(), target, List.of(
                new PostProcessOperation.BurnSubtitles(subtitles.toUri(), "eng", false),
                new PostProcessOperation.SetFrameRate(24)));

        List<List<String>> commands = executor.processingCommands();
        assertEquals(2, commands.size());
        assertEquals("fps=24", valueAfter(commands.get(0), "-vf"));
        List<String> mux = commands.get(1);
        assertEquals("copy", valueAfter(mux, "-c:v"));
        assertEquals("mov_text", valueAfter(mux, "-c:s"));
        assertTrue(hasPair(mux, "-map", "1:s:0"));
        assertEquals(target.toString(), mux.getLast());
        assertTrue(Files.exists(target));
    }

    @Test
    void realHdrOperationsEncodeWhenFfmpegIsAvailable(@TempDir Path directory) {
        Assumptions.assumeTrue(FfmpegLocator.isAvailable(), "FFmpeg is not installed");
        FfmpegCommandExecutor ffmpeg = FfmpegCommandExecutor.create();
        Path source = directory.resolve("hdr-source.mp4");
        ffmpeg.execute(List.of(
                "-f", "lavfi", "-i", "testsrc=size=320x240:rate=24:duration=0.5",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                source.toString()));

        Path target = directory.resolve("hdr-output.mp4");
        FfmpegVideoPostProcessor hdr = new FfmpegVideoPostProcessor(
                ffmpeg, VideoEncodingProfile.hevc10BitHdr());
        hdr.process(source.toUri(), target,
                List.of(new PostProcessOperation.SetFrameRate(24)));

        assertTrue(Files.isRegularFile(target));
        ExecutionResult probe = ffmpeg.run(List.of("-i", target.toString()), Duration.ofSeconds(10));
        assertTrue((probe.stdout() + probe.stderr()).contains("hevc"),
                () -> "Output is not HEVC: " + probe.stderr());
    }

    @Test
    void realSoftSubtitlesSurviveLaterOperations(@TempDir Path directory) throws IOException {
        Assumptions.assumeTrue(FfmpegLocator.isAvailable(), "FFmpeg is not installed");
        FfmpegCommandExecutor ffmpeg = FfmpegCommandExecutor.create();
        Path source = directory.resolve("subtitle-source.mp4");
        ffmpeg.execute(List.of(
                "-f", "lavfi", "-i", "testsrc=size=320x240:rate=24:duration=1",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=1",
                "-shortest", "-c:v", "libx264", "-preset", "ultrafast",
                "-pix_fmt", "yuv420p", "-c:a", "aac", source.toString()));
        Path subtitles = Files.writeString(directory.resolve("captions.srt"),
                "1\n00:00:00,000 --> 00:00:00,800\nsoft subtitle\n");
        Path target = directory.resolve("soft-real.mp4");

        new FfmpegVideoPostProcessor(ffmpeg).process(source.toUri(), target, List.of(
                new PostProcessOperation.BurnSubtitles(subtitles.toUri(), "eng", false),
                new PostProcessOperation.SetFrameRate(24)));

        assertTrue(Files.isRegularFile(target));
        ExecutionResult probe = ffmpeg.run(List.of("-i", target.toString()));
        assertTrue((probe.stdout() + probe.stderr()).contains("Subtitle:"),
                () -> "Subtitle stream missing: " + probe.stderr());
    }

    @Test
    void realCrossfadeConcatenatesTwoClips(@TempDir Path directory) {
        Assumptions.assumeTrue(FfmpegLocator.isAvailable(), "FFmpeg is not installed");
        FfmpegCommandExecutor ffmpeg = FfmpegCommandExecutor.create();
        Path first = directory.resolve("first.mp4");
        Path second = directory.resolve("second.mp4");
        for (Path target : List.of(first, second)) {
            ffmpeg.execute(List.of(
                    "-f", "lavfi", "-i", "testsrc=size=320x240:rate=24:duration=1",
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    target.toString()));
        }
        Path output = directory.resolve("crossfade.mp4");

        new FfmpegVideoPostProcessor(ffmpeg).concat(
                List.of(first.toUri(), second.toUri()), output, Duration.ofMillis(200));

        assertTrue(Files.isRegularFile(output));
    }

    @Test
    void retimesRealVideoWhenFfmpegIsAvailable(@TempDir Path directory) {
        Assumptions.assumeTrue(FfmpegLocator.isAvailable(), "FFmpeg is not installed");
        FfmpegCommandExecutor ffmpeg = FfmpegCommandExecutor.create();
        Path source = directory.resolve("source.mp4");
        ffmpeg.execute(List.of(
                "-f", "lavfi", "-i", "testsrc=size=320x240:rate=24:duration=1",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100:duration=1",
                "-shortest",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                "-c:a", "aac",
                source.toString()));

        Path target = directory.resolve("retimed.mp4");
        MediaArtifact artifact = new FfmpegVideoPostProcessor(ffmpeg)
                .process(source.toUri(), target, List.of(new PostProcessOperation.Retime(2.0)));

        assertTrue(Files.isRegularFile(target));
        Duration duration = artifact.duration().orElseThrow();
        assertTrue(duration.toMillis() >= 1_500 && duration.toMillis() <= 2_500,
                () -> "Unexpected retimed duration: " + duration);
    }

    private static FfmpegVideoPostProcessor processor(CommandExecutor executor) {
        return new FfmpegVideoPostProcessor(new FfmpegCommandExecutor(Path.of("ffmpeg"), executor));
    }

    private static Path source(Path directory, String name) throws IOException {
        return Files.writeString(directory.resolve(name), "fake-media-bytes");
    }

    private static String valueAfter(List<String> arguments, String flag) {
        int index = arguments.indexOf(flag);
        assertTrue(index >= 0, () -> "Missing " + flag + " in " + arguments);
        assertTrue(index + 1 < arguments.size(), () -> "Missing value after " + flag);
        return arguments.get(index + 1);
    }

    private static int indexOf(List<String> arguments, String flag, int from) {
        for (int index = from; index < arguments.size(); index++) {
            if (flag.equals(arguments.get(index))) {
                return index;
            }
        }
        return -1;
    }

    private static int countFlag(List<String> arguments, String flag) {
        int count = 0;
        for (String argument : arguments) {
            if (flag.equals(argument)) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasPair(List<String> arguments, String flag, String value) {
        for (int index = 0; index + 1 < arguments.size(); index++) {
            if (flag.equals(arguments.get(index)) && value.equals(arguments.get(index + 1))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Records FFmpeg invocations. Metadata probes receive canned diagnostics; processing calls
     * materialize their output path so the given {@code target} exists afterwards.
     */
    private static final class RecordingCommandExecutor implements CommandExecutor {

        private static final String PROBE_DIAGNOSTICS = """
                Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 'source.mp4':
                  Metadata:
                    major_brand     : isom
                  Duration: 00:00:10.00, start: 0.000000, bitrate: 1500 kb/s
                  Stream #0:0[0x1](und): Video: h264 (High) (avc1 / 0x31637661), \
                yuv420p(progressive), 1920x1080, 30 fps, 30 tbr, 15360 tbn
                  Stream #0:1[0x2](und): Audio: aac (LC) (mp4a / 0x6134706D), 44100 Hz, \
                stereo, fltp, 128 kb/s
                """;

        private final List<List<String>> commands = new ArrayList<>();
        private final String probeDiagnostics;
        private int probeCount;

        RecordingCommandExecutor() {
            this(PROBE_DIAGNOSTICS);
        }

        RecordingCommandExecutor(String probeDiagnostics) {
            this.probeDiagnostics = probeDiagnostics;
        }

        @Override
        public ExecutionResult execute(List<String> command, Duration timeout) {
            commands.add(List.copyOf(command));
            if (isProbe(command)) {
                probeCount++;
                return new ExecutionResult(1, "", probeDiagnostics, Duration.ZERO);
            }
            Path output = Path.of(command.get(command.size() - 1));
            try {
                Path parent = output.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(output, "encoded");
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
            return new ExecutionResult(0, "", "", Duration.ZERO);
        }

        List<List<String>> commands() {
            return List.copyOf(commands);
        }

        List<List<String>> processingCommands() {
            return commands.stream().filter(command -> !isProbe(command)).toList();
        }

        List<String> singleProcessingCommand() {
            List<List<String>> processing = processingCommands();
            assertEquals(1, processing.size(), () -> "Expected one processing command, got " + processing);
            return processing.get(0);
        }

        int probeCount() {
            return probeCount;
        }

        private static boolean isProbe(List<String> command) {
            return command.size() == 6 && "-i".equals(command.get(4));
        }
    }
}