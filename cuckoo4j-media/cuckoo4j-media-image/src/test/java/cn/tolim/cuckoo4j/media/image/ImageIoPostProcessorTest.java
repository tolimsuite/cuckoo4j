package cn.tolim.cuckoo4j.media.image;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageIoPostProcessorTest {

    private final ImageIoPostProcessor processor = new ImageIoPostProcessor();

    @TempDir
    Path tempDir;

    @Test
    void resizeChangesDimensionsExactly() throws IOException {
        Path source = writePng("source.png", solid(120, 80, BufferedImage.TYPE_INT_RGB, Color.RED));

        Path enlarged = tempDir.resolve("nested/enlarged.png");
        MediaArtifact artifact = processor.process(
                source.toUri(), enlarged,
                List.of(new PostProcessOperation.ResizeImage(300, 200)));

        BufferedImage enlargedImage = ImageIO.read(enlarged.toFile());
        assertNotNull(enlargedImage);
        assertEquals(300, enlargedImage.getWidth());
        assertEquals(200, enlargedImage.getHeight());
        assertEquals(Modality.IMAGE, artifact.modality());
        assertEquals("image/png", artifact.mimeType());
        assertTrue(artifact.sizeBytes() > 0);

        Path reduced = tempDir.resolve("reduced.png");
        processor.process(source.toUri(), reduced,
                List.of(new PostProcessOperation.ResizeImage(30, 20)));
        BufferedImage reducedImage = ImageIO.read(reduced.toFile());
        assertNotNull(reducedImage);
        assertEquals(30, reducedImage.getWidth());
        assertEquals(20, reducedImage.getHeight());
    }

    @Test
    void cropToWidescreenYieldsExpectedCenterCrop() throws IOException {
        BufferedImage sourceImage = new BufferedImage(320, 320, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sourceImage.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, 320, 70);
            graphics.setColor(Color.GREEN);
            graphics.fillRect(0, 70, 320, 180);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(0, 250, 320, 70);
        } finally {
            graphics.dispose();
        }
        Path source = writePng("square.png", sourceImage);

        Path target = tempDir.resolve("cropped.png");
        processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.CropImage(AspectRatio.WIDESCREEN_16_9)));

        BufferedImage cropped = ImageIO.read(target.toFile());
        assertNotNull(cropped);
        assertEquals(320, cropped.getWidth());
        assertEquals(180, cropped.getHeight());
        assertRgb(cropped, 0, 0, Color.GREEN);
        assertRgb(cropped, 319, 0, Color.GREEN);
        assertRgb(cropped, 0, 179, Color.GREEN);
        assertRgb(cropped, 319, 179, Color.GREEN);
    }

    @Test
    void padSquareToWidescreenYieldsBlackBorder() throws IOException {
        Path source = writePng("green.png", solid(100, 100, BufferedImage.TYPE_INT_RGB, Color.GREEN));

        Path target = tempDir.resolve("padded.png");
        processor.process(source.toUri(), target,
                List.of(PostProcessOperation.PadImage.centered(AspectRatio.WIDESCREEN_16_9)));

        BufferedImage padded = ImageIO.read(target.toFile());
        assertNotNull(padded);
        assertEquals(178, padded.getWidth());
        assertEquals(100, padded.getHeight());
        assertRgb(padded, 0, 0, Color.BLACK);
        assertRgb(padded, 177, 99, Color.BLACK);
        assertRgb(padded, 0, 50, Color.BLACK);
        assertRgb(padded, 38, 50, Color.BLACK);
        assertRgb(padded, 39, 50, Color.GREEN);
        assertRgb(padded, 138, 50, Color.GREEN);
        assertRgb(padded, 139, 50, Color.BLACK);
    }

    @Test
    void padUsesRequestedHexColor() throws IOException {
        Path source = writePng("small.png", solid(40, 40, BufferedImage.TYPE_INT_RGB, Color.GREEN));

        Path target = tempDir.resolve("hex-padded.png");
        processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.PadImage(AspectRatio.WIDESCREEN_16_9, "#336699")));

        BufferedImage padded = ImageIO.read(target.toFile());
        assertNotNull(padded);
        assertEquals(71, padded.getWidth());
        assertEquals(40, padded.getHeight());
        assertRgb(padded, 0, 0, new Color(0x336699));
        assertRgb(padded, 70, 39, new Color(0x336699));
        assertRgb(padded, 35, 20, Color.GREEN);
    }

    @Test
    void operationsApplyInListOrder() throws IOException {
        BufferedImage sourceImage = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sourceImage.createGraphics();
        try {
            graphics.setColor(Color.BLUE);
            graphics.fillRect(0, 0, 200, 200);
            graphics.setColor(Color.RED);
            graphics.fillRect(200, 0, 200, 200);
        } finally {
            graphics.dispose();
        }
        Path source = writePng("wide.png", sourceImage);

        Path target = tempDir.resolve("ordered.png");
        processor.process(source.toUri(), target, List.of(
                new PostProcessOperation.CropImage(AspectRatio.SQUARE),
                new PostProcessOperation.ResizeImage(20, 40)));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        // Resizing before cropping would have produced 20x20; crop-then-resize keeps the 20x40
        // request.
        assertEquals(20, output.getWidth());
        assertEquals(40, output.getHeight());
        assertDominantBlue(output.getRGB(0, 0));
        assertDominantRed(output.getRGB(19, 0));
    }

    @Test
    void jpegOutputIsReadableAndRgb() throws IOException {
        BufferedImage sourceImage = new BufferedImage(80, 60, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = sourceImage.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(40, 0, 40, 60);
        } finally {
            graphics.dispose();
        }
        Path source = writePng("transparent.png", sourceImage);

        Path target = tempDir.resolve("photo.jpeg");
        MediaArtifact artifact = processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.ResizeImage(80, 60)));

        BufferedImage jpeg = ImageIO.read(target.toFile());
        assertNotNull(jpeg);
        assertEquals(80, jpeg.getWidth());
        assertEquals(60, jpeg.getHeight());
        assertFalse(jpeg.getColorModel().hasAlpha());
        assertEquals(3, jpeg.getColorModel().getNumComponents());
        assertEquals("image/jpeg", artifact.mimeType());
        int flattened = jpeg.getRGB(5, 5);
        assertTrue(((flattened >> 16) & 0xFF) > 200, "transparent pixels are flattened onto white");
        assertTrue(((flattened >> 8) & 0xFF) > 200, "transparent pixels are flattened onto white");
        assertTrue((flattened & 0xFF) > 200, "transparent pixels are flattened onto white");
    }

    @Test
    void unsupportedOperationThrows() throws IOException {
        Path source = writePng("source.png", solid(10, 10, BufferedImage.TYPE_INT_RGB, Color.RED));
        Path target = tempDir.resolve("unused.png");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.SetFrameRate(30))));

        assertTrue(exception.getMessage().contains("Unsupported"));
        assertFalse(Files.exists(target));
    }

    private Path writePng(String name, BufferedImage image) {
        Path path = tempDir.resolve(name);
        try {
            if (!ImageIO.write(image, "png", path.toFile())) {
                throw new IllegalStateException("PNG ImageIO writer is not available");
            }
            return path;
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot write test image " + path, exception);
        }
    }

    private static BufferedImage solid(int width, int height, int type, Color color) {
        BufferedImage image = new BufferedImage(width, height, type);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static void assertRgb(BufferedImage image, int x, int y, Color expected) {
        assertEquals(expected.getRGB() & 0xFFFFFF, image.getRGB(x, y) & 0xFFFFFF,
                "pixel at " + x + "," + y);
    }

    private static void assertDominantRed(int rgb) {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        assertTrue(red > 200 && green < 55 && blue < 55, "expected a red pixel, got " + rgb);
    }

    private static void assertDominantBlue(int rgb) {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        assertTrue(blue > 200 && red < 55 && green < 55, "expected a blue pixel, got " + rgb);
    }
}