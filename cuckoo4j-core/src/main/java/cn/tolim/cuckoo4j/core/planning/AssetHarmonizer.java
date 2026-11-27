package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.AudioCapability;
import cn.tolim.cuckoo4j.contract.capability.ImageCapability;
import cn.tolim.cuckoo4j.contract.capability.VideoCapability;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.AudioIntent;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.ReferenceRole;
import cn.tolim.cuckoo4j.contract.intent.VideoIntent;
import cn.tolim.cuckoo4j.contract.plan.Degradation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Drops or preserves reference assets according to capability limits and the asset-reduction
 * policy, with deterministic priority: exact frames first, then references in request order.
 */
public final class AssetHarmonizer {

    /**
     * Selects video assets and distributes first/last frames across segments.
     */
    public VideoAssets harmonizeVideo(VideoIntent intent, VideoCapability capability) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(capability, "capability");
        CompressionPolicy policy = intent.context().compressionPolicy();
        List<MediaReference> references = intent.context().references();
        List<Degradation> degradations = new ArrayList<>();

        Optional<MediaReference> firstFrame = single(references, ReferenceRole.FIRST_FRAME);
        if (firstFrame.isPresent() && !capability.supports(VideoCapability.Feature.FIRST_FRAME)
                && !capability.supports(VideoCapability.Feature.IMAGE_TO_VIDEO)) {
            requireReduction(policy, "first frame");
            degradations.add(dropped("first frame"));
            firstFrame = Optional.empty();
        }
        Optional<MediaReference> lastFrame = single(references, ReferenceRole.LAST_FRAME);
        if (lastFrame.isPresent() && !capability.supports(VideoCapability.Feature.LAST_FRAME)) {
            requireReduction(policy, "last frame");
            degradations.add(dropped("last frame"));
            lastFrame = Optional.empty();
        }

