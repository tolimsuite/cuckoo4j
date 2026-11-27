package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.intent.MediaIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import dev.langchain4j.data.audio.Audio;
import dev.langchain4j.data.image.Image;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.AudioContent;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.data.message.VideoContent;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Maps cuckoo4j media references and artifacts to LangChain4j chat content.
 *
 * <p>The URI is passed through unchanged. A local {@code file:} URI is therefore preserved as a
 * URI, which is useful for locally hosted models; a caller sending content to a remote model must
 * upload or rewrite local files first.</p>
 */
public final class MediaContentMapper {

    /**
     * {@link AiMessage} attribute key holding the generated video {@link URI}s.
     *
     * <p>LangChain4j 1.23 has no native generated-video attribute on {@link AiMessage}, so
     * {@link #toAiMessage(PipelineResult)} exposes videos as an immutable {@code List<URI>} under
     * this key. Consumers can hand each URI to {@link VideoContent#from(URI)} or upload it through
     * their own channel.</p>
     */
    public static final String GENERATED_VIDEO_URIS_KEY = "cuckoo4j.generatedVideoUris";

    private MediaContentMapper() {
    }

    /**
     * Returns whether a reference can be mapped to a LangChain4j content part.
     *
     * @param reference reference to inspect
     * @return true when the role or MIME type identifies a supported modality
     */
    public static boolean supports(MediaReference reference) {
        Objects.requireNonNull(reference, "reference");
        return modalityOf(reference).isPresent();
    }

    /**
     * Converts a reference to {@link ImageContent}, {@link AudioContent} or {@link VideoContent}.
     * The reference role wins over the MIME type; {@link cn.tolim.cuckoo4j.contract.intent.ReferenceRole#OTHER}
     * falls back to the MIME type.
     *
     * @param reference reference to convert
     * @return chat content
     * @throws IllegalArgumentException when the reference cannot be classified
     */
    public static Content toContent(MediaReference reference) {
        Objects.requireNonNull(reference, "reference");
        Modality modality = modalityOf(reference).orElseThrow(() -> new IllegalArgumentException(
                "Unsupported media reference role/MIME type: " + reference.role()
                        + " / " + reference.mimeType()));
        return content(modality, reference.location());
    }

    /**
     * Converts a generated artifact to its matching LangChain4j content part.
     *
     * @param artifact artifact to convert
     * @return chat content
     * @throws IllegalArgumentException for a vector artifact, which is not chat content
     */
    public static Content toContent(MediaArtifact artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return content(artifact.modality(), artifact.location());
    }

    /**
     * Builds a user message containing the supplied text followed by every supported reference.
     * References that cannot be classified are ignored.
     *
     * @param text       user text
     * @param references references to attach
     * @return a multimodal user message
     */
    public static UserMessage userMessage(String text, List<MediaReference> references) {
        Objects.requireNonNull(text, "text");
        List<Content> contents = new ArrayList<>();
        contents.add(TextContent.from(text));
        if (references != null) {
            for (MediaReference reference : references) {
                if (supports(reference)) {
                    contents.add(toContent(reference));
                }
            }
        }
        return UserMessage.from(contents);
    }

    /**
     * Builds a user message from the intent prompt and its attached references.
     *
     * @param intent intent whose prompt and references are used
     * @return a multimodal user message
     */
    public static UserMessage userMessage(MediaIntent intent) {
        Objects.requireNonNull(intent, "intent");
        return userMessage(intent.prompt(), intent.context().references());
    }

    /**
     * Converts a pipeline result to an AI message.
     *
     * <p>Generated images and audio are attached through the LangChain4j
     * {@link AiMessage#GENERATED_IMAGES_KEY} and {@link AiMessage#GENERATED_AUDIO_KEY} attributes.
     * Generated videos are exposed as a {@code List<URI>} under
     * {@link #GENERATED_VIDEO_URIS_KEY} because the LangChain4j {@link AiMessage} has no native
     * generated-video attribute. Every artifact URI, including video artifacts, is also listed in
     * the message text.</p>
     *
     * @param result pipeline result
     * @return AI message with a text summary and generated media attributes
     */
    public static AiMessage toAiMessage(PipelineResult result) {
        Objects.requireNonNull(result, "result");
        List<Image> images = new ArrayList<>();
        List<Audio> audio = new ArrayList<>();
        List<URI> videos = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        text.append(result.plan().modality())
                .append(" result from ")
                .append(result.plan().providerId())
                .append('/')
                .append(result.plan().modelId())
                .append(": ")
                .append(result.artifacts().size())
                .append(" artifact(s)");
        for (MediaArtifact artifact : result.artifacts()) {
            text.append('\n')
                    .append(artifact.modality())
                    .append(' ')
                    .append(artifact.mimeType())
                    .append(": ")
                    .append(artifact.location());
            switch (artifact.modality()) {
                case IMAGE -> images.add(Image.builder()
                        .url(artifact.location())
                        .mimeType(artifact.mimeType())
                        .build());
                case AUDIO -> audio.add(Audio.builder()
                        .url(artifact.location())
                        .mimeType(artifact.mimeType())
                        .build());
                case VIDEO -> videos.add(artifact.location());
                case VECTOR -> {
                    // Vectors are not chat content and are intentionally not attached.
                }
            }
        }
        Map<String, Object> attributes = new LinkedHashMap<>();
        if (!images.isEmpty()) {
            attributes.put(AiMessage.GENERATED_IMAGES_KEY, List.copyOf(images));
        }
        if (!audio.isEmpty()) {
            attributes.put(AiMessage.GENERATED_AUDIO_KEY, List.copyOf(audio));
        }
        if (!videos.isEmpty()) {
            attributes.put(GENERATED_VIDEO_URIS_KEY, List.copyOf(videos));
        }
        AiMessage.Builder builder = AiMessage.builder().text(text.toString());
        if (!attributes.isEmpty()) {
            builder.attributes(attributes);
        }
        return builder.build();
    }

    private static Optional<Modality> modalityOf(MediaReference reference) {
        if (reference.role().isImage()) {
            return Optional.of(Modality.IMAGE);
        }
        if (reference.role().isVideo()) {
            return Optional.of(Modality.VIDEO);
        }
        if (reference.role().isAudio()) {
            return Optional.of(Modality.AUDIO);
        }
        return modalityOfMimeType(reference.mimeType());
    }

    private static Optional<Modality> modalityOfMimeType(String mimeType) {
        String normalized = mimeType == null ? "" : mimeType.toLowerCase();
        if (normalized.startsWith("image/")) {
            return Optional.of(Modality.IMAGE);
        }
        if (normalized.startsWith("audio/")) {
            return Optional.of(Modality.AUDIO);
        }
        if (normalized.startsWith("video/")) {
            return Optional.of(Modality.VIDEO);
        }
        return Optional.empty();
    }

    private static Content content(Modality modality, URI location) {
        return switch (modality) {
            case IMAGE -> ImageContent.from(location);
            case AUDIO -> AudioContent.from(location);
            case VIDEO -> VideoContent.from(location);
            case VECTOR -> throw new IllegalArgumentException(
                    "Vector data cannot be mapped to LangChain4j chat content");
        };
    }
}