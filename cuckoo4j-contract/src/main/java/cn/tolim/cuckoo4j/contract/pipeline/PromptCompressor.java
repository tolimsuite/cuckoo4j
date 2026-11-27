package cn.tolim.cuckoo4j.contract.pipeline;

import cn.tolim.cuckoo4j.contract.plan.PromptPlan;

/**
 * Pluggable deterministic prompt compressor.
 */
public interface PromptCompressor {

    PromptPlan compress(PromptCompressionRequest request);
}