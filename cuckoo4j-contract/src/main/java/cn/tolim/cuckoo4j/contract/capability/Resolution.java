package cn.tolim.cuckoo4j.contract.capability;

/**
 * A concrete pixel resolution.
 */
public record Resolution(int width, int height) {

    public static final Resolution SD_640 = new Resolution(640, 480);
    public static final Resolution HD_720 = new Resolution(1280, 720);
    public static final Resolution FHD_1080 = new Resolution(1920, 1080);
    public static final Resolution QHD_1440 = new Resolution(2560, 1440);
    public static final Resolution UHD_4K = new Resolution(3840, 2160);

    public Resolution {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Resolution dimensions must be positive");
        }
    }

    /**
     * Parses {@code 1280x720}, {@code 1280*720} or {@code 1280:720}.
     *
     * @param value textual resolution
     * @return the parsed resolution
     */
    public static Resolution parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Resolution must not be blank");
        }
        String normalized = value.trim().toLowerCase();
        int index = normalized.indexOf('x');
        if (index < 0) {
            index = normalized.indexOf('*');
        }
        if (index < 0) {
            index = normalized.indexOf(':');
        }
        if (index < 0) {
            throw new IllegalArgumentException("Unsupported resolution format: " + value);
        }
        int width = Integer.parseInt(normalized.substring(0, index).trim());
        int height = Integer.parseInt(normalized.substring(index + 1).trim());
        return new Resolution(width, height);
    }

    public AspectRatio aspectRatio() {
        return new AspectRatio(width, height);
    }

    public long pixels() {
        return (long) width * height;
    }

    public boolean covers(Resolution other) {
        return width >= other.width && height >= other.height;
    }

    /**
     * Scales this resolution down to fit a box while preserving its aspect ratio.
     *
     * @param box maximum resolution
     * @return a resolution that fits inside {@code box}
     */
    public Resolution fitWithin(Resolution box) {
        if (box == null) {
            throw new IllegalArgumentException("box must not be null");
        }
        if (width <= box.width && height <= box.height) {
            return this;
        }
        double scale = Math.min((double) box.width / width, (double) box.height / height);
        return new Resolution(
                Math.max(1, (int) Math.floor(width * scale)),
                Math.max(1, (int) Math.floor(height * scale)));
    }

    public boolean hasEvenDimensions() {
        return width % 2 == 0 && height % 2 == 0;
    }

    public Resolution even() {
        return new Resolution(width - width % 2, height - height % 2);
    }

    @Override
    public String toString() {
        return width + "x" + height;
    }
}