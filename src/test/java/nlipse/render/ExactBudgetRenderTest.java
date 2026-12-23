package nlipse.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotSnapshot;

/** A degenerate field must not turn one render into thousands of exact evaluations. */
class ExactBudgetRenderTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 300;

    @Test
    void degenerateFieldsSpendAtMostThePerRenderExactBudget() {
        for (final CurveType type : List.of(CurveType.RANGE, CurveType.HYPERB,
                CurveType.LIPSE)) {
            final PlotRenderer renderer = new PlotRenderer();
            render(renderer, type, degenerateFoci(type));
            final long evaluations = renderer.getExactEvaluations();
            final long budget = PlotRenderer.exactBudget(WIDTH, HEIGHT);

            assertTrue(evaluations > 0, type + " never used the exact path");
            assertTrue(evaluations <= budget,
                    type + " spent " + evaluations + " exact evaluations, budget " + budget);
            assertTrue(renderer.cacheSummary().contains(evaluations + " exact"),
                    renderer.cacheSummary());
        }
    }

    @Test
    void ordinaryFieldsStillRenderWithoutAnyExactEvaluation() {
        final PlotRenderer renderer = new PlotRenderer();
        for (final CurveType type : CurveType.values()) {
            render(renderer, type, List.of(new Focus(-1, 0, 1), new Focus(1, 0, 1),
                    new Focus(0, 0.7, 1)));
        }

        assertEquals(0, renderer.getExactEvaluations());
        assertTrue(renderer.cacheSummary().endsWith("MiB"), renderer.cacheSummary());
    }

    /**
     * Zoomed out until the kernels underflow, a frame took ten times as long as any other,
     * because values around 1e-310 were rounded correctly, outside the allowance for the most
     * part. It was marked as precision limited all the same, and an exact one followed.
     */
    @Test
    void aGaussianFarAwayFromItsFociNeedsNoExactEvaluation() {
        final List<Focus> peaks = new ArrayList<>();
        final List<Focus> mixed = new ArrayList<>();
        final List<Focus> heavy = new ArrayList<>();
        final List<Focus> wide = new ArrayList<>();
        final List<Focus> huge = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            final double x = 2 * Math.cos(index * 2.4);
            final double y = 1.7 * Math.sin(index * 2.4 + 0.1);
            peaks.add(new Focus(x, y, 1 + index * 0.1));
            mixed.add(new Focus(x, y, index % 2 == 0 ? 1 : -0.7));
            heavy.add(new Focus(x, y, index % 2 == 0 ? 1e60 : 1e-60));
            wide.add(new Focus(400 * x + 850, 400 * y, 1 + index * 0.1));
            huge.add(new Focus(1e200 * x, 1e200 * y, 1 + index * 0.1)); // d² overflows
        }
        for (final List<Focus> foci : List.of(peaks, mixed, heavy, wide)) {
            assertDrawnQuickly(foci, 48);
        }
        assertDrawnQuickly(huge, 48e200);
    }

    /** A peak and a well on one point leave nothing, but near them every sample was resolved exactly. */
    @Test
    void fociThatCancelNeedNoExactEvaluation() {
        final Focus peak = new Focus(1, 0.4, 0.3);
        final Focus well = new Focus(1, 0.4, -0.3);
        assertDrawnQuickly(List.of(peak, well), 3);
        assertDrawnQuickly(List.of(peak, new Focus(-1, 0, 1), well), 3);
        assertDrawnQuickly(List.of(new Focus(1, 0.4, 0.75), new Focus(1, 0.4, -0.5), new Focus(1, 0.4, -0.25)), 3);
    }

    private static void assertDrawnQuickly(final List<Focus> foci, final double reach) {
        final PlotRenderer renderer = new PlotRenderer();
        final RenderRequest request = new RenderRequest(new PlotSnapshot(CurveType.GAUSSIAN, 1,
                foci, -0.5, 0.9, 12, new Viewport(-reach, reach, -reach * 0.75, reach * 0.75),
                true, true, true, false, false, -1), WIDTH, HEIGHT, RenderQuality.FULL);
        final long started = processorTime();
        assertFalse(renderer.render(request, CancellationToken.NONE).precisionLimited());
        new PlotRenderer().render(request.requiringExact(), CancellationToken.NONE);
        final long millis = (processorTime() - started) / 1_000_000;
        assertEquals(0, renderer.getExactEvaluations());
        // Evaluations outside the allowance are not counted, but they took a minute
        assertTrue(millis < 10_000, "two frames took " + millis + " ms of processor time");
    }

    /**
     * Once the exponents of a Cassini product added up to 540, every sample asked for an exact
     * evaluation, and with 480 those near the end of the range did. Contours do not need it.
     */
    @Test
    void largeExponentsNeedNoExactEvaluation() {
        for (final double weight : new double[]{160, 200, 5000}) {
            assertDrawnWithoutExactEvaluation(CurveType.CASSIN, List.of(new Focus(2, 0, weight),
                    new Focus(0, 1, weight), new Focus(-1, -1.5, weight)));
        }
    }

    /** So did every sample of a median whose two middle distances are equal, as with three pairs of foci. */
    @Test
    void theMedianOfFociInPairsNeedsNoExactEvaluation() {
        assertDrawnWithoutExactEvaluation(CurveType.MEDIAN, List.of(new Focus(2, 0, 1),
                new Focus(2, 0, 1), new Focus(-1, 1, 1), new Focus(-1, 1, -1),
                new Focus(0, -1, 0.5), new Focus(0, -1, 0.5)));
    }

    private static void assertDrawnWithoutExactEvaluation(final CurveType type, final List<Focus> foci) {
        final PlotRenderer renderer = new PlotRenderer();
        assertFalse(renderer.render(new RenderRequest(snapshot(type, foci), WIDTH, HEIGHT,
                RenderQuality.FULL), CancellationToken.NONE).precisionLimited());
        assertEquals(0, renderer.getExactEvaluations(), type + " " + foci);
    }

    @Test
    void exhaustedRenderDoesNotSeedReusableApproximateArtifacts() {
        final PlotRenderer renderer = new PlotRenderer();
        final PlotSnapshot snapshot = snapshot(CurveType.RANGE,
                degenerateFoci(CurveType.RANGE));
        final RenderRequest request = new RenderRequest(snapshot, WIDTH, HEIGHT,
                RenderQuality.FULL);

        renderer.render(request, CancellationToken.NONE);
        final long first = renderer.getExactEvaluations();
        renderer.render(request, CancellationToken.NONE);
        final long second = renderer.getExactEvaluations() - first;

        assertTrue(first > 0);
        assertTrue(second > 0, "an exhausted render was reused from a cache");
        assertTrue(second <= PlotRenderer.exactBudget(WIDTH, HEIGHT));
    }

    private static PlotSnapshot snapshot(final CurveType type, final List<Focus> foci) {
        return new PlotSnapshot(type, type.defaultParameter(),
                foci, type == CurveType.LIPSE ? -1 : 0.05, 5, 12,
                new Viewport(-3, 3, -2, 2), true, true, true, false, false, -1);
    }

    /** Weighted distances that stay near-equal across the whole viewport, which is
     *  what a far-out zoom does to any ordinary focus arrangement. */
    private static List<Focus> degenerateFoci(final CurveType type) {
        final double separation = 1e-9;
        if (type == CurveType.LIPSE) {
            // The signed sum only cancels when the weights oppose.
            return List.of(new Focus(-separation / 2, 0, 1),
                    new Focus(separation / 2, 0, -1));
        }
        return List.of(new Focus(-separation / 2, 0, 1),
                new Focus(separation / 2, 0, 1),
                new Focus(0, separation / 3, 1));
    }

    private static void render(final PlotRenderer renderer, final CurveType type,
            final List<Focus> foci) {
        renderer.render(new RenderRequest(snapshot(type, foci), WIDTH, HEIGHT,
                RenderQuality.FULL), CancellationToken.NONE);
    }

    /** That of all threads, which sample a frame together. On the clock a busy computer takes any time. */
    private static long processorTime() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean())
                .getProcessCpuTime();
    }
}
