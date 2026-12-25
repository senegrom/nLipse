package nlipse.math;

/** Product-, envelope- and radial-kernel focal fields. */
final class RadialFields {
    private RadialFields() {
    }

    static DistanceField cassini(final FocusSet foci) {
        return new CassiniField(foci);
    }

    static DistanceField envelope(final FocusSet foci, final boolean nearest) {
        return new EnvelopeField(foci, nearest);
    }

    /** √(Σ(|w|d)² / divisor): the quadratic norm for 1, the root mean square for the focus count. */
    static DistanceField quadratic(final FocusSet foci, final int divisor) {
        return new QuadraticField(foci, divisor);
    }

    static DistanceField potential(final FocusSet foci) {
        return new PotentialField(foci);
    }

    static DistanceField gaussian(final FocusSet foci, final double sigma) {
        return new GaussianField(foci.withoutCancelledFoci(), sigma);
    }

    private static final class CassiniField implements DistanceField {
        private final FocusSet foci;

        CassiniField(final FocusSet foci) {
            this.foci = foci;
        }

        @Override
        public double value(final double x, final double y) {
            final double weightScale = foci.maximumAbsoluteWeight();
            if (weightScale == 0) {
                return 1;
            }
            final boolean finitePoint = Double.isFinite(x) && Double.isFinite(y);
            final FieldMath.CompensatedSum normalizedSum = new FieldMath.CompensatedSum();
            final FieldMath.CompensatedSum normalizedMagnitudes =
                    new FieldMath.CompensatedSum();
            boolean exactNeeded = false;
            boolean zeroFactor = false;
            boolean infiniteFactor = false;
            boolean positiveTerm = false;
            boolean negativeTerm = false;
            boolean normalizedWeightRoundingSensitive = false;
            final FieldMath.CompensatedSum normalizedLogErrors = new FieldMath.CompensatedSum();
            for (int index = 0; index < foci.size(); index++) {
                final double weight = foci.weight(index);
                if (weight == 0) {
                    continue;
                }
                final double distance = foci.distance(index, x, y);
                final double logarithm = foci.logDistance(index, x, y);
                if (Double.isNaN(logarithm)) {
                    return Double.NaN;
                }
                if (finitePoint && FieldMath.distanceNeedsExact(distance)
                        && Double.isFinite(logarithm)) {
                    exactNeeded = true;
                }
                if (logarithm == Double.NEGATIVE_INFINITY) {
                    zeroFactor |= weight > 0;
                    infiniteFactor |= weight < 0;
                    continue;
                }
                if (logarithm == Double.POSITIVE_INFINITY) {
                    infiniteFactor |= weight > 0;
                    zeroFactor |= weight < 0;
                    continue;
                }
                final double normalizedWeight = weight / weightScale;
                normalizedWeightRoundingSensitive |= logarithm != 0
                        && FieldMath.isMagnitudeRoundingSensitive(normalizedWeight);
                if (distance > 0 && Double.isFinite(distance)) {
                    // The error is incurred before multiplication by the weight.
                    // This remains nonzero when hypot rounded a near-unit norm
                    // to 1 and log(distance) consequently rounded to zero.
                    final double logError = 8 * (Math.ulp(distance) / distance)
                            + 2 * Math.ulp(logarithm);
                    normalizedLogErrors.add(Math.abs(normalizedWeight) * logError);
                }
                final double term = normalizedWeight * logarithm;
                if ((term == 0 && logarithm != 0) || !Double.isFinite(term)) {
                    exactNeeded = true;
                } else {
                    positiveTerm |= term > 0;
                    negativeTerm |= term < 0;
                    normalizedMagnitudes.add(Math.abs(term));
                    normalizedSum.add(term);
                }
            }
            if (zeroFactor && infiniteFactor) {
                return Double.NaN;
            }
            if (zeroFactor) {
                return 0;
            }
            if (infiniteFactor) {
                return Double.POSITIVE_INFINITY;
            }
            final double normalized = normalizedSum.value();
            final double resultLogarithm = weightScale * normalized;
            // This is the relative error of the result as well. For a picture 24 good bits are
            // enough: large weights make the field as much steeper, so its contours stay put.
            final double amplifiedLogError = weightScale * normalizedLogErrors.value();
            final boolean roundingUncertain = normalizedWeightRoundingSensitive
                    || amplifiedLogError > Math.max(foci.isRendered() ? 0x1.0p-24 : 0x1.0p-40,
                            8 * Math.ulp(resultLogarithm))
                    || positiveTerm && negativeTerm
                            && FieldMath.cancellationUncertain(normalized,
                                    normalizedMagnitudes.value(), foci.activeCount());
            final double result = FieldMath.expFromLog(resultLogarithm);
            // Near the overflow or underflow threshold even the class of the result
            // is in doubt: one ulp of a logarithm near ln MAX is some 500 ulps of the
            // value, and Math.exp(ln MAX) lies 100 ulps below MAX. Like any other
            // overflow this is resolved exactly, whatever the budget.
            final double rangeSlack = amplifiedLogError + 8 * Math.ulp(resultLogarithm);
            final boolean nearRangeLimit =
                    Math.abs(resultLogarithm - FieldMath.LOG_MAX_VALUE) <= rangeSlack
                    || Math.abs(resultLogarithm - FieldMath.LOG_UNDERFLOW_THRESHOLD) <= rangeSlack;
            if (finitePoint && (exactNeeded || !Double.isFinite(resultLogarithm) || nearRangeLimit
                    || (roundingUncertain
                            || !foci.isRendered() && FieldMath.isMagnitudeRoundingSensitive(result))
                            && foci.tryConsumeExact())) {
                return ExactFieldMath.cassini(foci, x, y);
            }
            return result;
        }
    }

