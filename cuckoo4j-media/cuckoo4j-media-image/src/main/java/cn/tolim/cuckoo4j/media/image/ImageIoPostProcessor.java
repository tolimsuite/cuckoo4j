package cn.tolim.cuckoo4j.media.image;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.media.ImagePostProcessor;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import cn.tolim.cuckoo4j.media.MediaFiles;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;

/**
 * Image post-processor backed by the JDK {@link ImageIO} and Java 2D.
 *
 * <p>Supported operations are {@link PostProcessOperation.ResizeImage},
 * {@link PostProcessOperation.CropImage}, {@link PostProcessOperation.PadImage},
 * {@link PostProcessOperation.AutoOrient}, {@link PostProcessOperation.ApplyIccProfile} and
 * {@link PostProcessOperation.SmartCrop}. They are applied strictly in list order, so a crop
 * followed by a resize differs from a resize followed by a crop. Operations belonging to video
 * or audio are rejected with {@link MediaProcessingException}.</p>
 *
 * <p>{@code AutoOrient} reads the JPEG EXIF orientation tag from the source; other container
 * formats are left untouched. {@code ApplyIccProfile} reads a local ICC profile file and treats
 * the source image as sRGB. {@code SmartCrop} supports the {@code center} and {@code entropy}
 * focus strategies and always emits the exact requested target resolution.</p>
 *
 * <p>The output format is derived from the target file extension: {@code png}, {@code jpg} or
 * {@code jpeg}, and {@code webp} when an ImageIO WebP writer is installed. JPEG output is
 * flattened onto white because the JPEG writer cannot encode transparency.</p>
 */
public final class ImageIoPostProcessor implements ImagePostProcessor {

    private static final int MAX_ENERGY_GRID_SIDE = 64;

    private final Map<String, SmartCropFocus> customFocusStrategies;

    /**
     * Creates a processor with the built-in {@code center} and {@code entropy} focus strategies.
     */
    public ImageIoPostProcessor() {
        this(Map.of());
    }

    /**
     * Creates a processor with developer-supplied SmartCrop focus strategies. Custom names augment
     * the built-in {@code center} and {@code entropy} names.
     *
     * @param customFocusStrategies additional focus name to strategy mappings
     */
    public ImageIoPostProcessor(Map<String, SmartCropFocus> customFocusStrategies) {
        Objects.requireNonNull(customFocusStrategies, "customFocusStrategies");
        this.customFocusStrategies = Map.copyOf(customFocusStrategies);
    }

