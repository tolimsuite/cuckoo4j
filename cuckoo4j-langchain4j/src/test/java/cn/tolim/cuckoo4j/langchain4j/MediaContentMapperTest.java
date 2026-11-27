package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.generation.GenerationUsage;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.intent.ImageFormat;
import cn.tolim.cuckoo4j.contract.intent.ImageIntent;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.ReferenceRole;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.ImageGenerationPlan;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.AudioContent;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.data.message.VideoContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaContentMapperTest {

    @TempDir
    Path temp;

    private DefaultPlanningEngine planner;

    @BeforeEach
    void setUp() {
        planner = new DefaultPlanningEngine(
                new DefaultProviderRegistry(List.of(TestSupport.provider())));
    }

    @Test
    void mapsReferencesByRole() {
        URI image = temp.resolve("frame.png").toUri();
        URI video = temp.resolve("clip.mp4").toUri();
        URI audio = temp.resolve("voice.wav").toUri();

        Content imageContent = MediaContentMapper.toContent(MediaReference.firstFrame(image));
        Content videoContent = MediaContentMapper.toContent(
                MediaReference.video(video, Duration.ofSeconds(4)));
        Content audioContent = MediaContentMapper.toContent(
                MediaReference.audio(audio, Duration.ofSeconds(4)));

        ImageContent mappedImage = assertInstanceOf(ImageContent.class, imageContent);
        VideoContent mappedVideo = assertInstanceOf(VideoContent.class, videoContent);
        AudioContent mappedAudio = assertInstanceOf(AudioContent.class, audioContent);
        assertEquals(image, mappedImage.image().url());
        assertEquals(video, mappedVideo.video().url());
        assertEquals(audio, mappedAudio.audio().url());
    }

    @Test
    void fallsBackToMimeTypeForOtherRole() {
        URI image = temp.resolve("poster.png").toUri();
        MediaReference reference = new MediaReference(null, image, ReferenceRole.OTHER, null,
                Optional.empty(), Optional.empty(), Map.of());

        assertTrue(MediaContentMapper.supports(reference));
        assertInstanceOf(ImageContent.class, MediaContentMapper.toContent(reference));
    }

    @Test
    void mapsArtifactsByModality() {
        MediaArtifact image = MediaArtifact.image(temp.resolve("a.png").toUri(),
                new Resolution(1024, 1024), "image/png", 1);
        MediaArtifact audio = MediaArtifact.audio(temp.resolve("a.wav").toUri(),
                Duration.ofSeconds(2), "audio/wav", 1);
        MediaArtifact video = MediaArtifact.video(temp.resolve("a.mp4").toUri(),
                Duration.ofSeconds(2), Resolution.HD_720, 1);
        MediaArtifact vector = new MediaArtifact(temp.resolve("a.bin").toUri(), Modality.VECTOR,
                "application/octet-stream", Optional.empty(), Optional.empty(), 1, Map.of());

        assertInstanceOf(ImageContent.class, MediaContentMapper.toContent(image));
        assertInstanceOf(AudioContent.class, MediaContentMapper.toContent(audio));
        assertInstanceOf(VideoContent.class, MediaContentMapper.toContent(video));
        assertThrows(IllegalArgumentException.class, () -> MediaContentMapper.toContent(vector));
    }

    @Test
    void userMessageContainsTextAndSupportedReferences() {
        MediaReference image = MediaReference.image(temp.resolve("one.png").toUri());
        MediaReference unsupported = new MediaReference(null, temp.resolve("raw.bin").toUri(),
                ReferenceRole.OTHER, "application/octet-stream", Optional.empty(),
                Optional.empty(), Map.of());
        MediaReference audio = MediaReference.audio(temp.resolve("voice.wav").toUri(),
                Duration.ofSeconds(2));

        UserMessage message = MediaContentMapper.userMessage(
                "Describe these references", List.of(image, unsupported, audio));

        List<Content> contents = message.contents();
        assertEquals(3, contents.size());
        assertInstanceOf(TextContent.class, contents.get(0));
        assertEquals("Describe these references", ((TextContent) contents.get(0)).text());
        assertInstanceOf(ImageContent.class, contents.get(1));
        assertInstanceOf(AudioContent.class, contents.get(2));
        assertFalse(MediaContentMapper.supports(unsupported));
    }

    @Test
    void pipelineResultBecomesAiMessageWithGeneratedMedia() {
        ImageGenerationPlan plan = assertInstanceOf(ImageGenerationPlan.class,
                planner.plan(ImageIntent.of("A silver city poster", ImageFormat.square1024(2))));
        URI imageUri = temp.resolve("result.png").toUri();
        URI audioUri = temp.resolve("result.wav").toUri();
        URI videoUri = temp.resolve("result.mp4").toUri();
        PipelineResult result = new PipelineResult(
                plan,
                List.of(
                        MediaArtifact.image(imageUri, new Resolution(1024, 1024), "image/png", 10),
                        MediaArtifact.audio(audioUri, Duration.ofSeconds(2), "audio/wav", 10),
                        MediaArtifact.video(videoUri, Duration.ofSeconds(3), Resolution.HD_720, 10)),
                List.of(),
                GenerationUsage.empty(),
                List.of("task-1"));

        AiMessage message = MediaContentMapper.toAiMessage(result);

        assertEquals(1, message.images().size());
        assertEquals(1, message.audios().size());
        assertTrue(message.text().contains(imageUri.toString()));
        assertTrue(message.text().contains(audioUri.toString()));
        assertTrue(message.text().contains(videoUri.toString()));
        assertTrue(message.text().contains("IMAGE result from fake/image-1024"));
        assertEquals(List.of(videoUri),
                message.attributes().get(MediaContentMapper.GENERATED_VIDEO_URIS_KEY));
    }
}