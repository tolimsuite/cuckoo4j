package cn.tolim.cuckoo4j.core.prompt;

import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressionRequest;
import cn.tolim.cuckoo4j.contract.pipeline.PromptCompressor;
import cn.tolim.cuckoo4j.contract.plan.PromptPlan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic, budget-driven prompt compressor.
 *
 * <p>It preserves must-keep phrases and the opening clause, then keeps remaining clauses in their
 * original order while the character budget allows. No semantic prompt engineering vocabulary is
 * built in; developers needing ranking or rewriting can provide their own
 * {@link PromptCompressor}. Motion guidance is never invented: when temporal compression is active,
 * only cues explicitly supplied by the developer in {@link PromptCompressionRequest#motionCues()}
 * may be appended.</p>
 */
public final class HeuristicPromptCompressor implements PromptCompressor {

    private static final Pattern CLAUSE_BOUNDARY =
            Pattern.compile("(?<=[。！？；.!?;，,、\\n])");

    @Override
    public PromptPlan compress(PromptCompressionRequest request) {
        String original = normalize(request.prompt());
        String negative = request.preserveNegativePrompt() ? normalize(request.negativePrompt()) : "";
        List<String> cuesToInject = request.injectMotionCues() && request.temporalCompression()
                ? missingCues(original, request.motionCues())
                : List.of();

        if (original.isEmpty()) {
            String output = String.join(", ", cuesToInject);
            return new PromptPlan(original, output, negative, 1.0, cuesToInject, false,
                    original.length(), output.length());
        }

        int budget = request.budgetCharacters();
        String cueSuffix = cuesToInject.isEmpty() ? "" : String.join(", ", cuesToInject);
        int cueLength = cueSuffix.isEmpty() ? 0 : cueSuffix.length() + 2;

        if (budget == 0) {
            String output = cueSuffix.isEmpty() ? original : original + ", " + cueSuffix;
            return new PromptPlan(original, output, negative, ratio(original, output),
                    cuesToInject, false, original.length(), output.length());
        }

        if (original.length() + cueLength <= budget) {
            String output = cueSuffix.isEmpty() ? original : original + ", " + cueSuffix;
            return new PromptPlan(original, output, negative, ratio(original, output),
                    cuesToInject, false, original.length(), output.length());
        }

        int contentBudget = Math.max(1, budget - cueLength);
        List<Clause> clauses = clauses(original, request.mustKeepPhrases());
        boolean overBudget = clauses.stream().anyMatch(Clause::mandatory)
                && clauses.stream().filter(Clause::mandatory)
                .mapToInt(clause -> clause.text().length()).sum() > contentBudget;

        List<Clause> selected = select(clauses, contentBudget, overBudget);
        String compressed = join(selected);
        if (compressed.isBlank()) {
            compressed = truncate(original, contentBudget);
        }

        String output = compressed;
        List<String> injected = List.of();
        if (!cueSuffix.isEmpty() && output.length() + cueSuffix.length() + 2 <= budget) {
            output = output + ", " + cueSuffix;
            injected = cuesToInject;
        }

        if (!overBudget && output.length() > budget) {
            output = truncate(output, budget);
        }
        boolean truncated = selected.size() < clauses.size() || output.length() < original.length();
        return new PromptPlan(original, output, negative, ratio(original, output),
                injected, truncated, original.length(), output.length());
    }

    private static List<Clause> clauses(String prompt, List<String> mustKeep) {
        String[] parts = CLAUSE_BOUNDARY.split(prompt);
        List<Clause> clauses = new ArrayList<>();
        int index = 0;
        for (String part : parts) {
            String text = part.trim();
            if (text.isEmpty()) {
                continue;
            }
            boolean mandatory = index == 0 || mustKeep.stream().anyMatch(phrase -> contains(text, phrase));
            clauses.add(new Clause(index, text, mandatory));
            index++;
        }
        if (clauses.isEmpty()) {
            clauses.add(new Clause(0, prompt, true));
        }
        return clauses;
    }

    private static List<Clause> select(List<Clause> clauses, int budget, boolean allowOversize) {
        LinkedHashSet<Integer> selectedIndices = new LinkedHashSet<>();
        int used = 0;
        for (Clause clause : clauses) {
            if (clause.mandatory()) {
                if (used + separator(used) + clause.text().length() <= budget || allowOversize) {
                    selectedIndices.add(clause.index());
                    used += separator(used) + clause.text().length();
                } else {
                    int remaining = budget - used - separator(used);
                    if (remaining > 8) {
                        selectedIndices.add(clause.index());
                        used += separator(used) + remaining;
                    }
                }
            }
        }
        List<Clause> remaining = clauses.stream()
                .filter(clause -> !selectedIndices.contains(clause.index()))
                .sorted(Comparator.comparingInt(Clause::index))
                .toList();
        for (Clause clause : remaining) {
            int cost = separator(used) + clause.text().length();
            if (used + cost <= budget) {
                selectedIndices.add(clause.index());
                used += cost;
            }
        }
        if (selectedIndices.isEmpty()) {
            return List.of();
        }
        return selectedIndices.stream()
                .sorted()
                .map(index -> clauses.stream()
                        .filter(clause -> clause.index() == index)
                        .findFirst()
                        .orElseThrow())
                .toList();
    }

    private static String join(List<Clause> clauses) {
        StringBuilder builder = new StringBuilder();
        for (Clause clause : clauses) {
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(clause.text());
        }
        return builder.toString().trim();
    }

    private static boolean contains(String text, String phrase) {
        if (phrase == null || phrase.isBlank()) {
            return false;
        }
        return text.toLowerCase(Locale.ROOT).contains(phrase.toLowerCase(Locale.ROOT));
    }

    private static List<String> missingCues(String prompt, List<String> suppliedCues) {
        if (suppliedCues == null || suppliedCues.isEmpty()) {
            return List.of();
        }
        return suppliedCues.stream()
                .filter(cue -> cue != null && !cue.isBlank())
                .filter(cue -> !contains(prompt, cue))
                .toList();
    }

    private static String truncate(String text, int budget) {
        if (budget <= 0) {
            return "";
        }
        if (text.length() <= budget) {
            return text;
        }
        String candidate = text.substring(0, budget);
        int lastSpace = Math.max(candidate.lastIndexOf(' '), candidate.lastIndexOf('，'));
        if (lastSpace > budget / 2) {
            return candidate.substring(0, lastSpace).trim();
        }
        return candidate.trim();
    }

    private static int separator(int used) {
        return used == 0 ? 0 : 1;
    }

    private static double ratio(String original, String compressed) {
        if (original.isEmpty()) {
            return 1.0;
        }
        return (double) compressed.length() / original.length();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private record Clause(int index, String text, boolean mandatory) {
    }
}