    private static final class EnvelopeField implements DistanceField {
        private final FocusSet foci;
        private final boolean nearest;

        EnvelopeField(final FocusSet foci, final boolean nearest) {
            this.foci = foci;
            this.nearest = nearest;
        }

        @Override
        public double value(final double x, final double y) {
            if (foci.activeCount() == 0) {
                return 0;
            }
            final boolean finitePoint = Double.isFinite(x) && Double.isFinite(y);
            boolean exactNeeded = false;
            boolean roundingSensitive = false;
            double result = nearest ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
            for (int index = 0; index < foci.size(); index++) {
                if (!foci.isActive(index)) {
                    continue;
                }
                final double distance = foci.distance(index, x, y);
                final double candidate = foci.magnitudeDistanceApproximate(index, x, y);
                if (Double.isNaN(candidate)) {
                    return Double.NaN;
                }
                exactNeeded |= finitePoint && (FieldMath.distanceNeedsExact(distance)
                        || !Double.isFinite(candidate)
                        || candidate == 0 && distance != 0);
                roundingSensitive |= FieldMath.isMagnitudeRoundingSensitive(candidate);
                result = nearest ? Math.min(result, candidate) : Math.max(result, candidate);
            }
            return exactNeeded || finitePoint && roundingSensitive && foci.tryConsumeExact()
                    ? ExactFieldMath.envelope(foci, x, y, nearest) : result;
        }
    }

    private static final class QuadraticField implements DistanceField {
        private final FocusSet foci;
        private final int divisor;

        QuadraticField(final FocusSet foci, final int divisor) {
            this.foci = foci;
            this.divisor = divisor;
        }

        @Override
        public double value(final double x, final double y) {
            final boolean finitePoint = Double.isFinite(x) && Double.isFinite(y);
            boolean exactNeeded = false;
            boolean roundingSensitive = false;
            double norm = 0;
            for (int index = 0; index < foci.size(); index++) {
                if (!foci.isActive(index)) {
                    continue;
                }
                final double distance = foci.distance(index, x, y);
                final double magnitude = foci.magnitudeDistanceApproximate(index, x, y);
                exactNeeded |= finitePoint && (FieldMath.distanceNeedsExact(distance)
                        || magnitude == 0 && distance != 0);
                norm = Math.hypot(norm, magnitude);
                roundingSensitive |= FieldMath.isMagnitudeRoundingSensitive(magnitude)
                        || FieldMath.isMagnitudeRoundingSensitive(norm);
            }
            // Dividing by √1 is exact, so the norm comes through unchanged
            final double result = norm / Math.sqrt(divisor);
            if (exactNeeded || finitePoint && (!Double.isFinite(result) || result == 0 && norm != 0)) {
                return ExactFieldMath.quadraticMagnitudeRoot(foci, x, y, divisor);
            }
            return finitePoint && roundingSensitive && foci.tryConsumeExact()
                    ? ExactFieldMath.quadraticMagnitudeRoot(foci, x, y, divisor) : result;
        }
    }

    private static final class PotentialField implements DistanceField {
        private final FocusSet foci;

        PotentialField(final FocusSet foci) {
            this.foci = foci;
        }

