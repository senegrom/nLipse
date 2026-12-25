package nlipse.math;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import nlipse.geometry.Point2;
import nlipse.model.Focus;

/** Compact immutable focal data plus overflow-safe distance primitives. */
final class FocusSet {
    private final double[] xs;
    private final double[] ys;
    private final double[] weights;
    private final int activeCount;
    private final double maximumAbsoluteWeight;
    private final ExactBudget exactBudget;
    private volatile ExactFocusData exactData;

    private FocusSet(final double[] xs, final double[] ys, final double[] weights,
            final ExactBudget exactBudget) {
        this.xs = xs;
        this.ys = ys;
        this.weights = weights;
        this.exactBudget = exactBudget;
        int active = 0;
        double maximum = 0;
        for (final double weight : weights) {
            if (weight != 0) {
                active++;
                maximum = Math.max(maximum, Math.abs(weight));
            }
        }
        activeCount = active;
        maximumAbsoluteWeight = maximum;
    }

    static FocusSet from(final List<Focus> foci) {
        return from(foci, ExactBudget.unlimited());
    }

    static FocusSet from(final List<Focus> foci, final ExactBudget exactBudget) {
        if (exactBudget == null) {
            throw new IllegalArgumentException("Exact-evaluation budget is required");
        }
        final int size = foci.size();
        final double[] xs = new double[size];
        final double[] ys = new double[size];
        final double[] weights = new double[size];
        for (int index = 0; index < size; index++) {
            final Focus focus = foci.get(index);
            if (focus == null) {
                throw new IllegalArgumentException("Focus " + (index + 1) + " is null");
            }
            xs[index] = focus.x();
            ys[index] = focus.y();
            weights[index] = focus.weight();
        }
        return new FocusSet(xs, ys, weights, exactBudget);
    }

    /**
     * This set without the foci whose weights add up to exactly 0 at one point: they are disabled.
     * No sum of kernels changes by that. But around such a point the kernels of all others can
     * vanish beside theirs, and the sum would be a 0 that has lost the sign of the others.
     */
    FocusSet withoutCancelledFoci() {
        final Map<Point2, BigDecimal> sums = new HashMap<>();
        for (int index = 0; index < size(); index++) {
            sums.merge(new Point2(xs[index], ys[index]), AdaptiveDecimal.exact(weights[index]),
                    BigDecimal::add);
        }
        final double[] remaining = weights.clone();
        for (int index = 0; index < size(); index++) {
            if (sums.get(new Point2(xs[index], ys[index])).signum() == 0) {
                remaining[index] = 0;
            }
        }
        return new FocusSet(xs, ys, remaining, exactBudget);
    }

    int size() {
        return xs.length;
    }

    int activeCount() {
        return activeCount;
    }

    boolean isActive(final int index) {
        return weights[index] != 0;
    }

    double x(final int index) {
        return xs[index];
    }

    double y(final int index) {
        return ys[index];
    }

    double weight(final int index) {
        return weights[index];
    }

    double maximumAbsoluteWeight() {
        return maximumAbsoluteWeight;
    }

    boolean tryConsumeExact() {
        return exactBudget.tryConsume();
    }

    /** Whether the values make up a picture. One asked for by itself is to be rounded correctly. */
    boolean isRendered() {
        return exactBudget.isLimited();
    }

    ExactFocusData exactData() {
        ExactFocusData result = exactData;
        if (result == null) {
            synchronized (this) {
                result = exactData;
                if (result == null) {
                    result = new ExactFocusData(this);
                    exactData = result;
                }
            }
        }
        return result;
    }

    double distance(final int index, final double x, final double y) {
        return Math.hypot(x - xs[index], y - ys[index]);
    }

