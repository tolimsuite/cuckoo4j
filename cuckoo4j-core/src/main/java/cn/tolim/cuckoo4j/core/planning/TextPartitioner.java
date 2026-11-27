package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.error.PlanningException;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits text into roughly equal, non-empty chunks at punctuation or whitespace when possible.
 * Used for speech segments that exceed a model's per-request character limit.
 */
public final class TextPartitioner {

    private TextPartitioner() {
    }

    public static List<String> partition(String text, int parts) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        if (parts < 1) {
            throw new IllegalArgumentException("parts must be positive");
        }
        if (parts == 1) {
            return List.of(text);
        }
        if (text.length() < parts) {
            throw new PlanningException("Text is too short to split into " + parts + " non-empty segments");
        }
        int length = text.length();
        int[] cuts = new int[parts + 1];
        cuts[0] = 0;
        cuts[parts] = length;
        for (int index = 1; index < parts; index++) {
            int target = (int) Math.round(index * (double) length / parts);
            int min = cuts[index - 1] + 1;
            int max = length - (parts - index);
            target = Math.clamp(target, min, max);
            int adjusted = nearestBoundary(text, target, min, max,
                    Math.max(1, length / (parts * 8)));
            cuts[index] = Math.clamp(adjusted, min, max);
        }
        List<String> result = new ArrayList<>(parts);
        for (int index = 0; index < parts; index++) {
            String chunk = text.substring(cuts[index], cuts[index + 1]).trim();
            if (chunk.isEmpty()) {
                throw new PlanningException("Text partition produced an empty segment");
            }
            result.add(chunk);
        }
        return List.copyOf(result);
    }

    private static int nearestBoundary(String text, int target, int min, int max, int window) {
        int searchStart = Math.max(min, target - window);
        int searchEnd = Math.min(max, target + window);
        for (int distance = 0; distance <= window; distance++) {
            int backward = target - distance;
            if (backward >= searchStart && isBoundary(text, backward)) {
                return safeCodePointCut(text, backward);
            }
            int forward = target + distance;
            if (forward <= searchEnd && isBoundary(text, forward)) {
                return safeCodePointCut(text, forward);
            }
        }
        return safeCodePointCut(text, target);
    }

    private static boolean isBoundary(String text, int index) {
        if (index <= 0 || index >= text.length()) {
            return true;
        }
        char previous = text.charAt(index - 1);
        return Character.isWhitespace(previous)
                || "。！？；，、.!?;,".indexOf(previous) >= 0;
    }

    private static int safeCodePointCut(String text, int index) {
        if (index > 0 && index < text.length()
                && Character.isLowSurrogate(text.charAt(index))
                && Character.isHighSurrogate(text.charAt(index - 1))) {
            return index - 1;
        }
        return index;
    }
}