package nlipse.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import org.junit.jupiter.api.Test;

/**
 * The adaptive evaluators promise a result provably inside one binary64
 * rounding cell. That promise is checked here as strict bit equality with
 * 700-digit references on deliberately ill-conditioned inputs, which is what
 * exercises the per-call cancellation scales, the truncation contract of
 * DecimalMath.exp and the signed zeros of the far field.
 */
class ExactFieldMathDifferentialTest {
    private static final MathContext REFERENCE = new MathContext(700, RoundingMode.HALF_EVEN);

    @Test
    void algebraicEvaluatorsRoundExactly() {
        final Random random = new Random(0x4558414354414c47L);
        for (int sample = 0; sample < 60; sample++) {
            final List<Focus> foci = randomFoci(random, 2 + random.nextInt(5), -250, 250);
            final double x = randomFinite(random, -250, 250);
            final double y = randomFinite(random, -250, 250);
            final FocusSet set = FocusSet.from(foci);
            final String label = "sample " + sample;

            assertBits(signedSum(foci, x, y), ExactFieldMath.signedDistanceSum(set, x, y),
                    label + " signed sum");
            assertBits(hyperbola(foci, x, y), ExactFieldMath.hyperbola(set, x, y),
                    label + " hyperbola");
            if (set.activeCount() >= 2) {
                assertBits(range(foci, x, y), ExactFieldMath.range(set, x, y),
                        label + " range");
            }
            assertBits(potential(foci, x, y), ExactFieldMath.potential(set, x, y),
                    label + " potential");
        }
    }

    @Test
    void deliberateCancellationRoundsExactly() {
        final Random random = new Random(0x43414e43454c4c58L);
        for (int sample = 0; sample < 60; sample++) {
            final double firstDistance = positiveFinite(random, -200, 200);
            final double secondDistance = positiveFinite(random, -200, 200);
            final double firstWeight = randomFinite(random, -200, 200);
            final int cancelledBits = 8 + random.nextInt(50);
            final double perturbation = Math.scalb(1.0, -cancelledBits)
                    * (random.nextBoolean() ? 1 : -1);
            final double sumWeight = -firstWeight * firstDistance * (1 + perturbation)
                    / secondDistance;
            final double potentialWeight = -firstWeight / firstDistance * (1 + perturbation)
                    * secondDistance;
            if (!Double.isFinite(sumWeight) || sumWeight == 0
                    || !Double.isFinite(potentialWeight) || potentialWeight == 0) {
                continue;
            }
            final String label = "cancelled bits " + cancelledBits + " sample " + sample;

            final List<Focus> summed = List.of(new Focus(firstDistance, 0, firstWeight),
                    new Focus(secondDistance, 0, sumWeight));
            assertBits(signedSum(summed, 0, 0),
                    ExactFieldMath.signedDistanceSum(FocusSet.from(summed), 0, 0),
                    label + " signed sum");

            final List<Focus> inverse = List.of(new Focus(firstDistance, 0, firstWeight),
                    new Focus(secondDistance, 0, potentialWeight));
            assertBits(potential(inverse, 0, 0),
                    ExactFieldMath.potential(FocusSet.from(inverse), 0, 0),
                    label + " potential");

            final double sigma = positiveFinite(random, -4, 4);
            final List<Focus> kernels = List.of(new Focus(firstDistance, 0, firstWeight),
                    new Focus(firstDistance, 0, -firstWeight * (1 + perturbation)));
            // Far out the kernels underflow, and the reference's own truncated
            // exponentials cannot sign the zero: zeroSign does.
            assertRoundsTo(gaussian(kernels, 0, 0, sigma),
                    ExactFieldMath.gaussian(FocusSet.from(kernels), 0, 0, sigma),
                    zeroSign(kernels, 0, 0, sigma), label + " gaussian");
        }
    }