    double logDistance(final int index, final double x, final double y) {
        if (Double.isNaN(x) || Double.isNaN(y)) {
            return Double.NaN;
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            return Double.POSITIVE_INFINITY;
        }
        final double dx = x - xs[index];
        final double dy = y - ys[index];
        final double ordinary = Math.hypot(dx, dy);
        if (ordinary > 0 && Double.isFinite(ordinary)) {
            return Math.log(ordinary);
        }
        if (ordinary == 0) {
            return Double.NEGATIVE_INFINITY;
        }

        final double logDx = logAbsoluteDifference(x, xs[index]);
        final double logDy = logAbsoluteDifference(y, ys[index]);
        final double maximum = Math.max(logDx, logDy);
        if (maximum == Double.NEGATIVE_INFINITY) {
            return maximum;
        }
        final double minimum = Math.min(logDx, logDy);
        return maximum + 0.5 * Math.log1p(Math.exp(2 * (minimum - maximum)));
    }

    /**
     * |w|·d by one direct product; only a product that underflows or overflows
     * at a finite point scales the components before the norm instead. Callers
     * that need the correctly rounded value resolve it themselves. This and the
     * other weighted primitives below except the signed one take an active
     * index only; every field skips inactive foci before calling them.
     */
    double magnitudeDistanceApproximate(final int index, final double x, final double y) {
        final double absoluteWeight = Math.abs(weights[index]);
        final double ordinaryDistance = distance(index, x, y);
        final double direct = ordinaryDistance * absoluteWeight;
        if (!Double.isFinite(x) || !Double.isFinite(y) || ordinaryDistance == 0
                || direct != 0 && Double.isFinite(direct)) {
            return direct;
        }
        return Math.hypot(scaledAbsoluteDifference(x, xs[index], absoluteWeight),
                scaledAbsoluteDifference(y, ys[index], absoluteWeight));
    }

    double signedDistanceApproximate(final int index, final double x, final double y) {
        final double weight = weights[index];
        return weight == 0 ? 0
                : Math.copySign(magnitudeDistanceApproximate(index, x, y), weight);
    }

    double logMagnitudeDistance(final int index, final double x, final double y) {
        final double magnitude = magnitudeDistanceApproximate(index, x, y);
        if (magnitude > 0 && Double.isFinite(magnitude)) {
            return Math.log(magnitude);
        }
        return logDistance(index, x, y) + Math.log(Math.abs(weights[index]));
    }

    boolean magnitudeDistanceRatioNeedsExact(final int index,
            final double x, final double y, final double positiveScale) {
        if (x == xs[index] && y == ys[index]) {
            return false;
        }
        final double dx = Math.abs(x - xs[index]);
        final double dy = Math.abs(y - ys[index]);
        // Conservatively flag a tiny separation before |w|/scale can amplify
        // component/norm rounding into an ordinary-sized value.
        final double separation = Math.max(dx, dy);
        if (separation > 0 && separation < Double.MIN_NORMAL) {
            return true;
        }
        final double relativeWeight = Math.abs(weights[index]) / positiveScale;
        return relativeWeight == 0 || !Double.isFinite(relativeWeight)
                || FieldMath.isMagnitudeRoundingSensitive(relativeWeight);
    }

    double magnitudeDistanceRatio(final int index, final double x, final double y,
            final double positiveScale) {
        final double relativeWeight = Math.abs(weights[index]) / positiveScale;
        if (relativeWeight > 0 && Double.isFinite(relativeWeight)
                && Double.isFinite(x) && Double.isFinite(y)) {
            final double scaledX = scaledAbsoluteDifference(x, xs[index], relativeWeight);
            final double scaledY = scaledAbsoluteDifference(y, ys[index], relativeWeight);
            final double scaled = Math.hypot(scaledX, scaledY);
            if (scaled != 0 || distance(index, x, y) == 0) {
                return scaled;
            }
            final double direct = distance(index, x, y) * relativeWeight;
            if (direct != 0) {
                return direct;
            }
        }
        return FieldMath.expFromLog(
                logMagnitudeDistance(index, x, y) - Math.log(positiveScale));
    }

