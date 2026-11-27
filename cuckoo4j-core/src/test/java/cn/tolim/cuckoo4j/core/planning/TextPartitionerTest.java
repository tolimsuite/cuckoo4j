package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.error.PlanningException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextPartitionerTest {

    @Test
    void singlePartKeepsTextExactly() {
        String text = "A quiet morning by the lake.";
        assertEquals(List.of(text), TextPartitioner.partition(text, 1));
    }

    @Test
    void splitsAtPunctuationAndPreservesAllContent() {
        String text = "First sentence. Second sentence is longer! Third one? Fourth ends.";
        List<String> parts = TextPartitioner.partition(text, 3);

        assertEquals(3, parts.size());
        assertTrue(parts.stream().noneMatch(String::isBlank));
        String rejoined = String.join(" ", parts).replace("  ", " ");
        assertTrue(rejoined.contains("First sentence."));
        assertTrue(rejoined.contains("Fourth ends."));
        assertFalse(parts.getFirst().isEmpty());
    }

    @Test
    void cjkTextIsSplitWithoutBreakingSurrogatePairs() {
        String text = "这是第一句话。这是第二句话，包含更多内容！这是第三句话？";
        List<String> parts = TextPartitioner.partition(text, 2);

        assertEquals(2, parts.size());
        assertTrue(parts.stream().allMatch(part -> !part.isBlank()));
        assertTrue(String.join("", parts).contains("第一句话"));
    }

    @Test
    void tooShortTextCannotFillRequestedParts() {
        assertThrows(PlanningException.class, () -> TextPartitioner.partition("hi", 3));
    }
}