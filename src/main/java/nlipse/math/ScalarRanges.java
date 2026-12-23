package nlipse.math;

/** Overflow-safe interpolation and normalization for finite ordered scalar ranges. */
public final class ScalarRanges {
    private ScalarRanges() {
    }

    public static double interpolate(final double minimum, final double maximum,
            final double fraction) {
        if (fraction <= 0) {
            return minimum;
        }
        if (fraction >= 1) {
            return maximum;
        }
        return affine(minimum, maximum, fraction);
    }

    /** Returns the affine point between or beyond two finite endpoints. */
    public static double affine(final double start, final double end,
            final double fraction) {
        final double span = end - start;
        if (Double.isFinite(span)) {
            return Math.fma(span, fraction, start);
        }
        return Math.fma(end, fraction, start * (1 - fraction));
    }

    public static double fraction(final double value, final double minimum,
            final double maximum) {
        if (value <= minimum) {
            return 0;
        }
        if (value >= maximum) {
            return 1;
        }
        return unboundedFraction(value, minimum, maximum);
    }

    /**
     * Returns an unclamped position in an ordered finite range without requiring the
     * span or numerator to be representable. Values outside the range produce values
     * below zero or above one, which coordinate transforms need for off-screen points.
     */
    public static double unboundedFraction(final double value, final double minimum,
            final double maximum) {
        if (Double.isNaN(value)) {
            return Double.NaN;
        }
        if (value == minimum) {
            return 0;
        }
        if (value == maximum) {
            return 1;
        }
        if (value == Double.NEGATIVE_INFINITY) {
            return Double.NEGATIVE_INFINITY;
        }
        if (value == Double.POSITIVE_INFINITY) {
            return Double.POSITIVE_INFINITY;
        }
        final double range = maximum - minimum;
        final double offset = value - minimum;
        // A far off-range value can overflow the offset even when the span fits
        if (Double.isFinite(range) && Double.isFinite(offset)) {
            return offset / range;
        }
        final double scale = Math.max(Math.max(Math.abs(minimum), Math.abs(maximum)),
                Math.abs(value));
        final double scaledMinimum = minimum / scale;
        final double scaledRange = maximum / scale - scaledMinimum;
        // Never 0/0 for finite arguments: both parts vanish only when offset and
        // range are both finite, which the direct branch above takes
        return (value / scale - scaledMinimum) / scaledRange;
    }

    /**
     * How many significant digits a number has to be written with, so that one a step away
     * looks different: at least {@code least} and at most 17, which tell any two doubles apart.
     */
    public static int significantDigits(final double value, final double step, final int least) {
        return Math.clamp((long) (Math.floor(Math.log10(Math.abs(value)))
                - Math.floor(Math.log10(step)) + 1), least, 17);
    }
}