    @Test
    void transcendentalEvaluatorsRoundExactly() {
        final Random random = new Random(0x5452414e53434e44L);
        final double[] powers = {-3.5, -1.5, -0.25, 0, 0.25, 0.75, 1.5, 3.5};
        for (int sample = 0; sample < 40; sample++) {
            final List<Focus> foci = randomFoci(random, 2 + random.nextInt(4), -30, 30);
            final double x = randomFinite(random, -30, 30);
            final double y = randomFinite(random, -30, 30);
            final FocusSet set = FocusSet.from(foci);
            final String label = "sample " + sample;

            final double sigma = positiveFinite(random, -8, 8);
            assertRoundsTo(gaussian(foci, x, y, sigma), ExactFieldMath.gaussian(set, x, y, sigma),
                    zeroSign(foci, x, y, sigma), label + " gaussian");
            assertBits(cassini(foci, x, y),
                    ExactFieldMath.cassini(set, x, y), label + " cassini");

            final double power = powers[random.nextInt(powers.length)];
            assertBits(powerMean(foci, x, y, power),
                    ExactFieldMath.powerMean(set, x, y, power), label + " power " + power);

            final double temperature = positiveFinite(random, -8, 8);
            assertBits(smoothEnvelope(foci, x, y, temperature, true),
                    ExactFieldMath.smoothEnvelope(set, x, y, temperature, true),
                    label + " smooth nearest");
            assertBits(smoothEnvelope(foci, x, y, temperature, false),
                    ExactFieldMath.smoothEnvelope(set, x, y, temperature, false),
                    label + " smooth farthest");
        }
    }

    @Test
    void farFieldGaussianKeepsTheReferenceSignedZero() {
        final Random random = new Random(0x46415246494c4420L);
        for (int sample = 0; sample < 40; sample++) {
            final List<Focus> foci = new ArrayList<>();
            final int count = 1 + random.nextInt(4);
            for (int index = 0; index < count; index++) {
                foci.add(new Focus(-2 + 4 * random.nextDouble(), -2 + 4 * random.nextDouble(),
                        randomFinite(random, -20, 20)));
            }
            final double angle = 2 * Math.PI * random.nextDouble();
            final double radius = 45 + 25 * random.nextDouble();
            final double x = radius * Math.cos(angle);
            final double y = radius * Math.sin(angle);
            final double expected = gaussian(foci, x, y, 1);
            final double sign = zeroSign(foci, x, y, 1);
            final String label = "sample " + sample;

            assertRoundsTo(expected, ExactFieldMath.gaussian(FocusSet.from(foci), x, y, 1),
                    sign, label + " exact evaluator");
            assertRoundsTo(expected,
                    DistanceFields.create(CurveType.GAUSSIAN, foci, 1).value(x, y),
                    sign, label + " field");
            assertRoundsTo(expected, rendered(foci, 1).value(x, y), sign, label + " in a picture");

            foci.addFirst(new Focus(x / 3, y / 3, 1e-9));
            foci.addLast(new Focus(x / 3, y / 3, -1e-9));
            assertRoundsTo(expected, rendered(foci, 1).value(x, y), sign,
                    label + " in a picture with two nearer ones that cancel");
        }
    }

    /**
     * Radii from 1e2 to 1e200: past about 1e8 the primitive -½(d/σ)² errs by
     * more than 1, and past 1.9e154 its square overflows. Every sum here
     * underflows, so only the zero's sign is at stake.
     */
    @Test
    void extremeFarFieldGaussianZeroHasTheSignOfTheSum() {
        final Random random = new Random(0x455854524546L);
        for (int sample = 0; sample < 60; sample++) {
            final List<Focus> foci = new ArrayList<>();
            final int count = 1 + random.nextInt(4);
            for (int index = 0; index < count; index++) {
                foci.add(new Focus(-2 + 4 * random.nextDouble(), -2 + 4 * random.nextDouble(),
                        randomFinite(random, -20, 20)));
            }
            final double angle = 2 * Math.PI * random.nextDouble();
            final double radius = Math.pow(10, 2 + 198 * random.nextDouble());
            final double x = radius * Math.cos(angle);
            final double y = radius * Math.sin(angle);
            final double sign = zeroSign(foci, x, y, 1);
            final String label = "sample " + sample + " at radius " + radius;

            assertRoundsTo(0, ExactFieldMath.gaussian(FocusSet.from(foci), x, y, 1),
                    sign, label + " exact evaluator");
            assertRoundsTo(0, DistanceFields.create(CurveType.GAUSSIAN, foci, 1).value(x, y),
                    sign, label + " field");
            assertRoundsTo(0, rendered(foci, 1).value(x, y), sign, label + " in a picture");
        }
    }

