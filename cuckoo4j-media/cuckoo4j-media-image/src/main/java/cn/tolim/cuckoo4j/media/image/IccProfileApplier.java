package cn.tolim.cuckoo4j.media.image;

import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.media.MediaFiles;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.awt.image.ColorConvertOp;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Applies an ICC profile loaded from a local file to a decoded image.
 *
 * <p>The source is interpreted as sRGB, converted to the target profile with a
 * {@link ColorConvertOp}, and alpha is copied across unchanged where the source has an alpha
 * channel. The requested rendering intent is written into the profile header before the color
 * space is created, which is the only intent control the JDK color-management API exposes. The
 * profile is not embedded in the written output; callers that need embedded color metadata
 * should write a format/backend that supports it.</p>
 */
final class IccProfileApplier {

    private IccProfileApplier() {
    }

    /**
     * @param image           decoded source image
     * @param profileUri      local {@code file:} URI of an ICC profile
     * @param renderingIntent ICC rendering intent in {@code 0..3}
     * @return the converted image, retaining alpha when the source has it
     */
    static BufferedImage apply(BufferedImage image, URI profileUri, int renderingIntent) {
        Objects.requireNonNull(image, "image");
        // ICC header rendering intents are numbered 0..3 (0 = perceptual, 3 = absolute).
        if (renderingIntent < 0 || renderingIntent > 3) {
            throw new MediaProcessingException(
                    "Unsupported ICC rendering intent " + renderingIntent
                            + "; expected 0 (perceptual), 1 (relative colorimetric), "
                            + "2 (saturation) or 3 (absolute colorimetric)");
        }
        Path profilePath = MediaFiles.requireLocalFile(profileUri);
        ICC_Profile profile = loadProfile(profilePath, renderingIntent);
        ColorSpace destinationSpace;
        try {
            destinationSpace = new ICC_ColorSpace(profile);
        } catch (RuntimeException exception) {
            throw new MediaProcessingException("Invalid ICC profile " + profilePath, exception);
        }
        if (destinationSpace.getNumComponents() != 3) {
            throw new MediaProcessingException(
                    "ICC profile " + profilePath + " has "
                            + destinationSpace.getNumComponents()
                            + " components; an RGB (3-channel) profile is required");
        }
        BufferedImage converted;
        try {
            ColorConvertOp operation = new ColorConvertOp(
                    ColorSpace.getInstance(ColorSpace.CS_sRGB), destinationSpace, null);
            // Convert an opaque RGB copy so that premultiplied alpha cannot influence the color
            // transform; alpha is reattached below.
            converted = operation.filter(rgbCopy(image), null);
        } catch (RuntimeException exception) {
            throw new MediaProcessingException(
                    "Cannot convert image using ICC profile " + profilePath, exception);
        }
        if (converted == null) {
            throw new MediaProcessingException(
                    "Color conversion with ICC profile " + profilePath + " produced no image");
        }
        return image.getColorModel().hasAlpha() ? mergeAlpha(image, converted) : converted;
    }

    private static ICC_Profile loadProfile(Path path, int renderingIntent) {
        ICC_Profile profile;
        try (InputStream input = Files.newInputStream(path)) {
            profile = ICC_Profile.getInstance(input);
        } catch (IOException | RuntimeException exception) {
            throw new MediaProcessingException("Cannot read ICC profile " + path, exception);
        }
        byte[] data = profile.getData();
        if (data.length < 128) {
            throw new MediaProcessingException("Invalid ICC profile " + path + ": header too short");
        }
        // ICC header bytes 64..67 hold the big-endian rendering intent.
        data[64] = 0;
        data[65] = 0;
        data[66] = 0;
        data[67] = (byte) renderingIntent;
        try {
            return ICC_Profile.getInstance(data);
        } catch (RuntimeException exception) {
            throw new MediaProcessingException("Invalid ICC profile " + path, exception);
        }
    }

    private static BufferedImage rgbCopy(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                row[x] &= 0xFFFFFF;
            }
            rgb.setRGB(0, y, width, 1, row, 0, width);
        }
        return rgb;
    }

    private static BufferedImage mergeAlpha(BufferedImage source, BufferedImage converted) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage merged = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] alphaRow = new int[width];
        int[] colorRow = new int[width];
        for (int y = 0; y < height; y++) {
            source.getRGB(0, y, width, 1, alphaRow, 0, width);
            converted.getRGB(0, y, width, 1, colorRow, 0, width);
            for (int x = 0; x < width; x++) {
                colorRow[x] = (alphaRow[x] & 0xFF000000) | (colorRow[x] & 0xFFFFFF);
            }
            merged.setRGB(0, y, width, 1, colorRow, 0, width);
        }
        return merged;
    }
}