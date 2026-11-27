package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.FitMode;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Chooses a provider-native format and the local operations required to reach the user's exact
 * requested format.
 */
public final class FormatSolver {

    /**
     * Solves video aspect ratio, resolution, frame rate, audio and container.
     */
    public VideoFormats solve(VideoIntent intent, VideoCapability capability) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(capability, "capability");
        CompressionPolicy policy = intent.context().compressionPolicy();
        VideoFormat requested = intent.format();
        List<Degradation> degradations = new ArrayList<>();
        List<PostProcessOperation> operations = new ArrayList<>();

        AspectRatio generatedAspect = chooseAspect(
                requested.aspectRatio(), capability.aspectRatios(), policy, "video");
        Set<Resolution> matchingResolutions = matchingResolutions(
                capability.resolutions(), generatedAspect);
        if (matchingResolutions.isEmpty()) {
            AspectRatio fallbackAspect = generatedAspect;
            Resolution nearest = capability.resolutions().stream()
                    .min(Comparator.comparingDouble(resolution ->
                            aspectDistance(resolution.aspectRatio(), fallbackAspect)))
                    .orElseThrow();
            generatedAspect = nearest.aspectRatio();
            matchingResolutions = matchingResolutions(capability.resolutions(), generatedAspect);
        }
        Resolution generatedResolution = chooseResolution(
                matchingResolutions, requested.resolution(), policy, "video");

        int generatedFps;
        if (capability.supportsFrameRate(requested.framesPerSecond())) {
            generatedFps = requested.framesPerSecond();
        } else {
            generatedFps = capability.frameRates().stream()
                    .min(Comparator.comparingInt(fps ->
                            Math.abs(fps - requested.framesPerSecond())))
                    .orElseThrow();
            operations.add(new PostProcessOperation.SetFrameRate(requested.framesPerSecond()));
            degradations.add(new Degradation(
                    Degradation.Type.FRAME_RATE_ADAPTED,
                    "Adjusted frame rate locally",
                    Integer.toString(generatedFps), Integer.toString(requested.framesPerSecond())));
        }

        boolean generatedAudio = requested.includeAudio()
                && capability.supports(VideoCapability.Feature.NATIVE_AUDIO);
        boolean targetAudio = requested.includeAudio();
        if (requested.includeAudio() && !generatedAudio) {
            if (!policy.audioDropActive()) {
                throw new PlanningException("Model cannot generate audio and audio dropping is disabled");
            }
            targetAudio = false;
            degradations.add(new Degradation(
                    Degradation.Type.AUDIO_DROPPED,
                    "Model cannot generate audio; output is silent",
                    "audio=true", "audio=false"));
        }

        String generatedContainer = capability.supportsContainer(requested.container())
                ? requested.container()
                : capability.containers().iterator().next();
        String targetContainer = generatedContainer;
        if (!generatedContainer.equalsIgnoreCase(requested.container())) {
            degradations.add(new Degradation(
                    Degradation.Type.FORMAT_CHANGED,
                    "Provider cannot produce the requested container; output remains in a supported container",
                    requested.container(), generatedContainer));
        }

        if (!generatedAspect.equals(requested.aspectRatio())) {
            if (!policy.resolutionDowngradeActive()) {
                throw new PlanningException("Aspect ratio adaptation requires resolution downgrade");
            }
            operations.add(fitOperation(requested.aspectRatio(), intent.context()));
            degradations.add(new Degradation(
                    Degradation.Type.ASPECT_ADAPTED,
                    "Generated at the nearest supported aspect ratio and fitted locally",
                    generatedAspect.asString(), requested.aspectRatio().asString()));
        }
        if (!generatedResolution.equals(requested.resolution())) {
            if (!policy.resolutionDowngradeActive()) {
                throw new PlanningException("Resolution adaptation requires resolution downgrade");
            }
            operations.add(new PostProcessOperation.Scale(requested.resolution()));
            if (generatedResolution.pixels() < requested.resolution().pixels()) {
                degradations.add(new Degradation(
                        Degradation.Type.RESOLUTION_REDUCED,
                        "Generated below the requested resolution and scaled to the target",
                        generatedResolution.toString(), requested.resolution().toString()));
            }
        }

