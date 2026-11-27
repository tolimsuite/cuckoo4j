package cn.tolim.cuckoo4j.core.prompt;

import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressionRequest;
import cn.tolim.cuckoo4j.contract.plan.PromptPlan;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeuristicPromptCompressorTest {

    private final HeuristicPromptCompressor compressor = new HeuristicPromptCompressor();

    @Test
    void shortPromptIsUnchanged() {
        PromptPlan plan = compressor.compress(new PromptCompressionRequest(
                "A calm lake at sunrise.", "blurry", 200, List.of(), false, false, true));

        assertEquals("A calm lake at sunrise.", plan.compressedPrompt());
        assertEquals("blurry", plan.negativePrompt());
        assertFalse(plan.truncated());
        assertTrue(plan.injectedCues().isEmpty());
    }

    @Test
    void longPromptRespectsBudgetAndKeepsImportantPhrase() {
        String prompt = "A silver-haired captain in a navy uniform stands on a starship bridge. "
                + "The camera slowly pushes in. Neon consoles blink. A massive fleet jumps to warp "
                + "outside the window. The bridge shakes violently. The scene ends in darkness.";
        PromptPlan plan = compressor.compress(new PromptCompressionRequest(
                prompt, "blurry, low quality", 90,
                List.of("silver-haired captain"), false, false, true));

        assertTrue(plan.compressedPrompt().length() <= 90,
                () -> "length=" + plan.compressedPrompt().length() + " prompt=" + plan.compressedPrompt());
        assertTrue(plan.compressedPrompt().contains("silver-haired captain"));
        assertTrue(plan.compressedPrompt().contains("starship"));
        assertEquals("blurry, low quality", plan.negativePrompt());
        assertTrue(plan.truncated());
        assertTrue(plan.savedCharacters() > 0);
    }

    @Test
    void temporalCompressionAppendsOnlyDeveloperSuppliedCues() {
        PromptPlan plan = compressor.compress(new PromptCompressionRequest(
                "A runner crosses a neon city street.", "", 800, List.of(), true, true, true,
                List.of("fast-paced action", "镜头快速推进")));

        assertTrue(plan.compressedPrompt().contains("fast-paced action"));
        assertTrue(plan.compressedPrompt().contains("镜头快速推进"));
        assertEquals(2, plan.injectedCues().size());
    }

    @Test
    void temporalCompressionDoesNotInventPromptText() {
        String prompt = "A runner crosses a neon city street.";
        PromptPlan plan = compressor.compress(new PromptCompressionRequest(
                prompt, "", 800, List.of(), true, true, true, List.of()));

        assertEquals(prompt, plan.compressedPrompt());
        assertTrue(plan.injectedCues().isEmpty());
    }

    @Test
    void negativePromptCanBeDroppedExplicitly() {
        PromptPlan plan = compressor.compress(new PromptCompressionRequest(
                "A red fox in snow.", "blurry", 200, List.of(), false, false, false));

        assertEquals("", plan.negativePrompt());
    }

    @Test
    void unlimitedBudgetStillAllowsDeveloperSuppliedCueInjection() {
        PromptPlan plan = compressor.compress(new PromptCompressionRequest(
                "A dancer spins under rain.", "", 0, List.of(), true, true, true,
                List.of("continuous motion")));

        assertTrue(plan.compressedPrompt().contains("continuous motion"));
        assertFalse(plan.truncated());
    }
}