        List<MediaReference> imageReferences = references.stream()
                .filter(reference -> reference.role() == ReferenceRole.REFERENCE_IMAGE
                        || reference.role() == ReferenceRole.STYLE_REFERENCE)
                .toList();
        if (!imageReferences.isEmpty()
                && !capability.supports(VideoCapability.Feature.REFERENCE_IMAGES)) {
            requireReduction(policy, "reference images");
            degradations.add(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Model does not accept reference images; references dropped",
                    Integer.toString(imageReferences.size()), "0"));
            imageReferences = List.of();
        } else if (imageReferences.size() > capability.referenceLimit().images()) {
            requireReduction(policy, "reference images");
            List<MediaReference> kept = imageReferences.subList(0, capability.referenceLimit().images());
            degradations.add(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Too many reference images; kept the first " + kept.size(),
                    Integer.toString(imageReferences.size()), Integer.toString(kept.size())));
            imageReferences = List.copyOf(kept);
        }

        List<MediaReference> videoReferences = references.stream()
                .filter(reference -> reference.role() == ReferenceRole.REFERENCE_VIDEO
                        || reference.role() == ReferenceRole.SOURCE_VIDEO)
                .toList();
        if (!videoReferences.isEmpty()
                && !capability.supports(VideoCapability.Feature.REFERENCE_VIDEOS)) {
            requireReduction(policy, "reference videos");
            degradations.add(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Model does not accept reference videos; references dropped",
                    Integer.toString(videoReferences.size()), "0"));
            videoReferences = List.of();
        } else if (videoReferences.size() > capability.referenceLimit().videos()) {
            requireReduction(policy, "reference videos");
            List<MediaReference> kept = videoReferences.subList(0, capability.referenceLimit().videos());
            degradations.add(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Too many reference videos; kept the first " + kept.size(),
                    Integer.toString(videoReferences.size()), Integer.toString(kept.size())));
            videoReferences = List.copyOf(kept);
        }

        List<MediaReference> audioReferences = references.stream()
                .filter(reference -> reference.role() == ReferenceRole.REFERENCE_AUDIO
                        || reference.role() == ReferenceRole.DRIVING_AUDIO)
                .toList();
        if (!audioReferences.isEmpty()
                && !capability.supports(VideoCapability.Feature.REFERENCE_AUDIO)) {
            requireReduction(policy, "reference audio");
            degradations.add(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Model does not accept reference audio; audio references dropped",
                    Integer.toString(audioReferences.size()), "0"));
            audioReferences = List.of();
        } else {
            long maxMillis = capability.referenceLimit().maxAudioDuration().toMillis();
            if (maxMillis > 0) {
                List<MediaReference> kept = new ArrayList<>();
                int dropped = 0;
                for (MediaReference reference : audioReferences) {
                    boolean tooLong = reference.duration()
                            .map(duration -> duration.toMillis() > maxMillis)
                            .orElse(false);
                    if (tooLong) {
                        dropped++;
                    } else {
                        kept.add(reference);
                    }
                }
                if (dropped > 0) {
                    requireReduction(policy, "long reference audio");
                    degradations.add(new Degradation(
                            Degradation.Type.REFERENCE_TRUNCATED,
                            "Reference audio longer than the model limit was dropped",
                            dropped + " asset(s)",
                            "max " + capability.referenceLimit().maxAudioDuration()));
                    audioReferences = List.copyOf(kept);
                }
            }
        }

        List<MediaReference> common = new ArrayList<>();
        common.addAll(imageReferences);
        common.addAll(videoReferences);
        common.addAll(audioReferences);
        common.addAll(references.stream()
                .filter(reference -> reference.role() == ReferenceRole.OTHER)
                .toList());

        return new VideoAssets(firstFrame, lastFrame, List.copyOf(common),
                List.copyOf(degradations));
    }

    /**
     * Selects image references up to the model limit.
     */
    public ImageAssets harmonizeImage(ImageIntent intent, ImageCapability capability) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(capability, "capability");
        CompressionPolicy policy = intent.context().compressionPolicy();
        List<MediaReference> imageReferences = intent.context().references().stream()
                .filter(reference -> reference.role().isImage())
                .toList();
        if (imageReferences.isEmpty()) {
            return new ImageAssets(List.of(), List.of());
        }
        if (capability.maxReferenceImages() == 0) {
            requireReduction(policy, "image references");
            return new ImageAssets(List.of(), List.of(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Model does not accept image references; references dropped",
                    Integer.toString(imageReferences.size()), "0")));
        }
        if (imageReferences.size() > capability.maxReferenceImages()) {
            requireReduction(policy, "image references");
            List<MediaReference> kept = List.copyOf(
                    imageReferences.subList(0, capability.maxReferenceImages()));
            return new ImageAssets(kept, List.of(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Too many image references; kept the first " + kept.size(),
                    Integer.toString(imageReferences.size()), Integer.toString(kept.size()))));
        }
        return new ImageAssets(List.copyOf(imageReferences), List.of());
    }

    /**
     * Selects audio references. Audio models either accept them or they are dropped.
     */
    public AudioAssets harmonizeAudio(AudioIntent intent, AudioCapability capability) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(capability, "capability");
        List<MediaReference> audioReferences = intent.context().references().stream()
                .filter(reference -> reference.role().isAudio())
                .toList();
        if (!audioReferences.isEmpty()
                && !capability.supports(AudioCapability.Feature.REFERENCE_AUDIO)) {
            requireReduction(intent.context().compressionPolicy(), "reference audio");
            return new AudioAssets(List.of(), List.of(new Degradation(
                    Degradation.Type.ASSETS_DROPPED,
                    "Model does not accept reference audio; references dropped",
                    Integer.toString(audioReferences.size()), "0")));
        }
        return new AudioAssets(List.copyOf(audioReferences), List.of());
    }

    private static Optional<MediaReference> single(List<MediaReference> references, ReferenceRole role) {
        return references.stream().filter(reference -> reference.role() == role).findFirst();
    }

    private static void requireReduction(CompressionPolicy policy, String asset) {
        if (!policy.assetReductionActive()) {
            throw new PlanningException(
                    "Model cannot use " + asset + " and asset reduction is disabled");
        }
    }

    private static Degradation dropped(String asset) {
        return new Degradation(Degradation.Type.ASSETS_DROPPED,
                "Model cannot use the requested " + asset + "; dropped",
                asset, "dropped");
    }

    /**
     * Selected image assets.
     */
    public record ImageAssets(List<MediaReference> references, List<Degradation> degradations) {
        public ImageAssets {
            references = references == null ? List.of() : List.copyOf(references);
            degradations = degradations == null ? List.of() : List.copyOf(degradations);
        }
    }

    /**
     * Selected audio assets.
     */
    public record AudioAssets(List<MediaReference> references, List<Degradation> degradations) {
        public AudioAssets {
            references = references == null ? List.of() : List.copyOf(references);
            degradations = degradations == null ? List.of() : List.copyOf(degradations);
        }
    }

    /**
     * Selected video assets with per-segment distribution.
     */
    public record VideoAssets(
            Optional<MediaReference> firstFrame,
            Optional<MediaReference> lastFrame,
            List<MediaReference> commonReferences,
            List<Degradation> degradations) {

        public VideoAssets {
            firstFrame = firstFrame == null ? Optional.empty() : firstFrame;
            lastFrame = lastFrame == null ? Optional.empty() : lastFrame;
            commonReferences = commonReferences == null ? List.of() : List.copyOf(commonReferences);
            degradations = degradations == null ? List.of() : List.copyOf(degradations);
        }

        /**
         * References for one segment. First frame is attached to the opening segment only; last
         * frame to the closing segment only.
         */
        public List<MediaReference> forSegment(int index, int segmentCount) {
            List<MediaReference> result = new ArrayList<>();
            if (index == 0) {
                firstFrame.ifPresent(result::add);
            }
            result.addAll(commonReferences);
            if (index == segmentCount - 1) {
                lastFrame.ifPresent(result::add);
            }
            return List.copyOf(result);
        }
    }
}