    double distanceRatio(final int index, final double x, final double y,
            final double positiveScale) {
        // In particular, 1/sigma can overflow for a perfectly valid sigma.
        // Divide the components before the norm instead of rounding a tiny
        // unscaled norm to a few subnormal bits first.
        if (Double.isFinite(x) && Double.isFinite(y)) {
            final double dx = x - xs[index];
            final double dy = y - ys[index];
            final double separation = Math.max(Math.abs(dx), Math.abs(dy));
            if (positiveScale < Double.MIN_NORMAL
                    || separation > 0 && separation < Double.MIN_NORMAL) {
                return Math.hypot(dx / positiveScale, dy / positiveScale);
            }
        }
        final double reciprocal = 1.0 / positiveScale;
        if (reciprocal > 0 && Double.isFinite(reciprocal)
                && Double.isFinite(x) && Double.isFinite(y)) {
            final double ordinary = distance(index, x, y);
            final double scaledX = scaledAbsoluteDifference(x, xs[index], reciprocal);
            final double scaledY = scaledAbsoluteDifference(y, ys[index], reciprocal);
            final double scaled = Math.hypot(scaledX, scaledY);
            if (scaled != 0 || ordinary == 0) {
                return scaled;
            }
            final double direct = ordinary * reciprocal;
            if (direct != 0) {
                return direct;
            }
        }
        final double distance = distance(index, x, y);
        final double ratio = distance / positiveScale;
        if (Double.isFinite(ratio)) {
            return ratio;
        }
        return FieldMath.expFromLog(logDistance(index, x, y) - Math.log(positiveScale));
    }

    /**
     * (d₁² − d₂²) / scale² for the distances of a point from two foci: twice the product of the
     * vectors from the first to the second and from the middle between them to the point. So it
     * is right far away as well, where the squares differ in their last digits or not at all.
     */
    double squaredRatioDifference(final int first, final int second, final double x, final double y,
            final double positiveScale) {
        // In quarters nothing overflows, however far apart two points are. The 16 makes up for them
        final double fromMiddleX = (x / 4 - xs[first] / 4) + (x / 4 - xs[second] / 4);
        final double fromMiddleY = (y / 4 - ys[first] / 4) + (y / 4 - ys[second] / 4);
        final double reach = Math.max(Math.abs(fromMiddleX), Math.abs(fromMiddleY));
        // The reach multiplies last, or both parts could overflow with opposite signs
        final double product = reach == 0 ? 0
                : (xs[second] / 4 - xs[first] / 4) * (fromMiddleX / reach)
                        + (ys[second] / 4 - ys[first] / 4) * (fromMiddleY / reach);
        return product == 0 ? 0 : 16 * (product / positiveScale) * (reach / positiveScale);
    }

    private static double scaledAbsoluteDifference(final double first,
            final double second, final double scale) {
        final double difference = first - second;
        final double result = Math.abs(difference) * scale;
        if (Double.isFinite(result)
                && (result != 0 || difference == 0 || scale == 0)) {
            return result;
        }
        if (Double.isFinite(first) && Double.isFinite(second)) {
            if (Double.isInfinite(difference)) {
                final double firstPart = Math.abs(first) * scale;
                final double secondPart = Math.abs(second) * scale;
                final double sum = firstPart + secondPart;
                if (Double.isFinite(sum)) {
                    return sum;
                }
            }
            return ExactFieldMath.scaledAbsoluteDifference(first, second, scale);
        }
        return result;
    }

    private static double logAbsoluteDifference(final double first, final double second) {
        final double difference = first - second;
        if (Double.isFinite(difference)) {
            return difference == 0 ? Double.NEGATIVE_INFINITY : Math.log(Math.abs(difference));
        }
        // A subtraction of two finite doubles overflows only when their signs differ.
        final double firstMagnitude = Math.abs(first);
        final double secondMagnitude = Math.abs(second);
        final double maximum = Math.max(firstMagnitude, secondMagnitude);
        final double minimum = Math.min(firstMagnitude, secondMagnitude);
        return Math.log(maximum) + Math.log1p(minimum / maximum);
    }
}
