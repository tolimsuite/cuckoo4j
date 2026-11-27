package cn.tolim.cuckoo4j.contract.capability;

/**
 * Vector distance metrics supported by an embedding model.
 */
public enum DistanceMetric {
    COSINE,
    EUCLIDEAN,
    DOT_PRODUCT,
    MANHATTAN
}