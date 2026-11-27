package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.core.TestModels;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormatSolverTest {

    private final FormatSolver solver = new FormatSolver();

    @Test
    void exactVideoFormatNeedsNoLocalOperations() {
        VideoIntent intent = VideoIntent.of("city", 5,
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, Resolution.HD_720, 24, false));

        FormatSolver.VideoFormats formats = solver.solve(
                intent, TestModels.video("test", "m", 15, false).video().orElseThrow());

        assertEquals(intent.format(), formats.generated());
        assertEquals(intent.format(), formats.target());
        assertTrue(formats.operations().isEmpty());
        assertTrue(formats.degradations().isEmpty());
    }

    @Test
    void unsupportedAspectResolutionAndFpsAreAdaptedAndRecorded() {
        CompressionPolicy policy = CompressionPolicy.balanced().withAudioDrop(true);
        RequestContext context = RequestContext.of("city")
                .withCompressionPolicy(policy)
                .withAttribute(RequestContext.FIT_MODE, "contain");
        VideoIntent intent = new VideoIntent(context, Duration.ofSeconds(5),
                VideoFormat.mp4(AspectRatio.SQUARE, new Resolution(1024, 1024), 30, true));

        FormatSolver.VideoFormats formats = solver.solve(
                intent, TestModels.video("test", "m", 15, false).video().orElseThrow());

        assertFalse(formats.generated().includeAudio());
        assertFalse(formats.target().includeAudio());
        assertTrue(formats.operations().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.SetFrameRate));
        assertTrue(formats.operations().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.Pad));
        assertTrue(formats.operations().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.Scale));
        assertTrue(formats.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.AUDIO_DROPPED));
        assertTrue(formats.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.ASPECT_ADAPTED));
        assertTrue(formats.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.FRAME_RATE_ADAPTED));
    }

    @Test
    void requiredAudioWithoutDropIsRejected() {
        VideoIntent intent = new VideoIntent(
                RequestContext.of("city").withCompressionPolicy(CompressionPolicy.balanced()),
                Duration.ofSeconds(5),
                VideoFormat.mp4(AspectRatio.WIDESCREEN_16_9, Resolution.HD_720, 24, true));

        assertThrows(PlanningException.class, () -> solver.solve(
                intent, TestModels.video("test", "m", 15, false).video().orElseThrow()));
    }

    @Test
    void audioFormatIsResampledToTheRequestedTarget() {
        AudioIntent intent = AudioIntent.of("hello world", 10,
                new AudioFormat("flac", 48_000, 2, "voice", "happy", 1.0));

        FormatSolver.AudioFormats formats = solver.solve(
                intent, TestModels.audio("test", "audio", 30).audio().orElseThrow());

        assertEquals(24_000, formats.generated().sampleRate());
        assertEquals(1, formats.generated().channels());
        assertEquals(48_000, formats.target().sampleRate());
        assertEquals(2, formats.target().channels());
        assertTrue(formats.operations().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.ResampleAudio));
        assertTrue(formats.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.AUDIO_SETTING_DROPPED));
    }

    @Test
    void oversizedImageIsReducedAndScaledToTheRequest() {
        ImageIntent intent = ImageIntent.of("poster",
                new ImageFormat(AspectRatio.WIDESCREEN_16_9, new Resolution(1536, 864), 1, "png"));

        FormatSolver.ImageFormats formats = solver.solve(
                intent, TestModels.image("test", "image").image().orElseThrow());

        assertTrue(formats.generated().resolution().pixels() <= 1024L * 1024L);
        assertTrue(formats.operations().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.ResizeImage));
        assertTrue(formats.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.RESOLUTION_REDUCED));
    }

    @Test
    void containFitPadsImageInsteadOfCropping() {
        RequestContext context = RequestContext.of("poster")
                .withAttribute(RequestContext.FIT_MODE, "contain");
        ImageIntent intent = new ImageIntent(context,
                new ImageFormat(new AspectRatio(4, 3), new Resolution(800, 600), 1, "png"));

        FormatSolver.ImageFormats formats = solver.solve(
                intent, TestModels.image("test", "image").image().orElseThrow());

        assertTrue(formats.operations().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.PadImage));
        assertTrue(formats.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.ASPECT_ADAPTED));
    }
}