package cn.tolim.cuckoo4j.spring;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.CapabilityRegistry;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.pipeline.CostLedger;
import cn.tolim.cuckoo4j.contract.pipeline.CostReport;
import cn.tolim.cuckoo4j.core.pipeline.PipelineExecutionTracker;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only actuator endpoint exposing planning capabilities, cost totals and active executions.
 *
 * <p>Enable the HTTP endpoint with
 * {@code management.endpoints.web.exposure.include=cuckoo4j}. It contains no prompts, credentials
 * or provider payloads.</p>
 */
@Endpoint(id = "cuckoo4j")
public class Cuckoo4jEndpoint {

    private final CapabilityRegistry capabilities;
    private final CostLedger costLedger;
    private final PipelineExecutionTracker executionTracker;

    public Cuckoo4jEndpoint(
            CapabilityRegistry capabilities,
            CostLedger costLedger,
            PipelineExecutionTracker executionTracker) {
        this.capabilities = capabilities;
        this.costLedger = costLedger;
        this.executionTracker = executionTracker;
    }

    @ReadOperation
    public Map<String, Object> report() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("capabilities", capabilityViews());
        root.put("cost", costViews());
        root.put("activeTasks", activeTaskViews());
        return root;
    }

    private List<Map<String, Object>> capabilityViews() {
        return capabilities.all().stream().map(model -> {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("provider", model.providerId());
            view.put("model", model.modelId());
            view.put("displayName", model.displayName());
            view.put("modalities", model.capabilities().keySet().stream()
                    .map(Modality::name).sorted().toList());
            return view;
        }).toList();
    }

    private Map<String, Object> costViews() {
        CostReport report = costLedger.report();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("entries", report.entries());
        view.put("totals", report.totals().entrySet().stream().map(entry -> {
            Map<String, Object> total = new LinkedHashMap<>();
            total.put("currency", entry.getValue().currency());
            total.put("baseline", entry.getValue().baseline());
            total.put("actual", entry.getValue().actual());
            total.put("savings", entry.getValue().savings());
            return total;
        }).toList());
        return view;
    }

    private List<Map<String, Object>> activeTaskViews() {
        return executionTracker.active().stream().map(active -> {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("executionId", active.executionId());
            view.put("planId", active.planId());
            view.put("provider", active.providerId());
            view.put("model", active.modelId());
            view.put("modality", active.modality().name());
            view.put("startedAt", active.startedAt().toString());
            return view;
        }).toList();
    }
}
