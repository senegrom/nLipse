package nlipse.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import nlipse.geometry.Point2;
import nlipse.math.DistanceField;

class MarchingSquaresTest {
    private static final double EPSILON = 1e-12;

    @Test
    void tracesStraightVerticalContour() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final DistanceField field = (x, y) -> x;
        final FieldGrid grid = FieldGrid.sample(field, viewport, 3, 3, 1, CancellationToken.NONE);
        final List<double[]> segments = new ArrayList<>();

        final int count = SingleLevelTrace.trace(grid, field, viewport, 0,
                CancellationToken.NONE,
                (x1, y1, x2, y2) -> segments.add(new double[]{x1, y1, x2, y2}));

        assertEquals(2, count);
        for (final double[] segment : segments) {
            assertEquals(1, segment[0], EPSILON);
            assertEquals(1, segment[2], EPSILON);
        }
    }

    @Test
    void tracesSortedLevelsInOneGridPass() {
        final Viewport viewport = new Viewport(-2, 2, -1, 1);
        final DistanceField field = (x, y) -> x;
        final FieldGrid grid = FieldGrid.sample(field, viewport, 5, 3, 1, CancellationToken.NONE);
        final double[] levels = {-1, 0, 1};

        final int[] counts = new int[levels.length];
        MarchingSquares.traceLevels(grid, field, viewport, levels,
                CancellationToken.NONE, (levelIndex, x1, y1, x2, y2) -> counts[levelIndex]++);

        assertArrayEquals(new int[]{2, 2, 2}, counts);
        assertThrows(IllegalArgumentException.class, () -> MarchingSquares.traceLevels(
                grid, field, viewport, new double[]{1, 0}, CancellationToken.NONE,
                (levelIndex, x1, y1, x2, y2) -> { }));
    }

    /** A Gaussian underflows far away from its foci, and zeros with a sign are all that is left of it. */
    @Test
    void signsOfZerosTellWhereTheFieldPassesThroughZero() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        for (final int step : new int[]{1, 4}) {
            final List<Double> crossings = new ArrayList<>();
            final DistanceField line = (x, y) -> x < 0.3 ? 0.0 : -0.0;
            SingleLevelTrace.trace(FieldGrid.sample(line, viewport, 9, 9, step, CancellationToken.NONE),
                    line, viewport, 0, CancellationToken.NONE, (x1, y1, x2, y2) -> {
                        crossings.add(x1);
                        crossings.add(x2);
                    });
            assertEquals(2 * 8 / step, crossings.size());
            for (final double crossing : crossings) {
                assertEquals(viewport.pixelX(0.3, 9), crossing, 0.04, "step " + step);
            }

            // Below 0 on both sides, although too small for a double on one of them
            final DistanceField below = (x, y) -> x < 0.3 ? -1 : -0.0;
            assertEquals(0, SingleLevelTrace.trace(FieldGrid.sample(below, viewport, 9, 9, step,
                    CancellationToken.NONE), below, viewport, 0, CancellationToken.NONE,
                    (x1, y1, x2, y2) -> { }));
        }
    }

    /**
     * A straight line through two values misses the zero between them if the field also falls by a
     * factor from one to the next: at a steepness of 30 by up to 0.8 pixels.
     */
    @Test
    void levelZeroIsFoundWhereAFieldFallsSteeply() {
        // Between the outermost samples, too, which have a neighbour on one side only
        for (final double zero : new double[]{-0.9, 0.3, 0.8}) {
            for (final double steepness : new double[]{-30, -2, 0, 2, 30}) {
                assertCrossedAt(zero, 1e-9, 0, (x, y) -> (zero - x) * Math.exp(-steepness * x));
            }
        }
        // Here the values to the right of it are too small for a double
        assertCrossedAt(0.3, 0.01, 0, (x, y) -> (0.3 - x) * Math.exp(-3000 * (x + 0.1)));
    }

    /**
     * So it does at any other level, here by up to 0.8 pixels: in a peak seen from far away, and
     * beside it a well that is felt from 0.1 on.
     */
    @Test
    void everyLevelIsFoundWhereAFieldFallsSteeply() {
        for (int index = 0; index < 80; index++) {
            final double steepness = (index % 2 == 0 ? 1 : -1) * (3 + index * 0.47);
            final DistanceField peak = (x, y) -> Math.exp(-steepness * x);
            final DistanceField pair = (x, y) -> Math.exp(-steepness * (x - 0.1)) - Math.exp(2 * steepness * (x - 0.1));
            for (final double x : new double[]{-0.7, -0.4, 0.05, 0.2, 0.6}) {
                assertCrossedAt(x, 1e-6, peak.value(x, 0), peak);
                assertCrossedAt(x, 1e-6, pair.value(x, 0), pair);
            }
            // Between the outermost samples only a single exponential is told by the three that are left
            assertCrossedAt(-0.9, 1e-6, peak.value(-0.9, 0), peak);
            assertCrossedAt(0.8, 1e-6, peak.value(0.8, 0), peak);
        }
        // Between a ridge at 0 and a valley at 0.25 there is no such pair, and one exponential is left
        final DistanceField ridge = (x, y) -> x <= 0 ? Math.exp(0.4 * x)
                : x <= 0.25 ? Math.pow(0.3, 4 * x) : 0.3 + 0.2 * (x - 0.25);
        assertCrossedAt(0.1, 1e-6, ridge.value(0.1, 0), ridge);
    }

    private static void assertCrossedAt(final double x, final double tolerance, final double level,
            final DistanceField field) {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final List<Double> crossings = new ArrayList<>();
        SingleLevelTrace.trace(FieldGrid.sample(field, viewport, 9, 9, 1, CancellationToken.NONE),
                field, viewport, level, CancellationToken.NONE, (x1, y1, x2, y2) -> {
                    crossings.add(x1);
                    crossings.add(x2);
                });
        assertEquals(2 * 8, crossings.size());
        for (final double crossing : crossings) {
            assertEquals(viewport.pixelX(x, 9), crossing, tolerance, "level " + level + " at " + x);
        }
    }

    /** Two cells must agree on where the edge between them is crossed, or the line would break there. */
    @Test
    void aLevelCrossesAnEdgeInOnePlace() {
        final Random random = new Random(0x45444745L);
        final Viewport viewport = new Viewport(0, 11, 0, 11);
        for (int sample = 0; sample < 400; sample++) {
            final double[] values = new double[12 * 12];
            final int exponents = new int[]{4, 60, 2000, 60}[sample % 4];
            for (int index = 0; index < values.length; index++) {
                values[index] = Math.scalb(random.nextDouble() - 0.5, random.nextInt(exponents) - exponents / 2);
                if (sample % 4 == 3 && random.nextBoolean()) {
                    // Many neighbours that differ in their sign only
                    values[index] = Math.signum(values[index]);
                }
            }
            final double level = sample % 8 < 4 ? 0 : values[0] * 0.7;
            final Map<Point2, Integer> ends = new HashMap<>();
            SingleLevelTrace.trace(FieldGrid.fromFullResolutionValues(viewport, 12, 12, values, CancellationToken.NONE),
                    (x, y) -> 0, viewport, level, CancellationToken.NONE, (x1, y1, x2, y2) -> {
                        ends.merge(new Point2(rounded(x1), rounded(y1)), 1, Integer::sum);
                        ends.merge(new Point2(rounded(x2), rounded(y2)), 1, Integer::sum);
                    });
            for (final Map.Entry<Point2, Integer> end : ends.entrySet()) {
                final double x = end.getKey().x();
                final double y = end.getKey().y();
                final boolean onRow = y == Math.rint(y);
                final String label = "sample " + sample + ": " + end;
                assertTrue(onRow || x == Math.rint(x), label);
                assertTrue(x >= 0 && x <= 11 && y >= 0 && y <= 11, label);
                // At a sample itself up to four edges are crossed
                if (!onRow || x != Math.rint(x)) {
                    final double across = onRow ? y : x;
                    assertEquals(across == 0 || across == 11 ? 1 : 2, end.getValue(), label);
                }
            }
        }
    }

    private static double rounded(final double coordinate) {
        return Math.rint(coordinate * 1e6) / 1e6;
    }

    @Test
    void interpolatesAcrossAnOverflowingValueSpan() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final DistanceField field = (x, y) -> x < 0 ? -Double.MAX_VALUE : Double.MAX_VALUE;
        final FieldGrid grid = FieldGrid.sample(field, viewport, 2, 2, 1,
                CancellationToken.NONE);
        final List<double[]> segments = new ArrayList<>();

        final int count = SingleLevelTrace.trace(grid, field, viewport,
                -Double.MAX_VALUE / 2, CancellationToken.NONE,
                (x1, y1, x2, y2) -> segments.add(new double[]{x1, y1, x2, y2}));

        assertEquals(1, count);
        assertEquals(0.25, segments.getFirst()[0], EPSILON);
        assertEquals(0.25, segments.getFirst()[2], EPSILON);
    }

    @Test
    void derivedPreviewUsesFullGridForAdaptiveSamples() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        final DistanceField field = (x, y) -> {
            calls.incrementAndGet();
            return 0.3 - x * x - y * y;
        };
        final FieldGrid full = FieldGrid.sample(field, viewport, 5, 5, 1,
                CancellationToken.NONE);
        final FieldGrid coarse = full.coarsen(4, viewport);
        calls.set(0);

        final int count = SingleLevelTrace.trace(coarse, field, viewport, 0,
                CancellationToken.NONE, (x1, y1, x2, y2) -> { });

        assertTrue(count > 0);
        assertEquals(0, calls.get());
    }

    @Test
    void asymptoticDeciderAvoidsCentreEvaluationWhenDeterminantIsNonZero() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        final DistanceField field = (x, y) -> {
            calls.incrementAndGet();
            return x * y + 0.1;
        };
        final FieldGrid grid = FieldGrid.sample(field, viewport, 2, 2, 1,
                CancellationToken.NONE);
        calls.set(0);

        final int count = SingleLevelTrace.trace(grid, field, viewport, 0,
                CancellationToken.NONE, (x1, y1, x2, y2) -> { });

        assertEquals(2, count);
        assertEquals(0, calls.get());
    }

    @Test
    void asymptoticDeciderChoosesTheBilinearConnectivity() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final DistanceField field = (x, y) -> x * y + 0.5;
        final FieldGrid grid = FieldGrid.sample(field, viewport, 2, 2, 1,
                CancellationToken.NONE);
        final List<double[]> segments = new ArrayList<>();

        final int count = SingleLevelTrace.trace(grid, field, viewport, 0,
                CancellationToken.NONE,
                (x1, y1, x2, y2) -> segments.add(new double[]{x1, y1, x2, y2}));

        assertEquals(2, count);
        assertTrue(segments.stream().anyMatch(segment -> connectsTopAndLeft(segment)));
        assertTrue(segments.stream().anyMatch(segment -> connectsRightAndBottom(segment)));
    }

    @Test
    void asymptoticDeciderHandlesOppositeExtremeFiniteValuesWithoutFallback() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        final DistanceField field = (x, y) -> {
            calls.incrementAndGet();
            return x * y < 0 ? Double.MAX_VALUE : -Double.MAX_VALUE;
        };
        final FieldGrid grid = FieldGrid.sample(field, viewport, 2, 2, 1,
                CancellationToken.NONE);
        calls.set(0);

        final int count = SingleLevelTrace.trace(grid, field, viewport,
                Double.MAX_VALUE / 2, CancellationToken.NONE,
                (x1, y1, x2, y2) -> { });

        assertEquals(2, count);
        assertEquals(0, calls.get());
    }

    @Test
    void exactAsymptoticTieFallsBackToOneCentreEvaluation() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        final DistanceField field = (x, y) -> {
            calls.incrementAndGet();
            return x * y;
        };
        final FieldGrid grid = FieldGrid.sample(field, viewport, 2, 2, 1,
                CancellationToken.NONE);
        calls.set(0);

        final int count = SingleLevelTrace.trace(grid, field, viewport, 0,
                CancellationToken.NONE, (x1, y1, x2, y2) -> { });

        assertEquals(2, count);
        assertEquals(1, calls.get());
    }

    @Test
    void coarsePreviewAdaptivelyFindsHiddenCentralLoop() {
        final Viewport viewport = new Viewport(-1, 1, -1, 1);
        final DistanceField field = (x, y) -> 0.3 - x * x - y * y;
        final FieldGrid grid = FieldGrid.sample(field, viewport, 5, 5, 4, CancellationToken.NONE);

        final int count = SingleLevelTrace.trace(grid, field, viewport, 0,
                CancellationToken.NONE, (x1, y1, x2, y2) -> { });

        assertTrue(count > 0);
    }
    private static boolean connectsTopAndLeft(final double[] segment) {
        return (isTop(segment[0], segment[1]) && isLeft(segment[2], segment[3]))
                || (isTop(segment[2], segment[3]) && isLeft(segment[0], segment[1]));
    }

    private static boolean connectsRightAndBottom(final double[] segment) {
        return (isRight(segment[0], segment[1]) && isBottom(segment[2], segment[3]))
                || (isRight(segment[2], segment[3]) && isBottom(segment[0], segment[1]));
    }

    private static boolean isTop(final double x, final double y) {
        return x >= 0 && x <= 1 && Math.abs(y) <= EPSILON;
    }

    private static boolean isBottom(final double x, final double y) {
        return x >= 0 && x <= 1 && Math.abs(y - 1) <= EPSILON;
    }

    private static boolean isLeft(final double x, final double y) {
        return y >= 0 && y <= 1 && Math.abs(x) <= EPSILON;
    }

    private static boolean isRight(final double x, final double y) {
        return y >= 0 && y <= 1 && Math.abs(x - 1) <= EPSILON;
    }

}
