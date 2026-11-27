package cn.tolim.cuckoo4j.contract.intent;

import cn.tolim.cuckoo4j.contract.Modality;

import java.util.Objects;

/**
 * An image generation or image-edit intent.
 */
public record ImageIntent(RequestContext context, ImageFormat format) implements MediaIntent {

    public ImageIntent {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(format, "format");
        if (context.prompt().isBlank()) {
            throw new IllegalArgumentException("Image intent requires a non-blank prompt");
        }
    }

    public static ImageIntent of(String prompt, ImageFormat format) {
        return new ImageIntent(RequestContext.of(prompt), format);
    }

    @Override
    public Modality modality() {
        return Modality.IMAGE;
    }

    public ImageIntent withContext(RequestContext newContext) {
        return new ImageIntent(newContext, format);
    }
}