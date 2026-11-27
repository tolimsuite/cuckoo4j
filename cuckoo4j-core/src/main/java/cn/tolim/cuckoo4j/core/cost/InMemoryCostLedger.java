package cn.tolim.cuckoo4j.core.cost;

import cn.tolim.cuckoo4j.contract.pipeline.CostEntry;
import cn.tolim.cuckoo4j.contract.pipeline.CostLedger;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe in-memory cost ledger.
 */
public final class InMemoryCostLedger implements CostLedger {

    private final CopyOnWriteArrayList<CostEntry> entries = new CopyOnWriteArrayList<>();

    @Override
    public void record(CostEntry entry) {
        entries.add(Objects.requireNonNull(entry, "entry"));
    }

    @Override
    public CostReport report() {
        List<CostEntry> snapshot = List.copyOf(entries);
        return CostReport.of(snapshot);
    }

    /**
     * @return an immutable snapshot of ledger entries, useful for exports
     */
    public List<CostEntry> entries() {
        return List.copyOf(entries);
    }
}