    /**
     * Contours of level 0 follow the sign of zeros. Where a sum of weights is too large for a double,
     * a picture has it from the exact evaluator. Where a distance is, the terms are added up as they
     * are anywhere else.
     */
    @Test
    void aZeroInAPictureHasItsSignUpToTheEndsOfTheDoubleRange() {
        final Random random = new Random(0x454e4453L);
        for (int sample = 0; sample < 100; sample++) {
            final boolean heavy = sample % 2 == 0;
            final List<Focus> foci = new ArrayList<>();
            final int count = 1 + random.nextInt(4);
            for (int index = 0; index < count; index++) {
                foci.add(new Focus(-2 + 4 * random.nextDouble(), -2 + 4 * random.nextDouble(),
                        randomFinite(random, heavy ? 1023 : -20, heavy ? 1023 : 20)));
            }
            final double reach = heavy ? 60 : 1.5e308;
            final double x = Math.copySign(reach * (0.9 + 0.1 * random.nextDouble()), random.nextInt());
            final double y = Math.copySign(reach * (0.9 + 0.1 * random.nextDouble()), random.nextInt());
            assertRoundsTo(0, rendered(foci, 1).value(x, y), zeroSign(foci, x, y, 1),
                    "sample " + sample + " in a picture");
        }
    }

    /**
     * Where a distance is too large for a double, a sample has to get its sign in the same way as
     * those beside it, or a contour of level 0 follows that border. Kernels as wide as these are the
     * same 1 beside each other in double arithmetic, and there two ways easily disagree.
     */
    @Test
    void aPictureHasNoContourWhereDistancesGetTooLarge() {
        final List<Focus> foci = List.of(new Focus(1, 0, 1), new Focus(-1, 0.5, -1));
        for (final double sigma : new double[]{1, 1e155, 1e200, 1e305}) {
            final DistanceField field = rendered(foci, sigma);
            assertBits(field.value(-1.2e308, 1.2e308), field.value(-1.3e308, 1.3e308), "sigma " + sigma);
        }
    }

    /** A peak and a well can be further apart than the largest double, and the line between them is straight. */
    @Test
    void theNodalLineOfFociAtTheEndsOfTheDoubleRangeIsStraight() {
        for (final boolean flat : new boolean[]{false, true}) {
            final double far = flat ? 1.2e308 : 5e307;
            final double high = flat ? 5e307 : 1.2e308;
            final DistanceField field = rendered(List.of(new Focus(far, high, 1), new Focus(-far, -high, -1)), 1);
            for (int column = -7; column <= 7; column++) {
                for (int row = -7; row <= 7; row++) {
                    final int side = flat ? 12 * column + 5 * row : 5 * column + 12 * row;
                    assertBits(Math.copySign(0.0, side), field.value(column * 0x1p1021, row * 0x1p1021),
                            "column " + column + " row " + row + (flat ? " flat" : " steep"));
                }
            }
        }
    }

    /**
     * Kernels much wider than the view are all nearly 1. Where the weights add up to 0, the field is
     * what they differ by, and in an ordinary sum that is lost: a picture has it to 12 digits. In the
     * field of a square of peaks and wells that cancels as well, and fewer of them are left.
     */
    @Test
    void whatWideKernelsDifferByIsKeptInAPicture() {
        final Random random = new Random(0x57494445L);
        for (int sample = 0; sample < 200; sample++) {
            final double sigma = positiveFinite(random, 12, new int[]{16, 60, 500}[sample % 3]);
            final List<Focus> foci = new ArrayList<>();
            int eighths = 0;
            for (int index = 0; index < 3; index++) {
                final int weight = random.nextInt(-8, 9);
                foci.add(new Focus(4 * random.nextDouble() - 2, 4 * random.nextDouble() - 2, weight / 8.0));
                eighths += weight;
            }
            foci.add(new Focus(4 * random.nextDouble() - 2, 4 * random.nextDouble() - 2, -eighths / 8.0));
            final double x = 6 * random.nextDouble() - 3;
            final double y = 6 * random.nextDouble() - 3;
            for (final List<Focus> example : List.of(foci, square(random))) {
                assertEquals(ExactFieldMath.gaussian(FocusSet.from(example), x, y, sigma),
                        rendered(example, sigma).value(x, y), 1e-12 / sigma / sigma,
                        "sample " + sample + ", " + example);
            }
        }
    }

