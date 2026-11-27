package cn.tolim.cuckoo4j.provider;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Validation and default tests for {@link EndpointPaths}.
 */
class EndpointPathsTest {

    @Test
    void defaultsMatchTheDocumentedLayout() {
        EndpointPaths paths = EndpointPaths.defaults();

        assertEquals("/videos", paths.videoSubmitPath());
        assertEquals("/videos/{taskId}", paths.videoFetchPathTemplate());
        assertEquals("/videos/{taskId}/content", paths.videoContentPathTemplate());
        assertEquals("/images/generations", paths.imageGenerationPath());
        assertEquals("/images/edits", paths.imageEditPath());
        assertEquals("/audio/speech", paths.audioSpeechPath());
        assertEquals("/embeddings", paths.embeddingsPath());
        assertEquals(Optional.empty(), paths.asyncImageSubmitPath());
        assertEquals(Optional.empty(), paths.asyncImageFetchPathTemplate());
        assertEquals(Optional.empty(), paths.asyncTtsSubmitPath());
        assertEquals(Optional.empty(), paths.asyncTtsFetchPathTemplate());
    }

    @Test
    void customPathsAndAsyncTemplatesAreExposed() {
        EndpointPaths paths = EndpointPaths.builder()
                .videoSubmitPath("/jobs")
                .videoFetchPathTemplate("/jobs/{taskId}")
                .videoContentPathTemplate("/jobs/{taskId}/media")
                .imageGenerationPath("/pictures")
                .imageEditPath("/pictures/edit")
                .audioSpeechPath("/voices")
                .embeddingsPath("/vectors")
                .asyncImageSubmitPath("/async/pictures")
                .asyncImageFetchPathTemplate("/async/pictures/{taskId}")
                .asyncTtsSubmitPath("/async/voices")
                .asyncTtsFetchPathTemplate("/async/voices/{taskId}")
                .build();

        assertEquals("/jobs", paths.videoSubmitPath());
        assertEquals("/jobs/{taskId}", paths.videoFetchPathTemplate());
        assertEquals("/jobs/{taskId}/media", paths.videoContentPathTemplate());
        assertEquals("/pictures", paths.imageGenerationPath());
        assertEquals("/pictures/edit", paths.imageEditPath());
        assertEquals("/voices", paths.audioSpeechPath());
        assertEquals("/vectors", paths.embeddingsPath());
        assertEquals(Optional.of("/async/pictures"), paths.asyncImageSubmitPath());
        assertEquals(Optional.of("/async/pictures/{taskId}"),
                paths.asyncImageFetchPathTemplate());
        assertEquals(Optional.of("/async/voices"), paths.asyncTtsSubmitPath());
        assertEquals(Optional.of("/async/voices/{taskId}"), paths.asyncTtsFetchPathTemplate());
    }

    @Test
    void invalidPathsAreRejected() {
        IllegalArgumentException relative = assertThrows(IllegalArgumentException.class,
                () -> EndpointPaths.builder().imageGenerationPath("images").build());
        assertTrue(relative.getMessage().contains("must start with '/'"));

        IllegalArgumentException template = assertThrows(IllegalArgumentException.class,
                () -> EndpointPaths.builder().videoFetchPathTemplate("/videos").build());
        assertTrue(template.getMessage().contains("{taskId}"));

        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
                () -> EndpointPaths.builder().audioSpeechPath(" ").build());
        assertTrue(blank.getMessage().contains("audioSpeechPath"));
    }
}