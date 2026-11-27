package cn.tolim.cuckoo4j.media.image;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Minimal reader for the EXIF orientation tag of a JPEG file, plus the corresponding pixel
 * transform.
 *
 * <p>The JDK ImageIO JPEG reader does not expose IFD0 EXIF tags through its standard metadata
 * formats, so the first EXIF APP1 segment is parsed directly. Files that are not JPEG, carry no
 * EXIF orientation tag or carry a malformed tag are treated as orientation {@code 1} (normal).
 * Parsing never reads pixel data and stops at the first scan segment.</p>
 */
final class JpegExifOrientation {

    static final int NORMAL = 1;
    static final int MAX = 8;

    private static final int TAG_ORIENTATION = 0x0112;
    private static final int TYPE_SHORT = 3;
    private static final int APP1 = 0xE1;
    private static final int START_OF_SCAN = 0xDA;
    private static final int END_OF_IMAGE = 0xD9;

    private JpegExifOrientation() {
    }

    /**
     * Reads the EXIF orientation from a local file.
     *
     * @param source image file
     * @return an orientation between 1 and 8, or {@link #NORMAL} when it cannot be determined
     */
    static int read(Path source) {
        try (InputStream input = Files.newInputStream(source)) {
            return read(input);
        } catch (IOException exception) {
            return NORMAL;
        }
    }

    static int read(InputStream input) throws IOException {
        if (input.read() != 0xFF || input.read() != 0xD8) {
            return NORMAL;
        }
        while (true) {
            int marker = nextMarker(input);
            if (marker < 0 || marker == END_OF_IMAGE || marker == START_OF_SCAN) {
                return NORMAL;
            }
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                // Standalone markers without a length field.
                continue;
            }
            int length = readUnsignedShort(input);
            if (length < 2) {
                return NORMAL;
            }
            int payloadLength = length - 2;
            if (marker == APP1 && payloadLength >= 6) {
                byte[] header = input.readNBytes(6);
                if (isExifHeader(header)) {
                    int orientation = readTiffOrientation(input.readNBytes(payloadLength - 6));
                    return orientation >= NORMAL && orientation <= MAX ? orientation : NORMAL;
                }
                input.skipNBytes(payloadLength - 6);
            } else {
                input.skipNBytes(payloadLength);
            }
        }
    }

    private static int nextMarker(InputStream input) throws IOException {
        int value = input.read();
        while (value != -1 && value != 0xFF) {
            // Resynchronize on the marker prefix.
            value = input.read();
        }
        if (value == -1) {
            return -1;
        }
        int marker;
        do {
            marker = input.read();
        } while (marker == 0xFF);
        return marker;
    }

    private static int readUnsignedShort(InputStream input) throws IOException {
        int high = input.read();
        int low = input.read();
        if (high < 0 || low < 0) {
            throw new IOException("Unexpected end of JPEG segment");
        }
        return (high << 8) | low;
    }

    private static boolean isExifHeader(byte[] header) {
        return header.length == 6
                && header[0] == 'E' && header[1] == 'x' && header[2] == 'i' && header[3] == 'f'
                && header[4] == 0 && header[5] == 0;
    }

    /**
     * Parses the TIFF IFD0 structure found inside an EXIF APP1 payload.
     *
     * @return the orientation value, or {@code 0} when absent/invalid
     */
    private static int readTiffOrientation(byte[] tiff) {
        if (tiff.length < 8) {
            return 0;
        }
        boolean littleEndian;
        if (tiff[0] == 'I' && tiff[1] == 'I') {
            littleEndian = true;
        } else if (tiff[0] == 'M' && tiff[1] == 'M') {
            littleEndian = false;
        } else {
            return 0;
        }
        if (unsignedShort(tiff, 2, littleEndian) != 42) {
            return 0;
        }
        long ifdOffset = unsignedInt(tiff, 4, littleEndian);
        if (ifdOffset < 8 || ifdOffset + 2 > tiff.length) {
            return 0;
        }
        int entryCount = unsignedShort(tiff, (int) ifdOffset, littleEndian);
        long entriesStart = ifdOffset + 2;
        for (int index = 0; index < entryCount; index++) {
            long entryOffset = entriesStart + index * 12L;
            if (entryOffset + 12 > tiff.length) {
                return 0;
            }
            int entry = (int) entryOffset;
            if (unsignedShort(tiff, entry, littleEndian) == TAG_ORIENTATION) {
                int type = unsignedShort(tiff, entry + 2, littleEndian);
                long count = unsignedInt(tiff, entry + 4, littleEndian);
                if (type != TYPE_SHORT || count < 1) {
                    return 0;
                }
                return unsignedShort(tiff, entry + 8, littleEndian);
            }
        }
        return 0;
    }

    private static int unsignedShort(byte[] data, int offset, boolean littleEndian) {
        int first = data[offset] & 0xFF;
        int second = data[offset + 1] & 0xFF;
        return littleEndian ? (second << 8) | first : (first << 8) | second;
    }

    private static long unsignedInt(byte[] data, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (data[offset] & 0xFFL)
                    | ((data[offset + 1] & 0xFFL) << 8)
                    | ((data[offset + 2] & 0xFFL) << 16)
                    | ((data[offset + 3] & 0xFFL) << 24);
        }
        return ((data[offset] & 0xFFL) << 24)
                | ((data[offset + 1] & 0xFFL) << 16)
                | ((data[offset + 2] & 0xFFL) << 8)
                | (data[offset + 3] & 0xFFL);
    }

    /**
     * Applies an EXIF orientation to the pixels. Orientations 2, 4, 5 and 7 mirror the image;
     * 5, 6, 7 and 8 also swap width and height.
     *
     * @param source      decoded image
     * @param orientation EXIF orientation in {@code 1..8}
     * @return the display-oriented image, or the source itself for orientation 1
     */
    static BufferedImage apply(BufferedImage source, int orientation) {
        if (orientation <= NORMAL || orientation > MAX) {
            return source;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        boolean swapAxes = orientation >= 5;
        int resultWidth = swapAxes ? height : width;
        int resultHeight = swapAxes ? width : height;
        int type = source.getColorModel().hasAlpha()
                ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB;
        BufferedImage result = new BufferedImage(resultWidth, resultHeight, type);
        for (int y = 0; y < resultHeight; y++) {
            for (int x = 0; x < resultWidth; x++) {
                int sourceX;
                int sourceY;
                switch (orientation) {
                    case 2 -> {
                        sourceX = width - 1 - x;
                        sourceY = y;
                    }
                    case 3 -> {
                        sourceX = width - 1 - x;
                        sourceY = height - 1 - y;
                    }
                    case 4 -> {
                        sourceX = x;
                        sourceY = height - 1 - y;
                    }
                    case 5 -> {
                        sourceX = y;
                        sourceY = x;
                    }
                    case 6 -> {
                        sourceX = y;
                        sourceY = height - 1 - x;
                    }
                    case 7 -> {
                        sourceX = width - 1 - y;
                        sourceY = height - 1 - x;
                    }
                    case 8 -> {
                        sourceX = width - 1 - y;
                        sourceY = x;
                    }
                    default -> throw new IllegalStateException("Unreachable orientation " + orientation);
                }
                result.setRGB(x, y, source.getRGB(sourceX, sourceY));
            }
        }
        return result;
    }
}