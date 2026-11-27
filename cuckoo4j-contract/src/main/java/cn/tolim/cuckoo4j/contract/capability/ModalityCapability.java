package cn.tolim.cuckoo4j.contract.capability;

import cn.tolim.cuckoo4j.contract.Modality;

/**
 * Sealed root of modality-specific capability descriptions.
 */
public sealed interface ModalityCapability
        permits VideoCapability, AudioCapability, ImageCapability, VectorCapability {

    Modality modality();
}