    /**
     * With kernels wide enough rounding leaves nothing of the field of such a square but its own
     * errors. Far out, where a contour of level 0 follows the sign of the zeros, those must not pass
     * for it: a picture asks for the sign, and is marked if it has nothing left to ask with.
     */
    @Test
    void aPictureAsksForASignThatRoundingHasTaken() {
        final Random random = new Random(0x53515541L);
        int marked = 0;
        for (int sample = 0; sample < 100; sample++) {
            final List<Focus> foci = square(random);
            final double sigma = positiveFinite(random, 1, sample % 2 == 0 ? 60 : 1000);
            final double angle = 2 * Math.PI * random.nextDouble();
            final double radius = sigma * (40 + 20 * random.nextDouble());
            final double x = radius * Math.cos(angle);
            final double y = radius * Math.sin(angle);
            final double sign = zeroSign(foci, x, y, sigma);
            final String label = "sample " + sample + " of width " + sigma;
            assertRoundsTo(0, DistanceFields.create(CurveType.GAUSSIAN, foci, sigma,
                    ExactBudget.limited(1)).value(x, y), sign, label);
            final ExactBudget spent = ExactBudget.limited(0);
            final double drawn = DistanceFields.create(CurveType.GAUSSIAN, foci, sigma, spent).value(x, y);
            if (spent.exhausted()) {
                marked++;
            } else {
                assertRoundsTo(0, drawn, sign, label + " without an allowance");
            }
        }
        assertTrue(marked > 50 && marked < 90, marked + " of 100 values were marked");
    }

    /**
     * Where the kernels underflow, a picture adds the terms up relative to the nearest focus,
     * without an exact evaluation. The points lie where some of the values can still be
     * represented, and weights from 1e-60 to 1e60 make up for kernels that cannot.
     */
    @Test
    void aGaussianTailInAPictureHasTheErrorOfAnOrdinarySum() {
        final Random random = new Random(0x5441494cL);
        int representable = 0;
        for (int sample = 0; sample < 400; sample++) {
            final double sigma = positiveFinite(random, -30, 30);
            final List<Focus> foci = new ArrayList<>();
            final List<Focus> magnitudes = new ArrayList<>();
            final int count = 1 + random.nextInt(4);
            for (int index = 0; index < count; index++) {
                final double weight = randomFinite(random, sample % 2 == 0 ? -2 : -200, sample % 2 == 0 ? 2 : 200);
                foci.add(new Focus(sigma * (4 * random.nextDouble() - 2), sigma * (4 * random.nextDouble() - 2), weight));
                magnitudes.add(new Focus(foci.get(index).x(), foci.get(index).y(), Math.abs(weight)));
            }
            final double angle = 2 * Math.PI * random.nextDouble();
            final double radius = sigma * (35 + 6 * random.nextDouble());
            final double x = radius * Math.cos(angle);
            final double y = radius * Math.sin(angle);
            final double expected = ExactFieldMath.gaussian(FocusSet.from(foci), x, y, sigma);
            final double terms = ExactFieldMath.gaussian(FocusSet.from(magnitudes), x, y, sigma);
            assertEquals(expected, rendered(foci, sigma).value(x, y),
                    1e-11 * terms + 2 * Double.MIN_VALUE, "sample " + sample);
            representable += expected != 0 ? 1 : 0;
        }
        assertTrue(representable > 100, representable + " values were not 0");
    }

