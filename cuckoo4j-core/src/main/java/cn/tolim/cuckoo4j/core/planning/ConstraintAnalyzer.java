package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.capability.VectorCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.AudioFormat;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.ReferenceRole;
import cn.tolim.cuckoo4j.contract.intent.VectorIntent;
import cn.tolim.cuckoo4j.contract.intent.VideoFormat;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.ConstraintFinding;
import cn.tolim.cuckoo4j.contract.plan.ConstraintKind;
import cn.tolim.cuckoo4j.contract.plan.ConstraintReport;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compares an intent with one model capability and emits EXACT / ADJUSTABLE / UNSUPPORTED
 * findings. The analyzer never mutates a request and never talks to a provider.
 */
public final class ConstraintAnalyzer {

    private final TemporalCompressionSolver temporalSolver;

    public ConstraintAnalyzer() {
        this(new TemporalCompressionSolver());
    }

    public ConstraintAnalyzer(TemporalCompressionSolver temporalSolver) {
        this.temporalSolver = Objects.requireNonNull(temporalSolver, "temporalSolver");
    }

    public ConstraintReport analyze(MediaIntent intent, ModelCapabilities model) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(model, "model");
        if (!model.supports(intent.modality())) {
            return new ConstraintReport(List.of(ConstraintFinding.unsupported(
                    ConstraintKind.OTHER,
                    "Model does not support " + intent.modality(),
                    intent.modality().name(), model.key(), "Choose a model of the requested modality")));
        }
        List<ConstraintFinding> findings = new ArrayList<>();
        CompressionPolicy policy = intent.context().compressionPolicy();
        switch (intent) {
            case VideoIntent video -> analyzeVideo(video, model.video().orElseThrow(), policy, findings);
            case AudioIntent audio -> analyzeAudio(audio, model.audio().orElseThrow(), policy, findings);
            case ImageIntent image -> analyzeImage(image, model.image().orElseThrow(), policy, findings);
            case VectorIntent vector -> analyzeVector(vector, model.vector().orElseThrow(), policy, findings);
        }
        checkPromptBudget(intent, policy, findings);
        return new ConstraintReport(findings);
    }

    private void analyzeVideo(
            VideoIntent intent, VideoCapability capability, CompressionPolicy policy,
            List<ConstraintFinding> findings) {
        checkDuration(intent.targetDuration(), capability.durationRange(), policy, findings);
        VideoFormat format = intent.format();
        if (!capability.supports(format.aspectRatio())) {
            addAspect(findings, policy, format.aspectRatio().asString(),
                    capability.aspectRatios().toString());
        }
        if (!capability.supports(format.resolution())) {
            if (policy.resolutionDowngradeActive()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.RESOLUTION,
                        "Requested resolution is not natively supported; a nearby resolution will be generated and scaled",
                        format.resolution().toString(),
                        capability.resolutions().toString(),
                        "Generate at a supported resolution and scale/trim locally"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.RESOLUTION,
                        "Requested resolution is not supported",
                        format.resolution().toString(),
                        capability.resolutions().toString(),
                        "Enable resolution downgrade or choose another model"));
            }
        }
        if (!capability.supportsFrameRate(format.framesPerSecond())) {
            if (policy.enabled()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.FRAME_RATE,
                        "Frame rate will be converted locally",
                        Integer.toString(format.framesPerSecond()),
                        capability.frameRates().toString(),
                        "Generate at a supported frame rate then retime the frame rate"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.FRAME_RATE,
                        "Requested frame rate is not supported",
                        Integer.toString(format.framesPerSecond()),
                        capability.frameRates().toString(),
                        "Enable compression or choose another model"));
            }
        }
        if (!capability.supportsContainer(format.container())) {
            if (policy.enabled()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.OTHER,
                        "Container will be transcoded",
                        format.container(),
                        capability.containers().toString(),
                        "Generate in a supported container and transcode"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.OTHER,
                        "Requested container is not supported",
                        format.container(),
                        capability.containers().toString(),
                        "Enable compression or choose another model"));
            }
        }
        if (format.includeAudio() && !capability.supports(VideoCapability.Feature.NATIVE_AUDIO)) {
            if (policy.audioDropActive()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.AUDIO_TRACK,
                        "Model cannot generate audio; the output will be silent",
                        "audio=true", "audio=false", "Drop audio or choose a model with native audio"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.AUDIO_TRACK,
                        "Model cannot generate the requested audio track",
                        "audio=true", "audio=false", "Enable audio drop or choose another model"));
            }
        }

        List<MediaReference> references = intent.context().references();
        int referenceImages = count(references, ReferenceRole.REFERENCE_IMAGE, ReferenceRole.STYLE_REFERENCE);
        if (referenceImages > capability.referenceLimit().images()) {
            addReferenceCount(findings, policy, "images", referenceImages,
                    capability.referenceLimit().images());
        }
        int referenceVideos = count(references, ReferenceRole.REFERENCE_VIDEO);
        if (referenceVideos > capability.referenceLimit().videos()) {
            addReferenceCount(findings, policy, "videos", referenceVideos,
                    capability.referenceLimit().videos());
        }
        if (hasRole(references, ReferenceRole.FIRST_FRAME)
                && !capability.supports(VideoCapability.Feature.FIRST_FRAME)
                && !capability.supports(VideoCapability.Feature.IMAGE_TO_VIDEO)) {
            addFeatureDrop(findings, policy, "first frame");
        }
        if (hasRole(references, ReferenceRole.LAST_FRAME)
                && !capability.supports(VideoCapability.Feature.LAST_FRAME)) {
            addFeatureDrop(findings, policy, "last frame");
        }
        if (hasRole(references, ReferenceRole.REFERENCE_VIDEO)
                && !capability.supports(VideoCapability.Feature.REFERENCE_VIDEOS)) {
            addFeatureDrop(findings, policy, "reference video");
        }
        List<MediaReference> audioReferences = references.stream()
                .filter(reference -> reference.role() == ReferenceRole.REFERENCE_AUDIO
                        || reference.role() == ReferenceRole.DRIVING_AUDIO)
                .toList();
        if (!audioReferences.isEmpty()
                && !capability.supports(VideoCapability.Feature.REFERENCE_AUDIO)) {
            addFeatureDrop(findings, policy, "reference audio");
        }
        Duration maxAudio = capability.referenceLimit().maxAudioDuration();
        boolean audioTooLong = !maxAudio.isZero() && audioReferences.stream()
                .map(MediaReference::duration)
                .flatMap(java.util.Optional::stream)
                .anyMatch(duration -> duration.compareTo(maxAudio) > 0);
        if (audioTooLong) {
            if (policy.assetReductionActive()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.REFERENCE_DURATION,
                        "Reference audio exceeds the model limit and will be dropped",
                        "reference audio longer than " + maxAudio, maxAudio.toString(),
                        "Trim the reference or allow asset reduction"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.REFERENCE_DURATION,
                        "Reference audio exceeds the model limit",
                        "reference audio longer than " + maxAudio, maxAudio.toString(),
                        "Trim the reference or enable asset reduction"));
            }
        }
    }

    private void analyzeAudio(
            AudioIntent intent, AudioCapability capability, CompressionPolicy policy,
            List<ConstraintFinding> findings) {
        checkDuration(intent.targetDuration(), capability.durationRange(), policy, findings);
        int characters = intent.context().prompt().length();
        if (characters > capability.maxCharacters()) {
            int requiredSegments = (int) Math.ceil(characters / (double) capability.maxCharacters());
            if (policy.recursiveSplitActive() && requiredSegments <= policy.maxSegments()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.OTHER,
                        "Text will be split across " + requiredSegments + " speech segments",
                        characters + " characters", capability.maxCharacters() + " per request",
                        "Split the text and concatenate audio"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.OTHER,
                        "Text exceeds the model character limit",
                        characters + " characters", capability.maxCharacters() + " per request",
                        "Shorten the text, split manually or enable recursive splitting"));
            }
        }
        AudioFormat format = intent.format();
        if (!capability.supportsSampleRate(format.sampleRate())) {
            if (policy.enabled()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.AUDIO_FORMAT,
                        "Audio will be resampled locally",
                        Integer.toString(format.sampleRate()),
                        capability.sampleRates().toString(), "Resample after generation"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.AUDIO_FORMAT,
                        "Requested sample rate is not supported",
                        Integer.toString(format.sampleRate()),
                        capability.sampleRates().toString(), "Enable compression or choose another model"));
            }
        }
        if (format.channels() > capability.maxChannels()) {
            if (policy.enabled()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.AUDIO_FORMAT,
                        "Audio will be generated with fewer channels and remixed locally",
                        Integer.toString(format.channels()), Integer.toString(capability.maxChannels()),
                        "Downmix then resample to the requested channel count"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.AUDIO_FORMAT,
                        "Requested channel count is not supported",
                        Integer.toString(format.channels()), Integer.toString(capability.maxChannels()),
                        "Enable compression or choose another model"));
            }
        }
        if (!capability.supportsFormat(format.container())) {
            if (policy.enabled()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.AUDIO_FORMAT,
                        "Audio container will be transcoded",
                        format.container(), capability.formats().toString(),
                        "Transcode after generation"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.AUDIO_FORMAT,
                        "Requested audio container is not supported",
                        format.container(), capability.formats().toString(),
                        "Enable compression or choose another model"));
            }
        }
        if (!format.emotion().isBlank()
                && !capability.supports(AudioCapability.Feature.EMOTION)) {
            addAudioSetting(findings, policy, "emotion");
        }
        if (Math.abs(format.speed() - 1.0) > 1e-6
                && !capability.supports(AudioCapability.Feature.SPEED_CONTROL)) {
            addAudioSetting(findings, policy, "speed");
        }
        List<MediaReference> audioReferences = intent.context().references().stream()
                .filter(reference -> reference.role() == ReferenceRole.REFERENCE_AUDIO
                        || reference.role() == ReferenceRole.DRIVING_AUDIO)
                .toList();
        if (!audioReferences.isEmpty()
                && !capability.supports(AudioCapability.Feature.REFERENCE_AUDIO)) {
            addFeatureDrop(findings, policy, "reference audio");
        }
    }

    private void analyzeImage(
            ImageIntent intent, ImageCapability capability, CompressionPolicy policy,
            List<ConstraintFinding> findings) {
        int count = intent.format().count();
        if (count > capability.maxBatchSize()) {
            int batches = (int) Math.ceil(count / (double) capability.maxBatchSize());
            if (policy.recursiveSplitActive() && batches <= policy.maxSegments()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.BATCH_SIZE,
                        "Image request will be split into " + batches + " provider batches",
                        Integer.toString(count), Integer.toString(capability.maxBatchSize()),
                        "Split batches and merge results"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.BATCH_SIZE,
                        "Requested image count exceeds the model's batch limit",
                        Integer.toString(count), Integer.toString(capability.maxBatchSize()),
                        "Reduce the count or enable recursive splitting"));
            }
        }
        if (!capability.supports(intent.format().aspectRatio())) {
            addAspect(findings, policy, intent.format().aspectRatio().asString(),
                    capability.aspectRatios().toString());
        }
        if (intent.format().resolution().width() > capability.maxResolution().width()
                || intent.format().resolution().height() > capability.maxResolution().height()) {
            if (policy.resolutionDowngradeActive()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.RESOLUTION,
                        "Image will be generated at a lower resolution and scaled to the request",
                        intent.format().resolution().toString(),
                        capability.maxResolution().toString(), "Generate within the maximum then resize"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.RESOLUTION,
                        "Requested resolution exceeds the model maximum",
                        intent.format().resolution().toString(),
                        capability.maxResolution().toString(),
                        "Enable resolution downgrade or choose another model"));
            }
        }
        long references = intent.context().references().stream()
                .filter(reference -> reference.role().isImage())
                .count();
        if (references > capability.maxReferenceImages()) {
            addReferenceCount(findings, policy, "images", (int) references,
                    capability.maxReferenceImages());
        }
        if (!capability.supportsFormat(intent.format().container())) {
            if (policy.enabled()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.OTHER,
                        "Image container will be transcoded",
                        intent.format().container(), capability.formats().toString(),
                        "Write the final image in the requested format"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.OTHER,
                        "Requested image format is not supported",
                        intent.format().container(), capability.formats().toString(),
                        "Enable compression or choose another model"));
            }
        }
    }

    private void analyzeVector(
            VectorIntent intent, VectorCapability capability, CompressionPolicy policy,
            List<ConstraintFinding> findings) {
        if (!capability.supportsDimension(intent.dimensions())) {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.VECTOR_DIMENSION,
                    "Requested vector dimension is not supported",
                    Integer.toString(intent.dimensions()), capability.dimensions().toString(),
                    "Choose a supported dimension or another model"));
        }
        if (!capability.supports(intent.metric())) {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.DISTANCE_METRIC,
                    "Requested distance metric is not supported",
                    intent.metric().name(), capability.metrics().toString(),
                    "Choose a supported metric or another model"));
        }
        int count = intent.texts().size();
        if (count > capability.maxBatchSize()) {
            int batches = (int) Math.ceil(count / (double) capability.maxBatchSize());
            if (policy.recursiveSplitActive() && batches <= policy.maxSegments()) {
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.BATCH_SIZE,
                        "Embedding request will be split into " + batches + " provider batches",
                        Integer.toString(count), Integer.toString(capability.maxBatchSize()),
                        "Split batches and merge vectors in order"));
            } else {
                findings.add(ConstraintFinding.unsupported(
                        ConstraintKind.BATCH_SIZE,
                        "Requested embedding batch exceeds the model limit",
                        Integer.toString(count), Integer.toString(capability.maxBatchSize()),
                        "Reduce the batch or enable recursive splitting"));
            }
        }
        boolean tooManyTokens = intent.texts().stream()
                .anyMatch(text -> estimateTokens(text) > capability.maxInputTokens());
        if (tooManyTokens) {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.OTHER,
                    "At least one text exceeds the model token limit",
                    "estimated tokens over " + capability.maxInputTokens(),
                    Integer.toString(capability.maxInputTokens()),
                    "Shorten the text or choose a larger-context embedding model"));
        }
    }

    private void checkDuration(
            Duration target, cn.tolim.cuckoo4j.contract.capability.DurationRange range,
            CompressionPolicy policy, List<ConstraintFinding> findings) {
        try {
            TemporalCompressionSolver.TemporalPlan plan = temporalSolver.solve(target, range, policy);
            if (!plan.degradations().isEmpty()) {
                String detail = plan.degradations().stream()
                        .map(degradation -> degradation.type() + ": " + degradation.message())
                        .reduce((left, right) -> left + "; " + right)
                        .orElse("duration adjusted");
                findings.add(ConstraintFinding.adjustable(
                        ConstraintKind.DURATION,
                        "Duration will be adapted: " + detail,
                        target.toString(), range.min() + ".." + range.max(),
                        "Apply the planned stretch/split/trim"));
            }
        } catch (PlanningException exception) {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.DURATION,
                    exception.getMessage(),
                    target.toString(), range.min() + ".." + range.max(),
                    "Relax the compression policy or choose another model"));
        }
    }

    private void checkPromptBudget(
            MediaIntent intent, CompressionPolicy policy, List<ConstraintFinding> findings) {
        if (intent instanceof AudioIntent || intent instanceof VectorIntent
                || !policy.hasPromptBudget()) {
            return;
        }
        int length = intent.prompt().length();
        if (length <= policy.promptBudgetCharacters()) {
            return;
        }
        if (policy.promptCompressionActive()) {
            findings.add(ConstraintFinding.adjustable(
                    ConstraintKind.PROMPT_BUDGET,
                    "Prompt exceeds the configured budget and will be compressed",
                    Integer.toString(length),
                    Integer.toString(policy.promptBudgetCharacters()),
                    "Apply deterministic prompt compression"));
        } else {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.PROMPT_BUDGET,
                    "Prompt exceeds the configured budget and compression is disabled",
                    Integer.toString(length),
                    Integer.toString(policy.promptBudgetCharacters()),
                    "Enable prompt compression or shorten the prompt"));
        }
    }

    private static void addAspect(
            List<ConstraintFinding> findings, CompressionPolicy policy, String requested,
            String supported) {
        if (policy.resolutionDowngradeActive()) {
            findings.add(ConstraintFinding.adjustable(
                    ConstraintKind.ASPECT_RATIO,
                    "Requested aspect ratio will be generated at the nearest supported ratio and refit locally",
                    requested, supported, "Crop or pad to the requested ratio"));
        } else {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.ASPECT_RATIO,
                    "Requested aspect ratio is not supported",
                    requested, supported, "Enable resolution downgrade or choose another model"));
        }
    }

    private static void addReferenceCount(
            List<ConstraintFinding> findings, CompressionPolicy policy, String kind,
            int requested, int supported) {
        if (policy.assetReductionActive()) {
            findings.add(ConstraintFinding.adjustable(
                    ConstraintKind.REFERENCE_COUNT,
                    "Too many reference " + kind + "; the least important will be dropped",
                    Integer.toString(requested), Integer.toString(supported),
                    "Enable asset reduction ranking"));
        } else {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.REFERENCE_COUNT,
                    "Too many reference " + kind,
                    Integer.toString(requested), Integer.toString(supported),
                    "Remove references or enable asset reduction"));
        }
    }

    private static void addFeatureDrop(
            List<ConstraintFinding> findings, CompressionPolicy policy, String feature) {
        if (policy.assetReductionActive()) {
            findings.add(ConstraintFinding.adjustable(
                    ConstraintKind.REFERENCE_COUNT,
                    "Model cannot use the requested " + feature + "; it will be dropped",
                    feature, "unsupported", "Allow asset reduction or choose another model"));
        } else {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.REFERENCE_COUNT,
                    "Model cannot use the requested " + feature,
                    feature, "unsupported", "Enable asset reduction or choose another model"));
        }
    }

    private static void addAudioSetting(
            List<ConstraintFinding> findings, CompressionPolicy policy, String setting) {
        if (policy.enabled()) {
            findings.add(ConstraintFinding.adjustable(
                    ConstraintKind.AUDIO_FORMAT,
                    "Audio " + setting + " will be ignored or achieved through time stretching",
                    setting, "unsupported", "Apply an audio-setting fallback"));
        } else {
            findings.add(ConstraintFinding.unsupported(
                    ConstraintKind.AUDIO_FORMAT,
                    "Audio " + setting + " is not supported",
                    setting, "unsupported", "Enable compression or choose another model"));
        }
    }

    private static int count(List<MediaReference> references, ReferenceRole... roles) {
        int count = 0;
        for (MediaReference reference : references) {
            for (ReferenceRole role : roles) {
                if (reference.role() == role) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private static boolean hasRole(List<MediaReference> references, ReferenceRole role) {
        return references.stream().anyMatch(reference -> reference.role() == role);
    }

    private static int estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, text.length() / 4);
    }
}