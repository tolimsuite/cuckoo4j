package cn.tolim.cuckoo4j.contract.capability;

/**
 * A normalized display aspect ratio such as {@code 16:9}.
 *
 * <p>The ratio is always stored in reduced form, so {@code 1920:1080} equals {@code 16:9}.</p>
 */
public record AspectRatio(int width, int height) {

    public static final AspectRatio SQUARE = new AspectRatio(1, 1);
    public static final AspectRatio WIDESCREEN_16_9 = new AspectRatio(16, 9);
    public static final AspectRatio PORTRAIT_9_16 = new AspectRatio(9, 16);
    public static final AspectRatio STANDARD_4_3 = new AspectRatio(4, 3);
    public static final AspectRatio PORTRAIT_3_4 = new AspectRatio(3, 4);
    public static final AspectRatio THREE_TWO = new AspectRatio(3, 2);
    public static final AspectRatio TWO_THREE = new AspectRatio(2, 3);
    public static final AspectRatio CINEMATIC_21_9 = new AspectRatio(21, 9);

    public AspectRatio {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Aspect ratio components must be positive");
        }
        int divisor = gcd(width, height);
        width = width / divisor;
        height = height / divisor;
    }

    /**
     * Parses values such as {@code 16:9}, {@code 16x9} or {@code 1.777}.
     *
     * @param value the textual ratio
     * @return the normalized ratio
     */
    public static AspectRatio parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Aspect ratio must not be blank");
        }
        String normalized = value.trim().toLowerCase();
        int separator = separatorIndex(normalized);
        if (separator >= 0) {
            int width = Integer.parseInt(normalized.substring(0, separator).trim());
            int height = Integer.parseInt(normalized.substring(separator + 1).trim());
            return new AspectRatio(width, height);
        }
        double numeric = Double.parseDouble(normalized);
        if (numeric <= 0 || Double.isNaN(numeric) || Double.isInfinite(numeric)) {
            throw new IllegalArgumentException("Aspect ratio must be positive: " + value);
        }
        if (Math.abs(numeric - (16.0 / 9.0)) < 0.01) {
            return WIDESCREEN_16_9;
        }
        if (Math.abs(numeric - (9.0 / 16.0)) < 0.01) {
            return PORTRAIT_9_16;
        }
        if (Math.abs(numeric - (4.0 / 3.0)) < 0.01) {
            return STANDARD_4_3;
        }
        if (Math.abs(numeric - (3.0 / 4.0)) < 0.01) {
            return PORTRAIT_3_4;
        }
        if (Math.abs(numeric - (21.0 / 9.0)) < 0.01) {
            return CINEMATIC_21_9;
        }
        return new AspectRatio((int) Math.round(numeric * 10_000), 10_000);
    }

    private static int separatorIndex(String value) {
        int colon = value.indexOf(':');
        if (colon >= 0) {
            return colon;
        }
        int x = value.indexOf('x');
        if (x >= 0) {
            return x;
        }
        return value.indexOf('/');
    }

    /**
     * @return width divided by height
     */
    public double ratio() {
        return (double) width / height;
    }

    public boolean isPortrait() {
        return height > width;
    }

    public boolean isLandscape() {
        return width > height;
    }

    /**
     * @return the canonical {@code width:height} form
     */
    public String asString() {
        return width + ":" + height;
    }

    /**
     * Finds the best representation of this ratio as a {@link Resolution} no larger than the
     * supplied box. The larger dimension is scaled to fit while preserving the ratio.
     *
     * @param box maximum resolution
     * @return a concrete resolution with this ratio
     */
    public Resolution resolveWithin(Resolution box) {
        if (box == null) {
            throw new IllegalArgumentException("box must not be null");
        }
        double scale = Math.min((double) box.width() / width, (double) box.height() / height);
        int resolvedWidth = Math.max(1, (int) Math.floor(width * scale));
        int resolvedHeight = Math.max(1, (int) Math.floor(height * scale));
        // Keep dimensions even; most video codecs require it.
        resolvedWidth -= resolvedWidth % 2;
        resolvedHeight -= resolvedHeight % 2;
        return new Resolution(Math.max(2, resolvedWidth), Math.max(2, resolvedHeight));
    }

    private static int gcd(int left, int right) {
        int a = Math.abs(left);
        int b = Math.abs(right);
        while (b != 0) {
            int remainder = a % b;
            a = b;
            b = remainder;
        }
        return a == 0 ? 1 : a;
    }

    @Override
    public String toString() {
        return asString();
    }
}