package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.List;
import java.util.Optional;

/**
 * Read-only capability index used by the planner.
 */
public interface CapabilityRegistry {

    List<ModelCapabilities> all();

    Optional<ModelCapabilities> find(String providerId, String modelId);

    List<ModelCapabilities> byModality(Modality modality);
}