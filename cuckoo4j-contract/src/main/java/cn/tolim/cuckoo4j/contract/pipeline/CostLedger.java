package cn.tolim.cuckoo4j.contract.pipeline;

/**
 * Records estimated and actual request costs for audit and reporting.
 */
public interface CostLedger {

    void record(CostEntry entry);

    CostReport report();
}