    /**
     * Far away the rounding of its exponent costs a kernel up to 12 bits. What two nearly
     * cancelling ones left could have 18 good bits, and nothing said so.
     */
    @Test
    void nearlyCancellingKernelsKeepTheirBitsOrAreMarked() {
        final Random random = new Random(0x50414952L);
        int marked = 0;
        for (int sample = 0; sample < 300; sample++) {
            final double angle = 2 * Math.PI * random.nextDouble();
            final double radius = 25 + 11 * random.nextDouble();
            final double x = radius * Math.cos(angle);
            final double y = radius * Math.sin(angle);
            final double nearX = random.nextDouble() - 0.5;
            final double nearY = random.nextDouble() - 0.5;
            final double lead = (Math.pow(x - nearX, 2) + Math.pow(y - nearY, 2) - x * x - y * y) / 2;
            final double left = Math.scalb(1 + random.nextDouble(), -5 - random.nextInt(25));
            final List<Focus> foci = List.of(new Focus(0, 0, 1),
                    new Focus(nearX, nearY, -Math.exp(lead) * (1 + left)));
            final double expected = ExactFieldMath.gaussian(FocusSet.from(foci), x, y, 1);
            final double tolerance = 0x1.0p-24 * Math.abs(expected);
            assertEquals(expected, DistanceFields.create(CurveType.GAUSSIAN, foci, 1).value(x, y),
                    tolerance, "sample " + sample);
            final ExactBudget budget = ExactBudget.limited(0);
            final double drawn = DistanceFields.create(CurveType.GAUSSIAN, foci, 1, budget).value(x, y);
            if (budget.exhausted()) {
                marked++;
            } else {
                assertEquals(expected, drawn, tolerance, "sample " + sample + " in a picture");
            }
        }
        assertTrue(marked > 20 && marked < 150, marked + " of 300 values were marked");
    }

    /** The sizes of these terms add up to more than the largest double, while the sum itself is small. */
    @Test
    void theHeaviestKernelsMayCancelAsWell() {
        final List<Focus> foci = List.of(new Focus(-1, 0, 1.7e308), new Focus(1, 0, -1.7e308));
        for (final double x : new double[]{-1e-3, -1e-12, 1e-16}) {
            final double expected = gaussian(foci, x, 0.3, 1);
            assertBits(expected, DistanceFields.create(CurveType.GAUSSIAN, foci, 1).value(x, 0.3), "at " + x);
            final ExactBudget budget = ExactBudget.limited(1);
            final DistanceField field = DistanceFields.create(CurveType.GAUSSIAN, foci, 1, budget);
            assertBits(expected, field.value(x, 0.3), "in a picture at " + x);
            assertEquals(expected, field.value(x, 0.3), 1e-15 * 1.7e308, "without an allowance at " + x);
            assertTrue(budget.exhausted(), "marked at " + x);
        }
    }

    /** Values in random order, some of them equal, whether by equal or by different foci. */
    @Test
    void aHyperbolaOfManyFociRoundsExactly() {
        final Random random = new Random(0x48595045L);
        for (int sample = 0; sample < 25; sample++) {
            final List<Focus> foci = new ArrayList<>(randomFoci(random, 12, -3, 3));
            foci.addAll(foci.subList(0, 4));
            for (int index = 1; index <= 6; index++) {
                foci.add(new Focus(1 + 3 * index, 2 - 4 * index, 6.0 / index)); // each 30 from (1, 2)
            }
            java.util.Collections.shuffle(foci, random);
            assertBits(hyperbola(foci, 1, 2), ExactFieldMath.hyperbola(FocusSet.from(foci), 1, 2),
                    "sample " + sample);
        }
        // Distances that differ by 1e-42 to 1e-40, which the first rung resolves, or by 1e-62 to
        // 1e-60, where it has the same midpoint for all of them and only the bound tells
        for (int sample = 0; sample < 10; sample++) {
            final double weight = 0.5 + random.nextDouble();
            final double offset = sample % 2 == 0 ? 3e-20 : 3e-30;
            final List<Focus> close = List.of(new Focus(1, 0, weight),
                    new Focus(1, offset * random.nextDouble(), weight),
                    new Focus(1, -offset * random.nextDouble(), weight));
            assertBits(hyperbola(close, 0, 0), ExactFieldMath.hyperbola(FocusSet.from(close), 0, 0),
                    "close sample " + sample);
        }
    }

