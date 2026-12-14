package cn.tolim.cuckoo4j.langchain4j;

import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.contract.pipeline.PipelineResult;
import cn.tolim.cuckoo4j.contract.plan.GenerationPlan;
import cn.tolim.cuckoo4j.contract.plan.PlanningAssessment;

import java.util.List;

/**
 * LangChain4j-facing compatibility facade for the shared cuckoo4j JSON views.
 *
 * @see cn.tolim.cuckoo4j.ai.CuckooJson
 */
public final class CuckooJson {

    private CuckooJson() {
    }

    public static String toJson(GenerationPlan plan) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(plan);
    }

    public static String toJson(
            GenerationPlan plan, cn.tolim.cuckoo4j.ai.ToolOutputDetail detail) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(plan, detail);
    }

    public static String toJson(PlanningAssessment assessment) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(assessment);
    }

    public static String toJson(
            PlanningAssessment assessment, cn.tolim.cuckoo4j.ai.ToolOutputDetail detail) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(assessment, detail);
    }

    public static String toJson(PipelineResult result) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(result);
    }

    public static String toJson(
            PipelineResult result, cn.tolim.cuckoo4j.ai.ToolOutputDetail detail) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(result, detail);
    }

    public static String toJson(CostReport report) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(report);
    }

    public static String toJson(CapabilityRegistry registry) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.toJson(registry);
    }

    public static String approvalRequired(String tool, GenerationPlan plan, String reason) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.approvalRequired(tool, plan, reason);
    }

    public static String error(String tool, String code, String message) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.error(tool, code, message);
    }

    public static String error(String tool, String code, String message, List<String> details) {
        return cn.tolim.cuckoo4j.ai.CuckooJson.error(tool, code, message, details);
    }
}
