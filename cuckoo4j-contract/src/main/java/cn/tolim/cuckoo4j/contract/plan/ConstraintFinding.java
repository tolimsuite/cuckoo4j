package cn.tolim.cuckoo4j.contract.plan;

import java.util.Objects;

/**
 * One diagnosed difference between an intent and a model capability.
 */
public record ConstraintFinding(
        ConstraintKind kind,
        ConstraintState state,
        String message,
        String requested,
        String actual,
        String remediation) {

    public ConstraintFinding {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(state, "state");
        message = message == null ? "" : message;
        requested = requested == null ? "" : requested;
        actual = actual == null ? "" : actual;
        remediation = remediation == null ? "" : remediation;
    }

    public static ConstraintFinding exact(ConstraintKind kind, String message) {
        return new ConstraintFinding(kind, ConstraintState.EXACT, message, "", "", "");
    }

    public static ConstraintFinding adjustable(
            ConstraintKind kind, String message, String requested, String actual, String remediation) {
        return new ConstraintFinding(kind, ConstraintState.ADJUSTABLE, message, requested, actual, remediation);
    }

    public static ConstraintFinding unsupported(
            ConstraintKind kind, String message, String requested, String actual, String remediation) {
        return new ConstraintFinding(kind, ConstraintState.UNSUPPORTED, message, requested, actual, remediation);
    }
}