    /** Even beside the kernel of the nearest focus that of a heavy one can underflow. */
    @Test
    void aHeavyFocusFurtherAwayDecidesTheSignInAPicture() {
        // 1e-300 e^-800 against 1e300 e^-1800
        final List<Focus> foci = List.of(new Focus(40, 0, 1e-300), new Focus(-60, 0, -1e300));
        assertBits(-0.0, ExactFieldMath.gaussian(FocusSet.from(foci), 0, 0, 1), "exact evaluator");
        assertBits(-0.0, rendered(foci, 1).value(0, 0), "in a picture");
    }

    /**
     * Nearly cancelling terms are resolved exactly within the allowance, near the foci as well
     * as where the kernels underflow. The second pair even adds up to 0 in double arithmetic.
     */
    @Test
    void cancellingTermsInAPictureSpendTheAllowance() {
        for (final double shift : new double[]{1e-9, 1e-20}) {
            final List<Focus> foci = List.of(new Focus(0, 0, 1), new Focus(shift, 0, -1));
            for (final double x : new double[]{3, 37.3}) {
                final double expected = gaussian(foci, x, 0, 1);
                final String label = "shifted by " + shift + ", at " + x;
                final ExactBudget budget = ExactBudget.limited(1);
                final DistanceField field = DistanceFields.create(CurveType.GAUSSIAN, foci, 1, budget);
                assertBits(expected, field.value(x, 0), label);
                assertEquals(1, budget.spent(), label);
                assertEquals(expected, field.value(x, 0), 1e-15 * Math.exp(-x * x / 2), label);
                assertTrue(budget.exhausted(), label);
            }
        }

        // Midway between two foci neither is the nearer one, and that is an ordinary cancellation
        final List<Focus> pair = List.of(new Focus(-1, 0, 1), new Focus(1, 0, -1));
        final ExactBudget midway = ExactBudget.limited(1);
        assertBits(0.0, DistanceFields.create(CurveType.GAUSSIAN, pair, 1, midway).value(0, 0), "midway");
        assertEquals(1, midway.spent());

        // On the nodal line where the terms themselves are too small there is nothing to resolve
        final ExactBudget unspent = ExactBudget.limited(1);
        assertBits(0.0, DistanceFields.create(CurveType.GAUSSIAN, pair, 1, unspent).value(0, 100),
                "far out on the nodal line");
        assertEquals(0, unspent.spent());
    }

    /** Peaks and wells in turn at the corners of a square around the origin, turned by any angle. */
    private static List<Focus> square(final Random random) {
        final double a = 4 * random.nextDouble() - 2;
        final double b = 4 * random.nextDouble() - 2;
        return List.of(new Focus(a, b, 1), new Focus(-b, a, -1), new Focus(-a, -b, 1), new Focus(b, -a, -1));
    }

    /** The field as a picture samples it, here without any exact evaluation to spend. */
    private static DistanceField rendered(final List<Focus> foci, final double sigma) {
        return DistanceFields.create(CurveType.GAUSSIAN, foci, sigma, ExactBudget.limited(0));
    }

    /**
     * The sign of a Gaussian sum, which the zero must carry that it rounds to: that of the sum
     * relative to the kernel of the nearest point, for far out the reference's own exponentials
     * truncate to an unsigned decimal zero. Terms at one exact squared distance share their kernel,
     * so their weights are added first: a pair that cancels exactly leaves nothing to sign the zero.
     */
    private static double zeroSign(final List<Focus> foci, final double x, final double y,
            final double sigma) {
        final TreeMap<BigDecimal, BigDecimal> weights = new TreeMap<>();
        for (final Focus focus : foci) {
            final BigDecimal dx = decimal(x).subtract(decimal(focus.x()));
            final BigDecimal dy = decimal(y).subtract(decimal(focus.y()));
            weights.merge(dx.multiply(dx).add(dy.multiply(dy)), decimal(focus.weight()), BigDecimal::add);
        }
        weights.values().removeIf(weight -> weight.signum() == 0);
        final BigDecimal twoSigmaSquared = decimal(sigma).pow(2).multiply(BigDecimal.TWO);
        BigDecimal sum = BigDecimal.ZERO;
        for (final Map.Entry<BigDecimal, BigDecimal> term : weights.entrySet()) {
            final BigDecimal exponent = weights.firstKey().subtract(term.getKey())
                    .divide(twoSigmaSquared, REFERENCE);
            sum = sum.add(term.getValue().multiply(DecimalMath.exp(exponent, REFERENCE)), REFERENCE);
        }
        return sum.signum();
    }

