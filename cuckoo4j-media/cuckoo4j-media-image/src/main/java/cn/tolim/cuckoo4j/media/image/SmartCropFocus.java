package cn.tolim.cuckoo4j.media.image;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;

/**
 * Developer-supplied focus strategy for {@code SmartCrop}.
 *
 * <p>Applications can plug a face detector, subject segmentation model, saliency service or any
 * other crop window selector. The returned rectangle must lie inside the image bounds.</p>
 */
@FunctionalInterface
public interface SmartCropFocus {

    /**
     * @param image       source image
     * @param cropWidth   required crop width in pixels
     * @param cropHeight  required crop height in pixels
     * @return an in-bounds crop window
     */
    Rectangle select(BufferedImage image, int cropWidth, int cropHeight);
}
