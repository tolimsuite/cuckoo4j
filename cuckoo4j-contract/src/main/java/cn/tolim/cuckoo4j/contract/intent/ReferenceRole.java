package cn.tolim.cuckoo4j.contract.intent;

/**
 * Semantic role of a reference asset in a generation request.
 */
public enum ReferenceRole {
    FIRST_FRAME,
    LAST_FRAME,
    REFERENCE_IMAGE,
    REFERENCE_VIDEO,
    REFERENCE_AUDIO,
    STYLE_REFERENCE,
    MASK,
    DRIVING_AUDIO,
    SOURCE_VIDEO,
    OTHER;

    public boolean isImage() {
        return this == FIRST_FRAME || this == LAST_FRAME
                || this == REFERENCE_IMAGE || this == STYLE_REFERENCE || this == MASK;
    }

    public boolean isVideo() {
        return this == REFERENCE_VIDEO || this == SOURCE_VIDEO;
    }

    public boolean isAudio() {
        return this == REFERENCE_AUDIO || this == DRIVING_AUDIO;
    }
}