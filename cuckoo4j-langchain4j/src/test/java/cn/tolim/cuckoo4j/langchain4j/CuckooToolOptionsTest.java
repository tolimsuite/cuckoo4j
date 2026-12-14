package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.intent.FitMode;
import cn.tolim.cuckoo4j.contract.intent.MediaReference;
import cn.tolim.cuckoo4j.contract.intent.ReferenceRole;
import cn.tolim.cuckoo4j.contract.intent.RequestContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CuckooToolOptionsTest {

    @Test
    void parsesBudgetCompressionCuesReferencesAndPreferences() {
        String json = """
                {
                  "budget": {"maxCost": 2.50, "currency": "EUR"},
                  "compression": {
                    "enabled": false,
                    "promptCompression": false,
                    "temporalStretch": true,
                    "recursiveSplit": false,
                    "resolutionDowngrade": false,
                    "assetReduction": true,
                    "audioDrop": true,
                    "injectMotionCues": false,
                    "maxSlowdownFactor": 3.5,
                    "maxSpeedupFactor": 1.5,
                    "maxSegments": 6,
                    "promptBudgetCharacters": 321,
                    "preserveNegativePrompt": false
                  },
                  "motionCues": ["slow pan", "gentle zoom"],
                  "mustKeepPhrases": ["mountain lake"],
                  "references": [
                    {"uri": "file:///tmp/frame.png", "role": "first_frame", "mimeType": "image/png"},
                    {"uri": "https://example.test/clip.mp4"}
                  ],
                  "preferredProvider": "provider-a",
                  "preferredModel": "model-b",
                  "fitMode": "contain",
                  "preference": "exactFirst",
                  "detail": "detail"
                }
                """;

        CuckooToolOptions options = CuckooToolOptions.parse(json);

        assertEquals(0, options.budget().orElseThrow().maxAmount().orElseThrow()
                .compareTo(new BigDecimal("2.5")));
        assertEquals("EUR", options.budget().orElseThrow().currency());

        CompressionPolicy compression = options.compressionPolicy().orElseThrow();
        assertFalse(compression.enabled());
        assertFalse(compression.promptCompression());
        assertTrue(compression.temporalStretch());
        assertFalse(compression.recursiveSplit());
        assertFalse(compression.resolutionDowngrade());
        assertTrue(compression.assetReduction());
        assertTrue(compression.audioDrop());
        assertFalse(compression.injectMotionCues());
        assertEquals(3.5, compression.maxSlowdownFactor());
        assertEquals(1.5, compression.maxSpeedupFactor());
        assertEquals(6, compression.maxSegments());
        assertEquals(321, compression.promptBudgetCharacters());
        assertFalse(compression.preserveNegativePrompt());

        assertEquals(List.of("slow pan", "gentle zoom"), options.motionCues());
        assertEquals(List.of("mountain lake"), options.mustKeepPhrases());

        List<MediaReference> references = options.references();
        assertEquals(2, references.size());
        assertEquals(URI.create("file:///tmp/frame.png"), references.get(0).location());
        assertEquals(ReferenceRole.FIRST_FRAME, references.get(0).role());
        assertEquals("image/png", references.get(0).mimeType());
        assertEquals(ReferenceRole.OTHER, references.get(1).role());
        assertEquals("video/mp4", references.get(1).mimeType());

        assertEquals("provider-a", options.preferredProvider().orElseThrow());
        assertEquals("model-b", options.preferredModel().orElseThrow());
        assertEquals(FitMode.CONTAIN, options.fitMode().orElseThrow());
        assertEquals(cn.tolim.cuckoo4j.contract.plan.PlanningPreference.EXACT_FIRST,
                options.preference().orElseThrow());
        assertEquals(cn.tolim.cuckoo4j.ai.ToolOutputDetail.DETAIL, options.detail());

        RequestContext applied = options.applyTo(RequestContext.of("original"));
        assertEquals("EXACT_FIRST",
                applied.attribute(RequestContext.PLANNING_PREFERENCE, ""));
    }

    @Test
    void acceptsCompressionPolicyAlias() {
        CuckooToolOptions options = CuckooToolOptions.parse("""
                {"compressionPolicy": {"maxSegments": 2}}
                """);

        assertEquals(2, options.compressionPolicy().orElseThrow().maxSegments());

        IllegalArgumentException both = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"compression": {"maxSegments": 2}, "compressionPolicy": {"maxSegments": 3}}
                        """));
        assertTrue(both.getMessage().contains("not both"), both.getMessage());
    }

    @Test
    void blankAndEmptyJsonMeanDefaults() {
        for (String json : new String[]{null, "", "   ", "{}"}) {
            CuckooToolOptions options = CuckooToolOptions.parse(json);
            assertTrue(options.budget().isEmpty());
            assertTrue(options.compressionPolicy().isEmpty());
            assertTrue(options.motionCues().isEmpty());
            assertTrue(options.mustKeepPhrases().isEmpty());
            assertTrue(options.references().isEmpty());
            assertTrue(options.preferredProvider().isEmpty());
            assertTrue(options.preferredModel().isEmpty());
            assertTrue(options.fitMode().isEmpty());
            assertTrue(options.preference().isEmpty());
            assertEquals(cn.tolim.cuckoo4j.ai.ToolOutputDetail.SUMMARY, options.detail());
        }
    }

    @Test
    void rejectsMalformedJson() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("{\"budget\":"));
        assertTrue(exception.getMessage().contains("Invalid options JSON"), exception.getMessage());

        IllegalArgumentException array = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("[1, 2]"));
        assertTrue(array.getMessage().contains("must be a JSON object"), array.getMessage());

        IllegalArgumentException trailing = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("{} {}"));
        assertTrue(trailing.getMessage().contains("Invalid options JSON"), trailing.getMessage());
    }

    @Test
    void rejectsUnknownFieldsAtEveryLevel() {
        assertUnknown("{\"bogus\": 1}", "Unknown field 'bogus' in options");
        assertUnknown("{\"compression\": {\"bogus\": true}}",
                "Unknown field 'bogus' in compression");
        assertUnknown("{\"references\": [{\"uri\": \"file:///tmp/a.png\", \"bogus\": 1}]}",
                "Unknown field 'bogus' in references[0]");
        assertUnknown("{\"budget\": {\"maxCost\": 1, \"currency\": \"USD\", \"bogus\": 1}}",
                "Unknown field 'bogus' in budget");
        assertUnknown("{\"preference\": \"turbo\"}", "unknown value 'turbo'");
        assertUnknown("{\"detail\": \"verbose\"}", "detail must be 'summary' or 'detail'");
    }

    @Test
    void rejectsPromptTextBecauseOptionsCarryNoPrompt() {
        assertUnknown("{\"prompt\": \"A generated prompt\"}", "Unknown field 'prompt' in options");
    }

    @Test
    void rejectsInvalidUriAndRole() {
        IllegalArgumentException relative = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"references": [{"uri": "frame.png"}]}
                        """));
        assertTrue(relative.getMessage().contains("absolute URI"), relative.getMessage());

        IllegalArgumentException malformed = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"references": [{"uri": "http://exa mple.test/a.png"}]}
                        """));
        assertTrue(malformed.getMessage().contains("not a valid URI"), malformed.getMessage());

        IllegalArgumentException role = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"references": [{"uri": "file:///tmp/a.png", "role": "hero"}]}
                        """));
        assertTrue(role.getMessage().contains("unknown value 'hero'"), role.getMessage());
        assertTrue(role.getMessage().contains("FIRST_FRAME"), role.getMessage());

        IllegalArgumentException blankUri = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"references": [{"uri": "   "}]}
                        """));
        assertTrue(blankUri.getMessage().contains("must not be blank"), blankUri.getMessage());
    }

    @Test
    void rejectsInvalidCosts() {
        IllegalArgumentException negative = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"budget": {"maxCost": -1, "currency": "USD"}}
                        """));
        assertTrue(negative.getMessage().contains("must not be negative"), negative.getMessage());

        IllegalArgumentException notDecimal = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"budget": {"maxCost": "cheap", "currency": "USD"}}
                        """));
        assertTrue(notDecimal.getMessage().contains("must be a decimal"), notDecimal.getMessage());

        IllegalArgumentException missingCurrency = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"budget": {"maxCost": 1}}
                        """));
        assertTrue(missingCurrency.getMessage().contains("currency is required"),
                missingCurrency.getMessage());

        IllegalArgumentException missingCost = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"budget": {"currency": "USD"}}
                        """));
        assertTrue(missingCost.getMessage().contains("maxCost is required"),
                missingCost.getMessage());
    }

    @Test
    void rejectsInvalidCompressionValues() {
        IllegalArgumentException segments = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"compression": {"maxSegments": 0}}
                        """));
        assertTrue(segments.getMessage().contains("maxSegments must be >= 1"),
                segments.getMessage());

        IllegalArgumentException slowdown = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"compression": {"maxSlowdownFactor": 0.5}}
                        """));
        assertTrue(slowdown.getMessage().contains("maxSlowdownFactor must be >= 1.0"),
                slowdown.getMessage());

        IllegalArgumentException notBoolean = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"compression": {"enabled": "yes"}}
                        """));
        assertTrue(notBoolean.getMessage().contains("must be true or false"),
                notBoolean.getMessage());
    }

    @Test
    void rejectsInvalidFitMode() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse("""
                        {"fitMode": "stretch"}
                        """));
        assertTrue(exception.getMessage().contains("fitMode"), exception.getMessage());
        assertTrue(exception.getMessage().contains("COVER"), exception.getMessage());
    }

    @Test
    void appliesOptionsWithoutChangingPromptText() {
        String frame = "file:///tmp/frame.png";
        CuckooToolOptions options = CuckooToolOptions.parse("""
                {
                  "budget": {"maxCost": 5, "currency": "USD"},
                  "compression": {"maxSegments": 2},
                  "motionCues": ["slow pan"],
                  "mustKeepPhrases": ["lake"],
                  "references": [{"uri": "%s", "role": "REFERENCE_IMAGE"}],
                  "preferredProvider": "provider-a",
                  "preferredModel": "model-b",
                  "fitMode": "cover"
                }
                """.formatted(frame));

        RequestContext base = RequestContext.of("A calm mountain lake", "no text overlays");
        RequestContext context = options.applyTo(base);

        assertEquals("A calm mountain lake", context.prompt());
        assertEquals("no text overlays", context.negativePrompt());
        assertEquals(1, context.references().size());
        assertEquals(URI.create(frame), context.references().getFirst().location());
        assertEquals(List.of("slow pan"), context.motionCues());
        assertEquals(List.of("lake"), context.mustKeepPhrases());
        assertEquals(0, context.budget().maxAmount().orElseThrow()
                .compareTo(new BigDecimal("5")));
        assertEquals(2, context.compressionPolicy().maxSegments());
        assertEquals("provider-a", context.attribute(RequestContext.PREFERRED_PROVIDER, ""));
        assertEquals("model-b", context.attribute(RequestContext.PREFERRED_MODEL, ""));
        assertEquals("cover", context.attribute(RequestContext.FIT_MODE, ""));
    }

    private static void assertUnknown(String json, String message) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> CuckooToolOptions.parse(json));
        assertTrue(exception.getMessage().contains(message), exception.getMessage());
    }
}
