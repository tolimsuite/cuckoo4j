package cn.tolim.cuckoo4j.contract.plan;

import java.util.List;
import java.util.Objects;

/**
 * All findings produced by capability matching for one model and one intent.
 */
public record ConstraintReport(List<ConstraintFinding> findings) {

    public ConstraintReport {
        Objects.requireNonNull(findings, "findings");
        findings = List.copyOf(findings);
    }

    public static ConstraintReport exact() {
        return new ConstraintReport(List.of());
    }

    public ConstraintState overall() {
        if (findings.stream().anyMatch(f -> f.state() == ConstraintState.UNSUPPORTED)) {
            return ConstraintState.UNSUPPORTED;
        }
        if (findings.stream().anyMatch(f -> f.state() == ConstraintState.ADJUSTABLE)) {
            return ConstraintState.ADJUSTABLE;
        }
        return ConstraintState.EXACT;
    }

    public boolean supported() {
        return overall() != ConstraintState.UNSUPPORTED;
    }

    public List<ConstraintFinding> findings(ConstraintState state) {
        return findings.stream().filter(f -> f.state() == state).toList();
    }

    public List<String> messages(ConstraintState state) {
        return findings(state).stream().map(ConstraintFinding::message).toList();
    }

    public List<String> problems() {
        return findings.stream()
                .filter(f -> f.state() == ConstraintState.UNSUPPORTED)
                .map(f -> f.kind() + ": " + f.message())
                .toList();
    }
}