    private static void assertRoundsTo(final double expected, final double actual,
            final double zeroSign, final String label) {
        assertBits(expected != 0 ? expected : Math.copySign(0.0, zeroSign), actual, label);
    }

    private static double signedSum(final List<Focus> foci, final double x, final double y) {
        BigDecimal sum = BigDecimal.ZERO;
        for (final Focus focus : foci) {
            sum = sum.add(distance(x, y, focus).multiply(decimal(focus.weight()), REFERENCE),
                    REFERENCE);
        }
        return sum.doubleValue();
    }

    private static double hyperbola(final List<Focus> foci, final double x, final double y) {
        final int size = foci.size();
        final BigDecimal[] values = new BigDecimal[size];
        for (int index = 0; index < size; index++) {
            values[index] = distance(x, y, foci.get(index))
                    .multiply(decimal(foci.get(index).weight()), REFERENCE);
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (int first = 0; first < size; first++) {
            for (int second = 0; second < first; second++) {
                sum = sum.add(values[first].subtract(values[second], REFERENCE).abs(), REFERENCE);
            }
        }
        return sum.multiply(BigDecimal.TWO, REFERENCE)
                .divide(BigDecimal.valueOf((long) size * (size - 1)), REFERENCE).doubleValue();
    }

    private static double range(final List<Focus> foci, final double x, final double y) {
        BigDecimal minimum = null;
        BigDecimal maximum = null;
        for (final BigDecimal value : magnitudes(foci, x, y)) {
            minimum = minimum == null || value.compareTo(minimum) < 0 ? value : minimum;
            maximum = maximum == null || value.compareTo(maximum) > 0 ? value : maximum;
        }
        return maximum.subtract(minimum, REFERENCE).doubleValue();
    }

    private static double potential(final List<Focus> foci, final double x, final double y) {
        BigDecimal sum = BigDecimal.ZERO;
        for (final Focus focus : foci) {
            if (focus.weight() != 0) {
                sum = sum.add(decimal(focus.weight()).divide(distance(x, y, focus), REFERENCE),
                        REFERENCE);
            }
        }
        return sum.doubleValue();
    }

    private static double gaussian(final List<Focus> foci, final double x, final double y,
            final double sigma) {
        final BigDecimal denominator = decimal(sigma).multiply(decimal(sigma), REFERENCE)
                .multiply(BigDecimal.TWO, REFERENCE);
        BigDecimal sum = BigDecimal.ZERO;
        for (final Focus focus : foci) {
            if (focus.weight() == 0) {
                continue;
            }
            final BigDecimal distance = distance(x, y, focus);
            final BigDecimal exponent = distance.multiply(distance, REFERENCE)
                    .divide(denominator, REFERENCE).negate();
            sum = sum.add(decimal(focus.weight())
                    .multiply(DecimalMath.exp(exponent, REFERENCE), REFERENCE), REFERENCE);
        }
        return sum.doubleValue();
    }

    private static double cassini(final List<Focus> foci, final double x, final double y) {
        BigDecimal sum = BigDecimal.ZERO;
        for (final Focus focus : foci) {
            if (focus.weight() != 0) {
                sum = sum.add(decimal(focus.weight())
                        .multiply(DecimalMath.log(distance(x, y, focus), REFERENCE), REFERENCE),
                        REFERENCE);
            }
        }
        return DecimalMath.exp(sum, REFERENCE).doubleValue();
    }

    private static double powerMean(final List<Focus> foci, final double x, final double y,
            final double power) {
        final List<BigDecimal> logs = new ArrayList<>();
        for (final BigDecimal value : magnitudes(foci, x, y)) {
            logs.add(DecimalMath.log(value, REFERENCE));
        }
        final BigDecimal count = BigDecimal.valueOf(logs.size());
        if (power == 0) {
            BigDecimal sum = BigDecimal.ZERO;
            for (final BigDecimal logarithm : logs) {
                sum = sum.add(logarithm, REFERENCE);
            }
            return DecimalMath.exp(sum.divide(count, REFERENCE), REFERENCE).doubleValue();
        }
        final BigDecimal exponent = decimal(power);
        BigDecimal anchor = logs.getFirst();
        for (final BigDecimal logarithm : logs) {
            if (power > 0 ? logarithm.compareTo(anchor) > 0 : logarithm.compareTo(anchor) < 0) {
                anchor = logarithm;
            }
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (final BigDecimal logarithm : logs) {
            sum = sum.add(DecimalMath.exp(
                    exponent.multiply(logarithm.subtract(anchor, REFERENCE), REFERENCE),
                    REFERENCE), REFERENCE);
        }
        final BigDecimal result = anchor.add(DecimalMath.log(sum.divide(count, REFERENCE),
                REFERENCE).divide(exponent, REFERENCE), REFERENCE);
        return DecimalMath.exp(result, REFERENCE).doubleValue();
    }

    private static double smoothEnvelope(final List<Focus> foci, final double x,
            final double y, final double temperature, final boolean nearest) {
        final List<BigDecimal> values = magnitudes(foci, x, y);
        final BigDecimal tau = decimal(temperature);
        BigDecimal anchor = values.getFirst();
        for (final BigDecimal value : values) {
            if (nearest ? value.compareTo(anchor) < 0 : value.compareTo(anchor) > 0) {
                anchor = value;
            }
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (final BigDecimal value : values) {
            final BigDecimal argument = nearest
                    ? anchor.subtract(value, REFERENCE).divide(tau, REFERENCE)
                    : value.subtract(anchor, REFERENCE).divide(tau, REFERENCE);
            sum = sum.add(DecimalMath.exp(argument, REFERENCE), REFERENCE);
        }
        final BigDecimal correction = tau.multiply(DecimalMath.log(
                sum.divide(BigDecimal.valueOf(values.size()), REFERENCE), REFERENCE), REFERENCE);
        return (nearest ? anchor.subtract(correction, REFERENCE)
                : anchor.add(correction, REFERENCE)).doubleValue();
    }

    private static List<BigDecimal> magnitudes(final List<Focus> foci, final double x,
            final double y) {
        final List<BigDecimal> values = new ArrayList<>();
        for (final Focus focus : foci) {
            if (focus.weight() != 0) {
                values.add(distance(x, y, focus)
                        .multiply(decimal(Math.abs(focus.weight())), REFERENCE));
            }
        }
        return values;
    }

    private static BigDecimal distance(final double x, final double y, final Focus focus) {
        final BigDecimal dx = decimal(x).subtract(decimal(focus.x()), REFERENCE);
        final BigDecimal dy = decimal(y).subtract(decimal(focus.y()), REFERENCE);
        return dx.multiply(dx, REFERENCE).add(dy.multiply(dy, REFERENCE), REFERENCE)
                .sqrt(REFERENCE);
    }

    private static BigDecimal decimal(final double value) {
        return new BigDecimal(value);
    }

    private static List<Focus> randomFoci(final Random random, final int count,
            final int minimumExponent, final int maximumExponent) {
        final List<Focus> foci = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            foci.add(new Focus(randomFinite(random, minimumExponent, maximumExponent),
                    randomFinite(random, minimumExponent, maximumExponent),
                    randomFinite(random, minimumExponent, maximumExponent)));
        }
        return List.copyOf(foci);
    }

    private static double positiveFinite(final Random random, final int minimumExponent,
            final int maximumExponent) {
        return Math.abs(randomFinite(random, minimumExponent, maximumExponent));
    }

    private static double randomFinite(final Random random, final int minimumExponent,
            final int maximumExponent) {
        final int exponent = minimumExponent
                + random.nextInt(maximumExponent - minimumExponent + 1);
        final double mantissa = 0.5 + 0.5 * random.nextDouble();
        return Math.copySign(Math.scalb(mantissa, exponent), random.nextBoolean() ? 1 : -1);
    }

    private static void assertBits(final double expected, final double actual,
            final String label) {
        assertEquals(Double.doubleToLongBits(expected), Double.doubleToLongBits(actual),
                () -> label + ": expected " + expected + " but was " + actual);
    }
}