        @Override
        public double value(final double x, final double y) {
            if (foci.activeCount() == 0) {
                return 0;
            }
            final boolean finitePoint = Double.isFinite(x) && Double.isFinite(y);
            final double[] terms = FieldMath.scratch(foci.size());
            boolean positiveInfinity = false;
            boolean negativeInfinity = false;
            boolean positiveTerm = false;
            boolean negativeTerm = false;
            boolean exactNeeded = false;
            boolean roundingSensitive = false;
            double scale = 0;
            for (int index = 0; index < foci.size(); index++) {
                terms[index] = 0;
                final double weight = foci.weight(index);
                if (weight == 0) {
                    continue;
                }
                final double distance = foci.distance(index, x, y);
                if (Double.isNaN(distance)) {
                    return Double.NaN;
                }
                if (distance == 0) {
                    positiveInfinity |= weight > 0;
                    negativeInfinity |= weight < 0;
                    continue;
                }
                if (FieldMath.distanceNeedsExact(distance)) {
                    exactNeeded |= finitePoint;
                    continue;
                }
                final double term = weight / distance;
                if (!Double.isFinite(term) || term == 0) {
                    exactNeeded |= finitePoint;
                    continue;
                }
                terms[index] = term;
                scale = Math.max(scale, Math.abs(term));
                positiveTerm |= term > 0;
                negativeTerm |= term < 0;
                roundingSensitive |= FieldMath.isMagnitudeRoundingSensitive(term);
            }
            if (positiveInfinity && negativeInfinity) {
                return Double.NaN;
            }
            if (positiveInfinity) {
                return Double.POSITIVE_INFINITY;
            }
            if (negativeInfinity) {
                return Double.NEGATIVE_INFINITY;
            }
            if (finitePoint && (exactNeeded
                    || roundingSensitive && foci.tryConsumeExact())) {
                return ExactFieldMath.potential(foci, x, y);
            }
            if (scale == 0) {
                return 0;
            }
            // From here the point is finite: at an infinite one every distance
            // is infinite, so no term survives and the scale stays zero.

            final FieldMath.CompensatedSum normalizedSum = new FieldMath.CompensatedSum();
            final FieldMath.CompensatedSum magnitudeSum = new FieldMath.CompensatedSum();
            int termCount = 0;
            for (int index = 0; index < foci.size(); index++) {
                final double term = terms[index];
                if (term == 0) {
                    continue;
                }
                final double normalizedTerm = term / scale;
                if (normalizedTerm == 0) {
                    return ExactFieldMath.potential(foci, x, y);
                }
                normalizedSum.add(normalizedTerm);
                magnitudeSum.add(Math.abs(normalizedTerm));
                termCount++;
            }
            final double normalized = normalizedSum.value();
            final double magnitude = magnitudeSum.value();
            final boolean illConditioned = positiveTerm && negativeTerm
                    && FieldMath.cancellationUncertain(normalized, magnitude,
                            termCount);
            if (illConditioned && foci.tryConsumeExact()) {
                return ExactFieldMath.potential(foci, x, y);
            }
            final double result = scale * normalized;
            return Double.isFinite(result) && (result != 0 || normalized == 0)
                    ? result : ExactFieldMath.potential(foci, x, y);
        }
    }

    private static final class GaussianField implements DistanceField {
        /**
         * What the terms have to add up to, relative to the heaviest weight or to 1, for the
         * rounding of a subnormal kernel or term to be lost among them.
         */
        private static final double PLAIN_SUM_LIMIT = 0x1.0p-1000;

        private final FocusSet foci;
        private final double sigma;
        private final double smallestPlainSum;

        GaussianField(final FocusSet foci, final double sigma) {
            this.foci = foci;
            this.sigma = sigma;
            smallestPlainSum = PLAIN_SUM_LIMIT * Math.max(1, foci.maximumAbsoluteWeight());
        }