    /**
     * Decodes the source image, applies the operations in order, writes the result to the target
     * and returns an artifact describing the written file.
     *
     * @param source     a local {@code file:} URI pointing to a readable image
     * @param target     destination path; parent directories are created when missing
     * @param operations operations to apply in list order
     * @return an image artifact for the target file
     * @throws MediaProcessingException when the source cannot be read, an operation is not owned
     *                                  by image processing, a color is invalid, the target format
     *                                  is unsupported or writing fails
     */
    @Override
    public MediaArtifact process(URI source, Path target, List<PostProcessOperation> operations) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(operations, "operations");
        Path sourcePath = MediaFiles.requireLocalFile(source);
        BufferedImage image = decode(sourcePath);
        boolean autoOrientPending = true;
        for (PostProcessOperation operation : operations) {
            if (operation instanceof PostProcessOperation.AutoOrient) {
                // EXIF orientation describes the original source pixels. Applying it more than
                // once would undo the normalization, so only the first occurrence transforms.
                if (autoOrientPending) {
                    autoOrientPending = false;
                    image = JpegExifOrientation.apply(image, JpegExifOrientation.read(sourcePath));
                }
                continue;
            }
            image = apply(image, operation);
        }
        MediaFiles.ensureParent(target);
        write(image, target);
        return MediaFiles.image(target);
    }

    private static BufferedImage decode(Path source) {
        try {
            BufferedImage image = ImageIO.read(source.toFile());
            if (image == null) {
                throw new MediaProcessingException("No ImageIO reader could decode image " + source);
            }
            return image;
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot read image " + source, exception);
        }
    }

    private BufferedImage apply(BufferedImage image, PostProcessOperation operation) {
        if (operation == null) {
            throw new MediaProcessingException("Post-process operation must not be null");
        }
        return switch (operation) {
            case PostProcessOperation.ResizeImage resize -> resize(image, resize.width(), resize.height());
            case PostProcessOperation.CropImage crop -> crop(image, crop.aspectRatio());
            case PostProcessOperation.PadImage pad -> pad(image, pad.aspectRatio(), pad.color());
            case PostProcessOperation.ApplyIccProfile icc ->
                    IccProfileApplier.apply(image, icc.profile(), icc.renderingIntent());
            case PostProcessOperation.SmartCrop smartCrop -> smartCrop(
                    image, smartCrop.aspectRatio(), smartCrop.targetResolution(), smartCrop.focus());
            default -> throw new MediaProcessingException(
                    "Unsupported image post-processing operation: " + operation);
        };
    }

    /**
     * Scales the image with bicubic interpolation. Large reductions are performed in halving
     * steps first so that bicubic sampling does not skip source pixels.
     */
    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage current = source;
        int currentWidth = current.getWidth();
        int currentHeight = current.getHeight();
        while (currentWidth / 2 >= width && currentHeight / 2 >= height) {
            currentWidth = Math.max(width, currentWidth / 2);
            currentHeight = Math.max(height, currentHeight / 2);
            current = scaleOnce(current, currentWidth, currentHeight);
        }
        if (currentWidth == width && currentHeight == height) {
            return current;
        }
        return scaleOnce(current, width, height);
    }

    private static BufferedImage scaleOnce(BufferedImage source, int width, int height) {
        BufferedImage result = new BufferedImage(width, height, outputType(source));
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(
                    RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    /**
     * Crops the largest centered region of the current image that matches the requested aspect
     * ratio.
     */
    private static BufferedImage crop(BufferedImage image, AspectRatio aspectRatio) {
        CropDimensions dimensions = cropDimensions(image, aspectRatio);
        int x = (image.getWidth() - dimensions.width()) / 2;
        int y = (image.getHeight() - dimensions.height()) / 2;
        return copyRegion(image, x, y, dimensions.width(), dimensions.height());
    }

    /**
     * Computes the largest window inside the image that matches the requested aspect ratio.
     */
    private static CropDimensions cropDimensions(BufferedImage image, AspectRatio aspectRatio) {
        int width = image.getWidth();
        int height = image.getHeight();
        double ratio = aspectRatio.ratio();
        int cropWidth;
        int cropHeight;
        if ((double) width / height > ratio) {
            cropHeight = height;
            cropWidth = (int) Math.round(height * ratio);
        } else {
            cropWidth = width;
            cropHeight = (int) Math.round(width / ratio);
        }
        return new CropDimensions(
                Math.max(1, Math.min(cropWidth, width)),
                Math.max(1, Math.min(cropHeight, height)));
    }

    /**
     * Crops an image to the requested aspect ratio using a focus strategy.
     *
     * <p>{@code center} keeps the central window. {@code entropy} computes a coarse edge-energy
     * grid, slides the largest aspect-ratio window over it and keeps the window with the highest
     * total energy (ties favor the window nearest the center). The focused crop is then scaled
     * to the exact target resolution; a target aspect that differs from {@code aspectRatio}
     * therefore stretches the result.</p>
     */
    private BufferedImage smartCrop(
            BufferedImage image,
            AspectRatio aspectRatio,
            Resolution targetResolution,
            String focus) {
        CropDimensions dimensions = cropDimensions(image, aspectRatio);
        String normalized = focus == null ? "center" : focus.trim().toLowerCase(Locale.ROOT);
        BufferedImage cropped = switch (normalized) {
            case "center" -> centerCrop(image, dimensions);
            case "entropy" -> entropyCrop(image, dimensions);
            default -> {
                SmartCropFocus strategy = customFocusStrategies.get(normalized);
                if (strategy == null) {
                    throw new MediaProcessingException(
                            "Unsupported SmartCrop focus '" + focus + "'; supported focus values are "
                                    + "center, entropy and developer-registered strategies");
                }
                Rectangle window = strategy.select(
                        image, dimensions.width(), dimensions.height());
                if (window == null || window.width <= 0 || window.height <= 0
                        || window.x < 0 || window.y < 0
                        || window.x + window.width > image.getWidth()
                        || window.y + window.height > image.getHeight()) {
                    throw new MediaProcessingException(
                            "SmartCrop focus '" + focus + "' returned an invalid window: " + window);
                }
                yield copyRegion(image, window.x, window.y, window.width, window.height);
            }
        };
        return resize(cropped, targetResolution.width(), targetResolution.height());
    }

    private static BufferedImage centerCrop(BufferedImage image, CropDimensions dimensions) {
        int x = (image.getWidth() - dimensions.width()) / 2;
        int y = (image.getHeight() - dimensions.height()) / 2;
        return copyRegion(image, x, y, dimensions.width(), dimensions.height());
    }

    /**
     * Chooses the highest-energy window on a coarse edge grid and returns that crop.
     */
    private static BufferedImage entropyCrop(BufferedImage image, CropDimensions dimensions) {
        int width = image.getWidth();
        int height = image.getHeight();
        int maxX = width - dimensions.width();
        int maxY = height - dimensions.height();
        if (maxX == 0 && maxY == 0) {
            return copyRegion(image, 0, 0, dimensions.width(), dimensions.height());
        }
        EnergyGrid grid = energyGrid(image);
        int cellsX = clamp(
                (int) Math.round((double) dimensions.width() / width * grid.width()),
                1, grid.width());
        int cellsY = clamp(
                (int) Math.round((double) dimensions.height() / height * grid.height()),
                1, grid.height());
        int lastX = grid.width() - cellsX;
        int lastY = grid.height() - cellsY;
        double centerX = lastX / 2.0;
        double centerY = lastY / 2.0;
        double bestEnergy = Double.NEGATIVE_INFINITY;
        double bestDistance = Double.POSITIVE_INFINITY;
        int bestX = 0;
        int bestY = 0;
        for (int y = 0; y <= lastY; y++) {
            for (int x = 0; x <= lastX; x++) {
                double energy = grid.sum(x, y, cellsX, cellsY);
                double distance = square(x - centerX) + square(y - centerY);
                if (energy > bestEnergy + 1e-9
                        || (Math.abs(energy - bestEnergy) <= 1e-9 && distance < bestDistance)) {
                    bestEnergy = energy;
                    bestDistance = distance;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        int pixelX = clamp(
                (int) Math.round((double) bestX / grid.width() * width), 0, maxX);
        int pixelY = clamp(
                (int) Math.round((double) bestY / grid.height() * height), 0, maxY);
        return copyRegion(image, pixelX, pixelY, dimensions.width(), dimensions.height());
    }

    /**
     * Builds a {@value #MAX_ENERGY_GRID_SIDE}-cell-maximum grayscale edge-energy grid. Drawing the
     * source into a tiny image lets Java 2D average full-resolution detail cheaply; Sobel
     * gradients on that grid then highlight high-contrast content.
     */
    private static EnergyGrid energyGrid(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        double scale = Math.min(1.0,
                (double) MAX_ENERGY_GRID_SIDE / Math.max(width, height));
        int gridWidth = Math.max(1, (int) Math.round(width * scale));
        int gridHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage gray = new BufferedImage(gridWidth, gridHeight, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = gray.createGraphics();
        try {
            graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(
                    RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(image, 0, 0, gridWidth, gridHeight, null);
        } finally {
            graphics.dispose();
        }
        Raster raster = gray.getRaster();
        int[][] luminance = new int[gridHeight][gridWidth];
        for (int y = 0; y < gridHeight; y++) {
            for (int x = 0; x < gridWidth; x++) {
                luminance[y][x] = raster.getSample(x, y, 0);
            }
        }
        double[][] integral = new double[gridHeight + 1][gridWidth + 1];
        for (int y = 0; y < gridHeight; y++) {
            double rowSum = 0;
            int above = Math.max(0, y - 1);
            int below = Math.min(gridHeight - 1, y + 1);
            for (int x = 0; x < gridWidth; x++) {
                int left = Math.max(0, x - 1);
                int right = Math.min(gridWidth - 1, x + 1);
                double gradientX = sobel(
                        luminance[above][right], luminance[y][right], luminance[below][right],
                        luminance[above][left], luminance[y][left], luminance[below][left]);
                double gradientY = sobel(
                        luminance[below][left], luminance[below][x], luminance[below][right],
                        luminance[above][left], luminance[above][x], luminance[above][right]);
                rowSum += Math.hypot(gradientX, gradientY);
                integral[y + 1][x + 1] = integral[y][x + 1] + rowSum;
            }
        }
        return new EnergyGrid(gridWidth, gridHeight, integral);
    }

    private static double sobel(
            int positiveA, int positiveB, int positiveC,
            int negativeA, int negativeB, int negativeC) {
        return (positiveA + 2.0 * positiveB + positiveC)
                - (negativeA + 2.0 * negativeB + negativeC);
    }

    private static BufferedImage copyRegion(
            BufferedImage image, int x, int y, int width, int height) {
        BufferedImage result = new BufferedImage(width, height, outputType(image));
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.drawImage(image.getSubimage(x, y, width, height), 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }

    private static double square(double value) {
        return value * value;
    }

    private record CropDimensions(int width, int height) {
    }

    /**
     * Summed-area table over edge energies, indexed with a one-cell border for O(1) window sums.
     */
    private record EnergyGrid(int width, int height, double[][] integral) {

        double sum(int x, int y, int windowWidth, int windowHeight) {
            int right = x + windowWidth;
            int bottom = y + windowHeight;
            return integral[bottom][right]
                    - integral[y][right]
                    - integral[bottom][x]
                    + integral[y][x];
        }
    }

    /**
     * Centers the image on a larger canvas matching the requested aspect ratio and fills the
     * border with the requested color.
     */
    private static BufferedImage pad(BufferedImage image, AspectRatio aspectRatio, String colorValue) {
        Color color = parseColor(colorValue);
        int width = image.getWidth();
        int height = image.getHeight();
        double ratio = aspectRatio.ratio();
        int canvasWidth;
        int canvasHeight;
        if ((double) width / height > ratio) {
            canvasWidth = width;
            canvasHeight = Math.max(height, (int) Math.round(width / ratio));
        } else {
            canvasHeight = height;
            canvasWidth = Math.max(width, (int) Math.round(height * ratio));
        }
        BufferedImage result = new BufferedImage(canvasWidth, canvasHeight, outputType(image));
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, canvasWidth, canvasHeight);
            graphics.drawImage(image, (canvasWidth - width) / 2, (canvasHeight - height) / 2, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }

    private static Color parseColor(String value) {
        String normalized = value == null ? "black" : value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "black" -> Color.BLACK;
            case "white" -> Color.WHITE;
            default -> {
                if (normalized.length() == 7 && normalized.charAt(0) == '#') {
                    try {
                        yield new Color(Integer.parseInt(normalized.substring(1), 16));
                    } catch (NumberFormatException ignored) {
                        // Fall through to the shared error below.
                    }
                }
                throw new MediaProcessingException(
                        "Unsupported pad color '" + value + "'; use black, white or #RRGGBB");
            }
        };
    }

    private static int outputType(BufferedImage image) {
        return image.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB;
    }

    private static void write(BufferedImage image, Path target) {
        String extension = MediaFiles.extensionOf(target);
        String format = switch (extension) {
            case "png" -> "png";
            case "jpg", "jpeg" -> "jpeg";
            case "webp" -> "webp";
            default -> throw new MediaProcessingException(
                    "Unsupported image output format '." + extension + "' for " + target);
        };
        if (!ImageIO.getImageWritersByFormatName(format).hasNext()) {
            throw new MediaProcessingException(
                    "No ImageIO writer is available for " + format + " output");
        }
        BufferedImage output = "jpeg".equals(format) ? flatten(image) : image;
        boolean written;
        try {
            written = ImageIO.write(output, format, target.toFile());
        } catch (IOException exception) {
            throw new MediaProcessingException("Cannot write image to " + target, exception);
        }
        if (!written) {
            throw new MediaProcessingException("ImageIO produced no " + format + " writer for " + target);
        }
    }

    /**
     * Composites a possibly transparent image onto an opaque RGB canvas so that the JPEG encoder
     * always receives a color model it can encode.
     */
    private static BufferedImage flatten(BufferedImage image) {
        BufferedImage result = new BufferedImage(
                image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return result;
    }
}