        VideoFormat generatedFormat = new VideoFormat(generatedAspect, generatedResolution,
                generatedFps, generatedAudio, generatedContainer);
        VideoFormat targetFormat = new VideoFormat(requested.aspectRatio(), requested.resolution(),
                requested.framesPerSecond(), targetAudio, targetContainer);
        return new VideoFormats(generatedFormat, targetFormat,
                List.copyOf(operations), List.copyOf(degradations));
    }

    /**
     * Solves audio sample rate, channels, container and voice settings.
     */
    public AudioFormats solve(AudioIntent intent, AudioCapability capability) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(capability, "capability");
        CompressionPolicy policy = intent.context().compressionPolicy();
        AudioFormat requested = intent.format();
        List<Degradation> degradations = new ArrayList<>();
        List<PostProcessOperation> operations = new ArrayList<>();

        int generatedSampleRate;
        if (capability.supportsSampleRate(requested.sampleRate())) {
            generatedSampleRate = requested.sampleRate();
        } else {
            generatedSampleRate = capability.sampleRates().stream()
                    .min(Comparator.comparingInt(rate -> Math.abs(rate - requested.sampleRate())))
                    .orElseThrow();
        }
        int generatedChannels = Math.min(requested.channels(), capability.maxChannels());
        if (!capability.supportsSampleRate(requested.sampleRate()) && !policy.enabled()) {
            throw new PlanningException("Sample rate is unsupported and compression is disabled");
        }
        if (requested.channels() > capability.maxChannels() && !policy.enabled()) {
            throw new PlanningException("Channel count is unsupported and compression is disabled");
        }
        if (!capability.supportsFormat(requested.container()) && !policy.enabled()) {
            throw new PlanningException("Audio container is unsupported and compression is disabled");
        }
        String generatedContainer = capability.supportsFormat(requested.container())
                ? requested.container()
                : capability.formats().iterator().next();

        String generatedEmotion = requested.emotion();
        if (!requested.emotion().isBlank()
                && !capability.supports(AudioCapability.Feature.EMOTION)) {
            if (!policy.enabled()) {
                throw new PlanningException("Emotion is unsupported and compression is disabled");
            }
            generatedEmotion = "";
            degradations.add(new Degradation(
                    Degradation.Type.AUDIO_SETTING_DROPPED,
                    "Model does not support emotion; generated without it",
                    requested.emotion(), ""));
        }
        double generatedSpeed = requested.speed();
        if (Math.abs(requested.speed() - 1.0) > 1e-6
                && !capability.supports(AudioCapability.Feature.SPEED_CONTROL)) {
            if (!policy.enabled()) {
                throw new PlanningException("Speech speed is unsupported and compression is disabled");
            }
            generatedSpeed = 1.0;
            degradations.add(new Degradation(
                    Degradation.Type.AUDIO_SETTING_DROPPED,
                    "Model does not support speed control; generated at natural speed",
                    Double.toString(requested.speed()), "1.0"));
        }

        boolean reencode = generatedSampleRate != requested.sampleRate()
                || generatedChannels != requested.channels()
                || !generatedContainer.equalsIgnoreCase(requested.container());
        if (reencode) {
            operations.add(new PostProcessOperation.ResampleAudio(
                    requested.sampleRate(), requested.channels()));
        }
        if (generatedChannels < requested.channels()) {
            degradations.add(new Degradation(
                    Degradation.Type.AUDIO_SETTING_DROPPED,
                    "Generated with fewer channels, then remixed to the requested channel count",
                    Integer.toString(generatedChannels), Integer.toString(requested.channels())));
        }

        AudioFormat generatedFormat = new AudioFormat(generatedContainer, generatedSampleRate,
                generatedChannels, requested.voiceId(), generatedEmotion, generatedSpeed);
        AudioFormat targetFormat = new AudioFormat(requested.container(), requested.sampleRate(),
                requested.channels(), requested.voiceId(), requested.emotion(), requested.speed());
        return new AudioFormats(generatedFormat, targetFormat,
                List.copyOf(operations), List.copyOf(degradations));
    }

    /**
     * Solves image aspect ratio, resolution and container.
     */
    public ImageFormats solve(ImageIntent intent, ImageCapability capability) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(capability, "capability");
        CompressionPolicy policy = intent.context().compressionPolicy();
        ImageFormat requested = intent.format();
        List<Degradation> degradations = new ArrayList<>();
        List<PostProcessOperation> operations = new ArrayList<>();

        AspectRatio generatedAspect = chooseAspect(
                requested.aspectRatio(), capability.aspectRatios(), policy, "image");
        Resolution generatedResolution;
        if (generatedAspect.equals(requested.aspectRatio())
                && requested.resolution().width() <= capability.maxResolution().width()
                && requested.resolution().height() <= capability.maxResolution().height()) {
            generatedResolution = requested.resolution();
        } else if (generatedAspect.equals(requested.aspectRatio())) {
            if (!policy.resolutionDowngradeActive()) {
                throw new PlanningException(
                        "Image resolution exceeds the model maximum and resolution downgrade is disabled");
            }
            generatedResolution = generatedAspect.resolveWithin(capability.maxResolution());
        } else if (!policy.resolutionDowngradeActive()) {
            throw new PlanningException("Image aspect adaptation requires resolution downgrade");
        } else {
            generatedResolution = generatedAspect.resolveWithin(capability.maxResolution());
        }

        String generatedContainer = capability.supportsFormat(requested.container())
                ? requested.container()
                : capability.formats().iterator().next();
        String targetContainer = generatedContainer;
        if (!generatedContainer.equalsIgnoreCase(requested.container())) {
            degradations.add(new Degradation(
                    Degradation.Type.FORMAT_CHANGED,
                    "Image model cannot write the requested format; output uses a supported format",
                    requested.container(), generatedContainer));
        }

        if (!generatedAspect.equals(requested.aspectRatio())) {
            operations.add(imageFitOperation(requested.aspectRatio(), intent.context()));
            degradations.add(new Degradation(
                    Degradation.Type.ASPECT_ADAPTED,
                    "Generated at the nearest supported aspect ratio and fitted locally",
                    generatedAspect.asString(), requested.aspectRatio().asString()));
        }
        if (!generatedResolution.equals(requested.resolution())) {
            operations.add(new PostProcessOperation.ResizeImage(
                    requested.resolution().width(), requested.resolution().height()));
            if (generatedResolution.pixels() < requested.resolution().pixels()) {
                degradations.add(new Degradation(
                        Degradation.Type.RESOLUTION_REDUCED,
                        "Generated below the requested resolution and upscaled locally",
                        generatedResolution.toString(), requested.resolution().toString()));
            }
        }

        ImageFormat generatedFormat = new ImageFormat(
                generatedAspect, generatedResolution, requested.count(), generatedContainer);
        ImageFormat targetFormat = new ImageFormat(
                requested.aspectRatio(), requested.resolution(), requested.count(), targetContainer);
        return new ImageFormats(generatedFormat, targetFormat,
                List.copyOf(operations), List.copyOf(degradations));
    }

    private static AspectRatio chooseAspect(
            AspectRatio requested, Set<AspectRatio> supported, CompressionPolicy policy, String kind) {
        if (supported.contains(requested)) {
            return requested;
        }
        if (!policy.resolutionDowngradeActive()) {
            throw new PlanningException("Unsupported " + kind + " aspect ratio " + requested
                    + " and resolution downgrade is disabled");
        }
        return supported.stream()
                .min(Comparator.comparingDouble(candidate -> aspectDistance(candidate, requested)))
                .orElseThrow();
    }

    private static Set<Resolution> matchingResolutions(Set<Resolution> resolutions, AspectRatio aspect) {
        return resolutions.stream()
                .filter(resolution -> resolution.aspectRatio().equals(aspect))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static Resolution chooseResolution(
            Set<Resolution> candidates, Resolution requested, CompressionPolicy policy, String kind) {
        if (candidates.contains(requested)) {
            return requested;
        }
        if (!policy.resolutionDowngradeActive()) {
            throw new PlanningException("Unsupported " + kind + " resolution " + requested
                    + " and resolution downgrade is disabled");
        }
        Optional<Resolution> largestBelow = candidates.stream()
                .filter(candidate -> candidate.pixels() <= requested.pixels())
                .max(Comparator.comparingLong(Resolution::pixels));
        if (largestBelow.isPresent()) {
            return largestBelow.get();
        }
        return candidates.stream()
                .min(Comparator.comparingLong(Resolution::pixels))
                .orElseThrow();
    }

    private static PostProcessOperation fitOperation(AspectRatio target, RequestContext context) {
        return fitMode(context) == FitMode.CONTAIN
                ? PostProcessOperation.Pad.centered(target)
                : new PostProcessOperation.Crop(target);
    }

    private static PostProcessOperation imageFitOperation(AspectRatio target, RequestContext context) {
        return fitMode(context) == FitMode.CONTAIN
                ? PostProcessOperation.PadImage.centered(target)
                : new PostProcessOperation.CropImage(target);
    }

    private static FitMode fitMode(RequestContext context) {
        String value = context.attribute(RequestContext.FIT_MODE, "cover");
        return "contain".equalsIgnoreCase(value) ? FitMode.CONTAIN : FitMode.COVER;
    }

    private static double aspectDistance(AspectRatio left, AspectRatio right) {
        return Math.abs(Math.log(left.ratio()) - Math.log(right.ratio()));
    }

    /**
     * Generated and target video formats plus local operations.
     */
    public record VideoFormats(
            VideoFormat generated,
            VideoFormat target,
            List<PostProcessOperation> operations,
            List<Degradation> degradations) {
    }

    /**
     * Generated and target audio formats plus local operations.
     */
    public record AudioFormats(
            AudioFormat generated,
            AudioFormat target,
            List<PostProcessOperation> operations,
            List<Degradation> degradations) {
    }

    /**
     * Generated and target image formats plus local operations.
     */
    public record ImageFormats(
            ImageFormat generated,
            ImageFormat target,
            List<PostProcessOperation> operations,
            List<Degradation> degradations) {
    }
}