        @Override
        public double value(final double x, final double y) {
            if (foci.activeCount() == 0) {
                return 0;
            }
            final boolean finitePoint = Double.isFinite(x) && Double.isFinite(y);
            final FieldMath.CompensatedSum sum = new FieldMath.CompensatedSum();
            final FieldMath.CompensatedSum magnitudes = new FieldMath.CompensatedSum();
            boolean positive = false;
            boolean negative = false;
            for (int index = 0; index < foci.size(); index++) {
                if (!foci.isActive(index)) {
                    continue;
                }
                final double distance = foci.distance(index, x, y);
                final double ratio = foci.distanceRatio(index, x, y, sigma);
                if (Double.isNaN(ratio)) {
                    return Double.NaN;
                }
                // The ratio is good even where the distance is too large for a double. A picture goes on
                // with it: a zero that had its sign from elsewhere could get a contour beside the others
                if (finitePoint && (FieldMath.isSubnormalDistance(distance)
                        || distance == Double.POSITIVE_INFINITY && !foci.isRendered())) {
                    return ExactFieldMath.gaussian(foci, x, y, sigma);
                }
                final double term = foci.weight(index) * Math.exp(-0.5 * ratio * ratio);
                positive |= term > 0;
                negative |= term < 0;
                magnitudes.add(Math.abs(term));
                sum.add(term);
            }
            final double result = sum.value();
            if (!finitePoint) {
                return result;
            }
            final double magnitude = magnitudes.value();
            // The rounding of its exponent takes some 12 of 53 bits off a kernel of 2^-1000. So
            // 24 are left if the terms cancel down to 2^-16 of their size, but not at 2^-24.
            // Terms too large to be added up without their signs make the magnitude a NaN
            if (!(magnitude >= smallestPlainSum)
                    || positive && negative && Math.abs(result) <= magnitude * 0x1.0p-16) {
                return foci.isRendered() ? relativeSum(x, y)
                        : ExactFieldMath.gaussian(foci, x, y, sigma);
            }
            return !Double.isFinite(result)
                    || FieldMath.isMagnitudeRoundingSensitive(magnitude) && foci.tryConsumeExact()
                    ? ExactFieldMath.gaussian(foci, x, y, sigma) : result;
        }

        /**
         * The sum for a picture where the terms nearly cancel or the kernels underflow. All that
         * shows of it far away from every focus is its sign, since contours of level 0 run where
         * that changes; with the exact evaluator those samples would take ten times as long as
         * the rest of a frame. So the terms are added up relative to the kernel of the nearest
         * focus. A sum too small for a double becomes a zero with its sign. Foci that cancel
         * everywhere are not in the set, so that is lost only right on a line where the nearest
         * terms cancel. With kernels so wide that what they differ by cancels as well, or is too
         * small for a double, the exact evaluator is asked after all.
         */
        private double relativeSum(final double x, final double y) {
            int nearest = -1;
            for (int index = 0; index < foci.size(); index++) {
                if (foci.isActive(index) && (nearest < 0
                        || foci.squaredRatioDifference(nearest, index, x, y, sigma) > 0)) {
                    nearest = index;
                }
            }
            final FieldMath.CompensatedSum sum = new FieldMath.CompensatedSum();
            double shortfall = 0;
            double shortfalls = 0;
            double magnitude = 0;
            for (int index = 0; index < foci.size(); index++) {
                if (foci.isActive(index)) {
                    final double weight = foci.weight(index);
                    final double difference = 0.5
                            * foci.squaredRatioDifference(nearest, index, x, y, sigma);
                    // In two halves: a large weight can make up for a kernel that underflows
                    final double half = Math.exp(0.5 * difference);
                    final double term = weight * half * half;
                    // Kernels much wider than the view are all nearly 1. Where the weights cancel, what
                    // the kernels fall short of it is all that is left, and rounding would take it
                    final boolean nearlyOne = difference > -0.5;
                    final double lacking = nearlyOne ? weight * Math.expm1(difference) : 0;
                    sum.add(nearlyOne ? weight : term);
                    shortfall += lacking;
                    shortfalls += Math.abs(lacking);
                    magnitude += Math.abs(term);
                }
            }
            final double relative = sum.value() + shortfall;
            final double ratio = foci.distanceRatio(nearest, x, y, sigma);
            final double exponent = -0.5 * ratio * ratio;
            // Of terms that underflow together no more than the sign can be drawn. That is in doubt
            // where what the kernels fall short of 1 has nearly cancelled, too
            final boolean drawn = FieldMath.expFromLog(Math.log(magnitude) + exponent) != 0;
            if (!Double.isFinite(relative)
                    || FieldMath.cancellationUncertain(relative, drawn ? magnitude : shortfalls,
                            foci.activeCount()) && foci.tryConsumeExact()) {
                return ExactFieldMath.gaussian(foci, x, y, sigma);
            }
            return Math.copySign(FieldMath.expFromLog(
                    Math.log(Math.abs(relative)) + exponent), relative);
        }
    }
}
