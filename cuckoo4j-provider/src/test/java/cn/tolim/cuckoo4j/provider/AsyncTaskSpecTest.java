package cn.tolim.cuckoo4j.provider;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Validation tests for {@link AsyncTaskSpec}.
 */
class AsyncTaskSpecTest {

    @Test
    void defaultsAndCaseInsensitiveStatusMatching() {
        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .resultUrlPointer("/result/url")
                .build();

        assertEquals(Optional.empty(), spec.submitPath());
        assertEquals(Optional.empty(), spec.fetchPathTemplate());
        assertEquals("/id", spec.taskIdPointer());
        assertEquals("/status", spec.statusPointer());
        assertEquals(AsyncTaskSpec.DEFAULT_POLL_INTERVAL, spec.pollInterval());
        assertEquals(AsyncTaskSpec.DEFAULT_TIMEOUT, spec.timeout());
        assertTrue(spec.isSuccess("COMPLETED"));
        assertTrue(spec.isFailure("Failed"));
        assertFalse(spec.isSuccess("pending"));
        assertFalse(spec.isFailure("pending"));
    }

    @Test
    void pathsFallBackToEndpointPaths() {
        AsyncTaskSpec spec = AsyncTaskSpec.builder()
                .resultBase64Pointer("/result/b64")
                .build();

        assertEquals("/async/submit",
                spec.effectiveSubmitPath(Optional.of("/async/submit")));
        assertEquals("/async/{taskId}",
                spec.effectiveFetchPathTemplate(Optional.of("/async/{taskId}")));

        AsyncTaskSpec withPaths = AsyncTaskSpec.builder()
                .submitPath("/own/submit")
                .fetchPathTemplate("/own/{taskId}")
                .resultBase64Pointer("/result/b64")
                .build();
        assertEquals("/own/submit",
                withPaths.effectiveSubmitPath(Optional.of("/async/submit")));
        assertEquals("/own/{taskId}",
                withPaths.effectiveFetchPathTemplate(Optional.of("/async/{taskId}")));

        assertThrows(IllegalStateException.class,
                () -> spec.effectiveSubmitPath(Optional.empty()));
        assertThrows(IllegalStateException.class,
                () -> spec.effectiveFetchPathTemplate(Optional.empty()));
    }

    @Test
    void invalidSpecificationsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().resultUrlPointer("result").build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().submitPath("async").resultUrlPointer("/url")
                        .build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().fetchPathTemplate("/async")
                        .resultUrlPointer("/url").build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().resultUrlPointer("/url")
                        .successStatuses(Set.of()).build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().resultUrlPointer("/url")
                        .successStatuses(Set.of("done"))
                        .failureStatuses(Set.of("DONE")).build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().resultUrlPointer("/url")
                        .pollInterval(Duration.ZERO).build());

        assertThrows(IllegalArgumentException.class,
                () -> AsyncTaskSpec.builder().resultUrlPointer("/url")
                        .timeout(Duration.ofSeconds(-1)).build());
    }
}