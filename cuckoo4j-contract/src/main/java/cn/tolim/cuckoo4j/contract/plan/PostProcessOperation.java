package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * A declarative local media operation. Providers never see these operations; they are executed by
 * the media modules after generation.
 */
public sealed interface PostProcessOperation
        permits PostProcessOperation.Retime,
                PostProcessOperation.Trim,
                PostProcessOperation.SetFrameRate,
                PostProcessOperation.Scale,
                PostProcessOperation.Crop,
                PostProcessOperation.Pad,
                PostProcessOperation.MuxAudio,
                PostProcessOperation.NormalizeLoudness,
                PostProcessOperation.ResampleAudio,
                PostProcessOperation.ResizeImage,
                PostProcessOperation.CropImage,
                PostProcessOperation.PadImage,
                PostProcessOperation.ToneMap,
                PostProcessOperation.SetVariableFrameRate,
                PostProcessOperation.BurnSubtitles,
                PostProcessOperation.Crossfade,
                PostProcessOperation.MotionInterpolation,
                PostProcessOperation.RubberbandRetime,
                PostProcessOperation.RemoveSilence,
                PostProcessOperation.TruePeakLimit,
                PostProcessOperation.TruePeakLimitOversampled,
                PostProcessOperation.ChannelLayout,
                PostProcessOperation.AutoOrient,
                PostProcessOperation.ApplyIccProfile,
                PostProcessOperation.SmartCrop {

    /**
     * Changes playback speed. A factor above 1 slows the output down; a factor below 1 speeds it
     * up. For audio the implementation must preserve pitch.
     */
    record Retime(double factor) implements PostProcessOperation {
        public Retime {
            if (factor <= 0 || !Double.isFinite(factor)) {
                throw new IllegalArgumentException("Retime factor must be a positive finite number");
            }
        }
    }

    /**
     * Keeps a window from the source, starting at {@code start}.
     */
    record Trim(Duration start, Duration duration) implements PostProcessOperation {
        public Trim {
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(duration, "duration");
            if (start.isNegative() || duration.isZero() || duration.isNegative()) {
                throw new IllegalArgumentException("Trim requires a non-negative start and positive duration");
            }
        }
    }

    record SetFrameRate(int framesPerSecond) implements PostProcessOperation {
        public SetFrameRate {
            if (framesPerSecond <= 0) {
                throw new IllegalArgumentException("framesPerSecond must be positive");
            }
        }
    }

    record Scale(Resolution resolution) implements PostProcessOperation {
        public Scale {
            Objects.requireNonNull(resolution, "resolution");
        }
    }

    record Crop(AspectRatio aspectRatio) implements PostProcessOperation {
        public Crop {
            Objects.requireNonNull(aspectRatio, "aspectRatio");
        }
    }

    record Pad(AspectRatio aspectRatio, String color) implements PostProcessOperation {
        public Pad {
            Objects.requireNonNull(aspectRatio, "aspectRatio");
            color = color == null || color.isBlank() ? "black" : color;
        }

        public static Pad centered(AspectRatio aspectRatio) {
            return new Pad(aspectRatio, "black");
        }
    }

    /**
     * Muxes an external audio track into the video.
     *
     * @param audio               audio source
     * @param stretchFactor       factor applied to the audio before muxing; 1 means unchanged
     * @param normalizeLoudness   apply EBU R128 normalization before muxing
     * @param replaceOriginalAudio drop the video's original audio when true
     */
    record MuxAudio(
            URI audio,
            double stretchFactor,
            boolean normalizeLoudness,
            boolean replaceOriginalAudio) implements PostProcessOperation {
        public MuxAudio {
            Objects.requireNonNull(audio, "audio");
            if (stretchFactor <= 0 || !Double.isFinite(stretchFactor)) {
                throw new IllegalArgumentException("stretchFactor must be a positive finite number");
            }
        }

        public static MuxAudio simple(URI audio) {
            return new MuxAudio(audio, 1.0, false, true);
        }
    }

    record NormalizeLoudness(double targetLufs) implements PostProcessOperation {
        public NormalizeLoudness {
            if (!Double.isFinite(targetLufs) || targetLufs > 0 || targetLufs < -70) {
                throw new IllegalArgumentException("targetLufs must be between -70 and 0");
            }
        }
    }

    record ResampleAudio(int sampleRate, int channels) implements PostProcessOperation {
        public ResampleAudio {
            if (sampleRate <= 0) {
                throw new IllegalArgumentException("sampleRate must be positive");
            }
            if (channels <= 0) {
                throw new IllegalArgumentException("channels must be positive");
            }
        }
    }

    record ResizeImage(int width, int height) implements PostProcessOperation {
        public ResizeImage {
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Image dimensions must be positive");
            }
        }
    }

    record CropImage(AspectRatio aspectRatio) implements PostProcessOperation {
        public CropImage {
            Objects.requireNonNull(aspectRatio, "aspectRatio");
        }
    }

    record PadImage(AspectRatio aspectRatio, String color) implements PostProcessOperation {
        public PadImage {
            Objects.requireNonNull(aspectRatio, "aspectRatio");
            color = color == null || color.isBlank() ? "black" : color;
        }

        public static PadImage centered(AspectRatio aspectRatio) {
            return new PadImage(aspectRatio, "black");
        }
    }

    /**
     * Converts/tone-maps HDR or wide-gamut content using FFmpeg zscale + tonemap filters.
     * Empty target values leave the corresponding color metadata unchanged at the implementation
     * layer.
     */
    record ToneMap(
            String targetPrimaries,
            String targetTransfer,
            String targetMatrix,
            double peakNits) implements PostProcessOperation {
        public ToneMap {
            targetPrimaries = targetPrimaries == null ? "" : targetPrimaries.trim();
            targetTransfer = targetTransfer == null ? "" : targetTransfer.trim();
            targetMatrix = targetMatrix == null ? "" : targetMatrix.trim();
            if (!Double.isFinite(peakNits) || peakNits <= 0) {
                throw new IllegalArgumentException("peakNits must be a positive finite number");
            }
        }
    }

    /**
     * Switches the output timestamp mode. When enabled, FFmpeg is asked to preserve variable frame
     * timing instead of forcing a constant frame rate.
     */
    record SetVariableFrameRate(boolean enabled) implements PostProcessOperation {
    }

    /**
     * Burns or attaches a subtitle file. Implementations may choose burn-in or a soft subtitle
     * stream according to their backend.
     */
    record BurnSubtitles(URI subtitles, String language, boolean burnIn)
            implements PostProcessOperation {
        public BurnSubtitles {
            Objects.requireNonNull(subtitles, "subtitles");
            language = language == null ? "" : language.trim();
        }
    }

    /**
     * Adds a cross-fade between consecutive segments during concatenation.
     */
    record Crossfade(Duration duration) implements PostProcessOperation {
        public Crossfade {
            Objects.requireNonNull(duration, "duration");
            if (duration.isZero() || duration.isNegative()) {
                throw new IllegalArgumentException("crossfade duration must be positive");
            }
        }
    }

    /**
     * Enables frame interpolation for smoother retimed output. Algorithm names are passed through
     * to the media backend; implementations decide which names they support.
     */
    record MotionInterpolation(String algorithm, int targetFramesPerSecond)
            implements PostProcessOperation {
        public MotionInterpolation {
            algorithm = algorithm == null || algorithm.isBlank() ? "mci" : algorithm.trim();
            if (targetFramesPerSecond <= 0) {
                throw new IllegalArgumentException("targetFramesPerSecond must be positive");
            }
        }
    }

    /**
     * High-quality pitch-preserving audio retime, intended for FFmpeg's optional rubberband filter.
     */
    record RubberbandRetime(double factor) implements PostProcessOperation {
        public RubberbandRetime {
            if (factor <= 0 || !Double.isFinite(factor)) {
                throw new IllegalArgumentException("factor must be a positive finite number");
            }
        }
    }

    /**
     * Removes leading/trailing/all silence above a threshold.
     */
    record RemoveSilence(double thresholdDb, Duration minimumSilence)
            implements PostProcessOperation {
        public RemoveSilence {
            Objects.requireNonNull(minimumSilence, "minimumSilence");
            if (!Double.isFinite(thresholdDb) || thresholdDb > 0) {
                throw new IllegalArgumentException("thresholdDb must be finite and <= 0");
            }
            if (minimumSilence.isZero() || minimumSilence.isNegative()) {
                throw new IllegalArgumentException("minimumSilence must be positive");
            }
        }
    }

    /**
     * Applies a true-peak ceiling using the backend's limiter/loudness filter.
     */
    record TruePeakLimit(double dbtp) implements PostProcessOperation {
        public TruePeakLimit {
            if (!Double.isFinite(dbtp) || dbtp > 0 || dbtp < -30) {
                throw new IllegalArgumentException("dbtp must be between -30 and 0");
            }
        }
    }

    /**
     * Oversampling true-peak limiter. The backend resamples to {@code oversampleRate}, limits, then
     * resamples to {@code outputSampleRate}, approximating inter-sample peaks more closely than a
     * sample-peak limiter.
     */
    record TruePeakLimitOversampled(
            double dbtp, int oversampleRate, int outputSampleRate) implements PostProcessOperation {
        public TruePeakLimitOversampled {
            if (!Double.isFinite(dbtp) || dbtp > 0 || dbtp < -30) {
                throw new IllegalArgumentException("dbtp must be between -30 and 0");
            }
            if (oversampleRate <= 0 || outputSampleRate <= 0) {
                throw new IllegalArgumentException("sample rates must be positive");
            }
            if (outputSampleRate > oversampleRate) {
                throw new IllegalArgumentException(
                        "outputSampleRate must not exceed oversampleRate");
            }
        }
    }

    /**
     * Forces a channel layout such as {@code stereo}, {@code mono} or {@code 5.1}.
     */
    record ChannelLayout(String layout) implements PostProcessOperation {
        public ChannelLayout {
            if (layout == null || layout.isBlank()) {
                throw new IllegalArgumentException("layout must not be blank");
            }
            layout = layout.trim();
        }
    }

    /**
     * Applies image EXIF orientation.
     */
    record AutoOrient() implements PostProcessOperation {
    }

    /**
     * Applies an ICC color profile to an image.
     */
    record ApplyIccProfile(URI profile, int renderingIntent) implements PostProcessOperation {
        public ApplyIccProfile {
            Objects.requireNonNull(profile, "profile");
        }
    }

    /**
     * Crops an image using a developer-selected focus strategy. The library does not prescribe a
     * face/saliency model; implementations may support {@code center}, {@code entropy} or their own
     * values.
     */
    record SmartCrop(AspectRatio aspectRatio, Resolution targetResolution, String focus)
            implements PostProcessOperation {
        public SmartCrop {
            Objects.requireNonNull(aspectRatio, "aspectRatio");
            Objects.requireNonNull(targetResolution, "targetResolution");
            focus = focus == null || focus.isBlank() ? "center" : focus.trim();
        }
    }
}
