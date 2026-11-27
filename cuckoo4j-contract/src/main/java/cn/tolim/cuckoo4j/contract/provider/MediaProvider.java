package cn.tolim.cuckoo4j.contract.provider;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;

import java.util.List;

/**
 * Base provider SPI.
 */
public interface MediaProvider {

    String providerId();

    String displayName();

    List<ModelCapabilities> capabilities();

    default boolean supports(Modality modality) {
        return capabilities().stream().anyMatch(model -> model.supports(modality));
    }
}