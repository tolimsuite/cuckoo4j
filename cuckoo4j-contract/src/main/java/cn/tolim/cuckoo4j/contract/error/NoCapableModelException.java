package cn.tolim.cuckoo4j.contract.error;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.List;

/**
 * Raised when no registered model can satisfy a request under its compression policy.
 */
public class NoCapableModelException extends PlanningException {

    private final Modality modality;
    private final List<String> findings;

    public NoCapableModelException(Modality modality, List<String> findings) {
        super("No capable " + modality + " model: " + String.join("; ", findings));
        this.modality = modality;
        this.findings = List.copyOf(findings);
    }

    public Modality modality() {
        return modality;
    }

    public List<String> findings() {
        return findings;
    }
}