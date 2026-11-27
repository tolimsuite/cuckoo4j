package cn.tolim.cuckoo4j.media.image;

import cn.tolim.cuckoo4j.contract.capability.AspectRatio;
import cn.tolim.cuckoo4j.contract.capability.Resolution;
import cn.tolim.cuckoo4j.contract.error.MediaProcessingException;
import cn.tolim.cuckoo4j.contract.generation.MediaArtifact;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageIoPostProcessorAdvancedTest {

    private final ImageIoPostProcessor processor = new ImageIoPostProcessor();

    @TempDir
    Path tempDir;

    // ---------------------------------------------------------------------------------------------
    // AutoOrient
    // ---------------------------------------------------------------------------------------------

    @Test
    void autoOrientRotatesClockwiseForExifOrientationSix() throws IOException {
        Path source = writeJpegWithOrientation(
                "orientation-6.jpg", leftRightRedBlue(100, 50), 6);
        Path target = tempDir.resolve("oriented-6.png");

        processor.process(source.toUri(), target, List.of(new PostProcessOperation.AutoOrient()));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(50, output.getWidth());
        assertEquals(100, output.getHeight());
        assertNear(output, 25, 10, Color.RED, 40);
        assertNear(output, 25, 90, Color.BLUE, 40);
    }

    @Test
    void autoOrientRotates180ForExifOrientationThree() throws IOException {
        Path source = writeJpegWithOrientation(
                "orientation-3.jpg", leftRightRedBlue(100, 50), 3);
        Path target = tempDir.resolve("oriented-3.png");

        processor.process(source.toUri(), target, List.of(new PostProcessOperation.AutoOrient()));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(100, output.getWidth());
        assertEquals(50, output.getHeight());
        assertNear(output, 10, 25, Color.BLUE, 40);
        assertNear(output, 90, 25, Color.RED, 40);
    }

    @Test
    void autoOrientRotatesCounterClockwiseForExifOrientationEight() throws IOException {
        Path source = writeJpegWithOrientation(
                "orientation-8.jpg", leftRightRedBlue(100, 50), 8);
        Path target = tempDir.resolve("oriented-8.png");

        processor.process(source.toUri(), target, List.of(new PostProcessOperation.AutoOrient()));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(50, output.getWidth());
        assertEquals(100, output.getHeight());
        assertNear(output, 25, 10, Color.BLUE, 40);
        assertNear(output, 25, 90, Color.RED, 40);
    }

    @Test
    void autoOrientMirrorsForExifOrientationTwo() throws IOException {
        Path source = writeJpegWithOrientation(
                "orientation-2.jpg", leftRightRedBlue(100, 50), 2);
        Path target = tempDir.resolve("oriented-2.png");

        processor.process(source.toUri(), target, List.of(new PostProcessOperation.AutoOrient()));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(100, output.getWidth());
        assertEquals(50, output.getHeight());
        assertNear(output, 10, 25, Color.BLUE, 40);
        assertNear(output, 90, 25, Color.RED, 40);
    }

    @Test
    void autoOrientIsIdempotentAndIgnoresImagesWithoutExif() throws IOException {
        Path jpeg = writeJpeg("plain.jpg", leftRightRedBlue(100, 50));
        Path png = writePng(
                "plain.png", solid(100, 50, BufferedImage.TYPE_INT_RGB, Color.GREEN));

        Path jpegTarget = tempDir.resolve("plain-jpeg.png");
        processor.process(jpeg.toUri(), jpegTarget, List.of(new PostProcessOperation.AutoOrient()));
        BufferedImage jpegOutput = ImageIO.read(jpegTarget.toFile());
        assertNotNull(jpegOutput);
        assertEquals(100, jpegOutput.getWidth());
        assertEquals(50, jpegOutput.getHeight());
        assertNear(jpegOutput, 10, 25, Color.RED, 40);
        assertNear(jpegOutput, 90, 25, Color.BLUE, 40);

        Path pngTarget = tempDir.resolve("plain-png.png");
        processor.process(png.toUri(), pngTarget, List.of(
                new PostProcessOperation.AutoOrient(), new PostProcessOperation.AutoOrient()));
        BufferedImage pngOutput = ImageIO.read(pngTarget.toFile());
        assertNotNull(pngOutput);
        assertEquals(100, pngOutput.getWidth());
        assertEquals(50, pngOutput.getHeight());
        assertNear(pngOutput, 10, 25, Color.GREEN, 1);
    }

    // ---------------------------------------------------------------------------------------------
    // ApplyIccProfile
    // ---------------------------------------------------------------------------------------------

    @Test
    void applyIccProfileConvertsSrgbToSrgbWithoutChannelDamage() throws IOException {
        Path profile = writeSrgbProfile("srgb.icc");
        Path source = writePng("bands.png", colorBands(60, 40));

        Path target = tempDir.resolve("icc.png");
        MediaArtifact artifact = processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.ApplyIccProfile(
                        profile.toUri(), 1)));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(60, output.getWidth());
        assertEquals(40, output.getHeight());
        assertNear(output, 5, 20, Color.RED, 5);
        assertNear(output, 30, 20, Color.GREEN, 5);
        assertNear(output, 55, 20, Color.BLUE, 5);
        assertEquals("image/png", artifact.mimeType());
        assertTrue(artifact.sizeBytes() > 0);
    }

    @Test
    void applyIccProfilePreservesAlpha() throws IOException {
        BufferedImage sourceImage = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 40; y++) {
            for (int x = 0; x < 40; x++) {
                sourceImage.setRGB(x, y, x < 20 ? 0xFFFF0000 : 0x000000FF);
            }
        }
        Path profile = writeSrgbProfile("srgb-alpha.icc");
        Path source = writePng("alpha.png", sourceImage);

        Path target = tempDir.resolve("icc-alpha.png");
        processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.ApplyIccProfile(
                        profile.toUri(), 0)));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(40, output.getWidth());
        assertEquals(40, output.getHeight());
        assertTrue(output.getColorModel().hasAlpha());
        assertEquals(255, output.getRGB(10, 20) >>> 24);
        assertNear(output, 10, 20, Color.RED, 5);
        assertEquals(0, output.getRGB(30, 20) >>> 24, "transparent pixels keep zero alpha");
    }

    @Test
    void applyIccProfileRejectsInvalidRenderingIntent() throws IOException {
        Path profile = writeSrgbProfile("srgb-intent.icc");
        Path source = writePng(
                "source.png", solid(10, 10, BufferedImage.TYPE_INT_RGB, Color.RED));
        Path target = tempDir.resolve("bad-intent.png");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.ApplyIccProfile(profile.toUri(), 9))));

        assertTrue(exception.getMessage().contains("rendering intent"));
        assertFalse(Files.exists(target));
    }

    @Test
    void applyIccProfileRejectsNonLocalOrMissingProfiles() throws IOException {
        Path source = writePng(
                "source.png", solid(10, 10, BufferedImage.TYPE_INT_RGB, Color.RED));
        Path target = tempDir.resolve("bad-profile.png");

        MediaProcessingException remote = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.ApplyIccProfile(
                                URI.create("https://example.com/profile.icc"), 0))));
        assertTrue(remote.getMessage().contains("local file URI"));

        MediaProcessingException missing = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.ApplyIccProfile(
                                tempDir.resolve("missing.icc").toUri(), 0))));
        assertTrue(missing.getMessage().contains("does not exist"));
        assertFalse(Files.exists(target));
    }

    @Test
    void applyIccProfileRejectsNonRgbProfiles() throws IOException {
        Path grayProfile = tempDir.resolve("gray.icc");
        Files.write(grayProfile, ICC_Profile.getInstance(ColorSpace.CS_GRAY).getData());
        Path source = writePng(
                "source.png", solid(10, 10, BufferedImage.TYPE_INT_RGB, Color.RED));
        Path target = tempDir.resolve("gray-profile.png");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.ApplyIccProfile(grayProfile.toUri(), 0))));

        assertTrue(exception.getMessage().contains("3-channel"));
        assertFalse(Files.exists(target));
    }

    @Test
    void applyIccProfileRejectsMalformedProfileFile() throws IOException {
        Path source = writePng(
                "source.png", solid(10, 10, BufferedImage.TYPE_INT_RGB, Color.RED));
        Path badProfile = tempDir.resolve("bad.icc");
        Files.writeString(badProfile, "this is not an ICC profile");
        Path target = tempDir.resolve("bad-profile-output.png");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.ApplyIccProfile(badProfile.toUri(), 1))));

        assertTrue(exception.getMessage().contains("ICC profile"));
        assertFalse(Files.exists(target));
    }

    // ---------------------------------------------------------------------------------------------
    // SmartCrop
    // ---------------------------------------------------------------------------------------------

    @Test
    void smartCropEntropySelectsHighContrastRegionAndEmitsExactTarget() throws IOException {
        Path source = writePng("high-contrast.png", checkerboardRegion(1200, 600));
        Path target = tempDir.resolve("smart-entropy.png");

        MediaArtifact artifact = processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.SmartCrop(
                        AspectRatio.SQUARE, new Resolution(300, 300), "entropy")));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(300, output.getWidth());
        assertEquals(300, output.getHeight());
        assertEquals("image/png", artifact.mimeType());

        // The checkerboard lives in the rightmost source window, so the entropy crop must place
        // it in the right quarter of the output while the left half stays uniform gray.
        double rightEnergy = standardDeviation(output, 225, 0, 75, 300);
        double leftEnergy = standardDeviation(output, 0, 0, 150, 300);
        assertTrue(rightEnergy > 40,
                "right quarter should contain the high-contrast region, stddev=" + rightEnergy);
        assertTrue(leftEnergy < 5,
                "left half should be uniform, stddev=" + leftEnergy);
        assertTrue(countByLuminance(output, 225, 0, 75, 300, 0, 40) > 200,
                "checkerboard dark cells should be present");
        assertTrue(countByLuminance(output, 225, 0, 75, 300, 215, 255) > 200,
                "checkerboard bright cells should be present");
    }

    @Test
    void smartCropCenterKeepsTheMiddleWindow() throws IOException {
        Path source = writePng("centered.png", checkerboardRegion(1200, 600));
        Path target = tempDir.resolve("smart-center.png");

        processor.process(source.toUri(), target,
                List.of(new PostProcessOperation.SmartCrop(
                        AspectRatio.SQUARE, new Resolution(300, 300), "center")));

        BufferedImage output = ImageIO.read(target.toFile());
        assertNotNull(output);
        assertEquals(300, output.getWidth());
        assertEquals(300, output.getHeight());
        // Centering a 600x600 window covers source x=300..900, which never reaches the
        // checkerboard at x=1000..1180.
        assertTrue(standardDeviation(output, 225, 0, 75, 300) < 5,
                "center crop should not include the off-center checkerboard");
        assertTrue(standardDeviation(output, 0, 0, 150, 300) < 5);
    }

    @Test
    void smartCropUsesDeveloperRegisteredFocusStrategy() throws IOException {
        Path source = writePng("custom-focus.png", leftRightRedBlue(200, 100));
        Path target = tempDir.resolve("custom-focus-out.png");
        ImageIoPostProcessor custom = new ImageIoPostProcessor(
                Map.of("faces", (image, width, height) -> new Rectangle(0, 0, width, height)));

        custom.process(source.toUri(), target, List.of(new PostProcessOperation.SmartCrop(
                AspectRatio.SQUARE, new Resolution(10, 10), "faces")));

        BufferedImage output = ImageIO.read(target.toFile());
        assertEquals(10, output.getWidth());
        assertEquals(10, output.getHeight());
        assertNear(output, 5, 5, Color.RED, 40);
    }

    @Test
    void smartCropRejectsUnknownFocus() throws IOException {
        Path source = writePng(
                "plain.png", solid(100, 100, BufferedImage.TYPE_INT_RGB, Color.GRAY));
        Path target = tempDir.resolve("smart-unknown.png");

        MediaProcessingException exception = assertThrows(MediaProcessingException.class,
                () -> processor.process(source.toUri(), target,
                        List.of(new PostProcessOperation.SmartCrop(
                                AspectRatio.SQUARE, new Resolution(50, 50), "faces"))));

        assertTrue(exception.getMessage().contains("Unsupported SmartCrop focus 'faces'"));
        assertTrue(exception.getMessage().contains("entropy"));
        assertFalse(Files.exists(target));
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static BufferedImage leftRightRedBlue(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, width / 2, height);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(width / 2, 0, width - width / 2, height);
        } finally {
            graphics.dispose();
        }
        return image;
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

    private static BufferedImage colorBands(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            int third = width / 3;
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, third, height);
            graphics.setColor(Color.GREEN);
            graphics.fillRect(third, 0, third, height);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(2 * third, 0, width - 2 * third, height);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    /**
     * Gray canvas with a 5x10 checkerboard (40 px cells) near its right edge.
     */
    private static BufferedImage checkerboardRegion(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(128, 128, 128));
            graphics.fillRect(0, 0, width, height);
            int cell = 40;
            int left = 1000;
            int top = 100;
            int right = 1180;
            int bottom = 500;
            for (int y = top; y < bottom; y += cell) {
                for (int x = left; x < right; x += cell) {
                    boolean dark = ((x - left) / cell + (y - top) / cell) % 2 == 0;
                    graphics.setColor(dark ? Color.BLACK : Color.WHITE);
                    graphics.fillRect(x, y, Math.min(cell, right - x), Math.min(cell, bottom - y));
                }
            }
        } finally {
            graphics.dispose();
        }
        return image;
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

    private Path writeJpeg(String name, BufferedImage image) throws IOException {
        Path path = tempDir.resolve(name);
        if (!ImageIO.write(image, "jpeg", path.toFile())) {
            throw new IllegalStateException("JPEG ImageIO writer is not available");
        }
        return path;
    }

    /**
     * Writes a baseline JPEG and inserts an EXIF APP1 segment carrying the given orientation.
     */
    private Path writeJpegWithOrientation(String name, BufferedImage image, int orientation)
            throws IOException {
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpeg", jpeg)) {
            throw new IllegalStateException("JPEG ImageIO writer is not available");
        }
        byte[] original = jpeg.toByteArray();
        if (original.length < 2 || (original[0] & 0xFF) != 0xFF || (original[1] & 0xFF) != 0xD8) {
            throw new IllegalStateException("ImageIO did not produce a JPEG stream");
        }
        ByteArrayOutputStream exif = new ByteArrayOutputStream();
        // "Exif\0\0" identifier.
        exif.writeBytes(new byte[]{'E', 'x', 'i', 'f', 0, 0});
        // Little-endian TIFF header: II, magic 42, IFD0 offset 8.
        exif.writeBytes(new byte[]{'I', 'I', 42, 0, 8, 0, 0, 0});
        // IFD0 with a single SHORT orientation entry and no next IFD.
        exif.writeBytes(new byte[]{1, 0});
        exif.writeBytes(new byte[]{
                0x12, 0x01, // tag 0x0112
                3, 0,       // type SHORT
                1, 0, 0, 0, // component count
                (byte) orientation, 0, 0, 0});
        exif.writeBytes(new byte[]{0, 0, 0, 0});
        byte[] payload = exif.toByteArray();
        int length = payload.length + 2;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(0xFF);
        output.write(0xD8);
        output.write(0xFF);
        output.write(0xE1);
        output.write((length >>> 8) & 0xFF);
        output.write(length & 0xFF);
        output.write(payload);
        output.write(original, 2, original.length - 2);
        Path path = tempDir.resolve(name);
        Files.write(path, output.toByteArray());
        return path;
    }

    private Path writeSrgbProfile(String name) throws IOException {
        Path path = tempDir.resolve(name);
        Files.write(path, ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData());
        return path;
    }

    private static void assertNear(
            BufferedImage image, int x, int y, Color expected, int tolerance) {
        Color actual = new Color(image.getRGB(x, y));
        String message = "pixel at " + x + "," + y + ": expected " + expected + " but was " + actual;
        assertTrue(Math.abs(actual.getRed() - expected.getRed()) <= tolerance
                        && Math.abs(actual.getGreen() - expected.getGreen()) <= tolerance
                        && Math.abs(actual.getBlue() - expected.getBlue()) <= tolerance,
                message);
    }

    private static double standardDeviation(
            BufferedImage image, int x0, int y0, int width, int height) {
        long sum = 0;
        long sumSquares = 0;
        int count = 0;
        for (int y = y0; y < y0 + height; y++) {
            for (int x = x0; x < x0 + width; x++) {
                int luminance = luminance(image.getRGB(x, y));
                sum += luminance;
                sumSquares += (long) luminance * luminance;
                count++;
            }
        }
        double mean = (double) sum / count;
        double variance = (double) sumSquares / count - mean * mean;
        return Math.sqrt(Math.max(0, variance));
    }

    private static int countByLuminance(
            BufferedImage image,
            int x0, int y0, int width, int height,
            int minimum, int maximum) {
        int count = 0;
        for (int y = y0; y < y0 + height; y++) {
            for (int x = x0; x < x0 + width; x++) {
                int luminance = luminance(image.getRGB(x, y));
                if (luminance >= minimum && luminance <= maximum) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int luminance(int rgb) {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        return (int) Math.round(0.299 * red + 0.587 * green + 0.114 * blue);
    }
}