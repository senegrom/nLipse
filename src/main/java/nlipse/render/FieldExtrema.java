package nlipse.render;

import java.util.Objects;
import nlipse.geometry.Point2;

/**
 * Finite extrema and their sampled locations for a scalar field. The display
 * range is what shading, fitted levels and the level sliders span: the extrema
 * themselves, or less where a pole or a logarithmic spacing stretches them.
 */
public record FieldExtrema(
        double minimum,
        double maximum,
        Point2 minimumPoint,
        Point2 maximumPoint,
        double displayMinimum,
        double displayMaximum) {

    /** Extrema that are displayed in full. */
    public FieldExtrema(final double minimum, final double maximum,
            final Point2 minimumPoint, final Point2 maximumPoint) {
        this(minimum, maximum, minimumPoint, maximumPoint, minimum, maximum);
    }

    public FieldExtrema {
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum > maximum) {
            throw new IllegalArgumentException("Field extrema must be finite and ordered");
        }
        if (!(minimum <= displayMinimum && displayMinimum <= displayMaximum
                && displayMaximum <= maximum)) {
            throw new IllegalArgumentException("The display range must lie within the extrema");
        }
        Objects.requireNonNull(minimumPoint, "minimumPoint");
        Objects.requireNonNull(maximumPoint, "maximumPoint");
    }
}
