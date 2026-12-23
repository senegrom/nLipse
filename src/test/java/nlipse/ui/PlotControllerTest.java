package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import nlipse.geometry.Point2;
import nlipse.math.ScalarRanges;
import nlipse.model.CurveType;
import nlipse.model.PlotConfig;
import nlipse.model.PlotModel;
import nlipse.render.CancellationToken;
import nlipse.render.FieldExtrema;
import nlipse.render.PlotRenderer;
import nlipse.render.RenderQuality;
import nlipse.render.RenderRequest;
import nlipse.render.RenderResult;
import nlipse.render.Viewport;

class PlotControllerTest {
    private static final FieldExtrema EXTREMA = new FieldExtrema(10, 20,
            new Point2(0, 0), new Point2(1, 1));

    /**
     * The cache summary alone is wider than the side panel, so the markers after
     * it were never visible: an export in progress, a pending close, limited precision.
     */
    @Test
    void statusMarkersComeBeforeTheCacheSummary() {
        final RenderResult limited = new RenderResult(
                new BufferedImage(4, 3, BufferedImage.TYPE_INT_ARGB), 0, RenderQuality.FULL,
                Optional.empty(), 12_300_000, true);

        assertEquals("Full · 12.3 ms · 4×3 · no finite samples · precision limited"
                        + " · resolving exact range · exporting PNG… · cache grid 1/2",
                PlotController.renderStatus(limited, true, " · exporting PNG…", "grid 1/2"));
        assertEquals("Full · 12.3 ms · 4×3 · no finite samples · precision limited · cache grid 1/2",
                PlotController.renderStatus(limited, false, "", "grid 1/2"));
    }

    /** With a lower level of 0 or less the levels are linear, whatever the box says. */
    @Test
    void theStatusSaysWhenLogSpacingHasNoEffect() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        model.setLogSpacing(true);
        for (final double minimum : new double[]{-1, 0, 5}) {
            model.setDistanceRange(minimum, 15);
            final RenderResult result = new PlotRenderer().render(new RenderRequest(
                    model.snapshot(), 40, 30, RenderQuality.PREVIEW), CancellationToken.NONE);
            assertEquals(minimum <= 0, PlotController.renderStatus(result, false, "", "")
                    .contains("log spacing needs levels above 0"), "lower level " + minimum);
        }
    }

    /** Zoomed out of a well, the labels said "field max: -0.0000". */
    @Test
    void aZeroIsShownWithoutASign() {
        assertEquals("0.0000", PlotController.digitsText(-0.0, 5));
        assertEquals("-1.2000e-310", PlotController.digitsText(-1.2e-310, 5));
    }

    @Test
    void retainsEveryRepresentableLevelChange() {
        // A clamp moving a level by one ulp changes it; -0.0 and 0.0 are one level
        assertTrue(PlotController.resolveRange(-5, 5, 12, 18, 12, Math.nextUp(18.0),
                PlotController.RangeAdjustment.CLAMP, false, Optional.of(EXTREMA), true).rangeChanged());
        final FieldExtrema aroundZero = new FieldExtrema(-10, 10, new Point2(0, 0), new Point2(1, 1));
        assertFalse(PlotController.resolveRange(-5, 5, -0.0, 5, 0.0, 5,
                PlotController.RangeAdjustment.CLAMP, false, Optional.of(aroundZero), true).rangeChanged());
    }

    @Test
    void onlyExactFullRendersMayMutateTrustedRangeState() {
        assertFalse(PlotController.trustsRangeExtrema(RenderQuality.PREVIEW, false));
        assertFalse(PlotController.trustsRangeExtrema(RenderQuality.FULL, true));
        assertTrue(PlotController.trustsRangeExtrema(RenderQuality.FULL, false));
    }

    @Test
    void initialSliderDomainRemainsOrderedAtTheNegativeFiniteLimit() {
        final double maximum = PlotController.initialFullMaximum(
                -Double.MAX_VALUE, -Double.MAX_VALUE);

        assertTrue(maximum > -Double.MAX_VALUE);
        assertTrue(Double.isFinite(maximum));
    }

    @Test
    void untrustedExtremaDoNotChangeExactRangeState() {
        final PlotController.RangeResolution resolution = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.AUTO_FIT, false,
                Optional.of(EXTREMA), false);

        assertEquals(-5, resolution.fullMin());
        assertEquals(5, resolution.fullMax());
        assertEquals(1, resolution.levelMin());
        assertEquals(2, resolution.levelMax());
        assertFalse(resolution.rangeChanged());
        assertTrue(resolution.adjustmentDeferred());
    }

    @Test
    void deferredRangeAdjustmentRetriesAfterASettledLimitedFullRender() {
        final PlotController.RangeResolution deferred = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.CLAMP, false,
                Optional.of(EXTREMA), false);

        assertFalse(PlotController.requiresExactRangeRetry(RenderQuality.PREVIEW, deferred));
        assertTrue(PlotController.requiresExactRangeRetry(RenderQuality.FULL, deferred));

        final PlotController.RangeResolution noAdjustment = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.NONE, false,
                Optional.of(EXTREMA), false);
        assertFalse(PlotController.requiresExactRangeRetry(
                RenderQuality.FULL, noAdjustment));
    }

    @Test
    void exactExtremaApplyDeferredAutoFit() {
        final PlotController.RangeResolution resolution = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.AUTO_FIT, false,
                Optional.of(EXTREMA), true);

        assertEquals(10, resolution.fullMin());
        assertEquals(20, resolution.fullMax());
        assertEquals(10.5, resolution.levelMin());
        assertEquals(19.5, resolution.levelMax());
        assertTrue(resolution.rangeChanged());
        assertFalse(resolution.adjustmentDeferred());
    }

    @Test
    void exactRenderWithoutFiniteSamplesConsumesPendingAdjustmentSafely() {
        final PlotController.RangeResolution resolution = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.CLAMP, false,
                Optional.empty(), true);

        assertEquals(-5, resolution.fullMin());
        assertEquals(5, resolution.fullMax());
        assertEquals(1, resolution.levelMin());
        assertEquals(2, resolution.levelMax());
        assertFalse(resolution.rangeChanged());
        assertFalse(resolution.adjustmentDeferred());
    }

    @Test
    void exactExtremaDoNotAutoFitManualLevelsWithoutAPendingAdjustment() {
        final PlotController.RangeResolution resolution = PlotController.resolveRange(
                -5, 5, -20, -10, -20, -10, PlotController.RangeAdjustment.NONE, false,
                Optional.of(EXTREMA), true);

        assertEquals(10, resolution.fullMin());
        assertEquals(20, resolution.fullMax());
        assertEquals(-20, resolution.levelMin());
        assertEquals(-10, resolution.levelMax());
        assertFalse(resolution.rangeChanged());
        assertFalse(resolution.adjustmentDeferred());
    }

    /**
     * A clamp starts from the requested levels, not the previous display, so
     * zooming in (which narrows the displayed levels to the visible field) and
     * back out restores them. Intersecting the display each time ratcheted it:
     * five wheel notches in and out left 5.188..7.799 of the default 5.188..13.878.
     */
    @Test
    void clampingForAZoomedViewKeepsTheRequestedLevels() {
        final PlotController.RangeResolution zoomedIn = PlotController.resolveRange(
                10, 20, 12, 18, 12, 18, PlotController.RangeAdjustment.CLAMP, false,
                Optional.of(new FieldExtrema(11, 14, new Point2(0, 0), new Point2(1, 1))), true);
        assertEquals(12, zoomedIn.levelMin());
        assertEquals(13.96, zoomedIn.levelMax(), 1e-12);

        final PlotController.RangeResolution zoomedOut = PlotController.resolveRange(
                11, 14, zoomedIn.levelMin(), zoomedIn.levelMax(), 12, 18,
                PlotController.RangeAdjustment.CLAMP, false, Optional.of(EXTREMA), true);
        assertEquals(12, zoomedOut.levelMin());
        assertEquals(18, zoomedOut.levelMax());
        assertTrue(zoomedOut.rangeChanged());
    }

    /**
     * Levels that nobody chose for this plot and that miss its field, such as those of the last
     * session after the foci were changed in the setup dialog. Kept as the request, they would
     * come back at the first zoom that touches them and leave contours in the corners only.
     */
    @Test
    void levelsOfAnotherPlotGiveWayToTheirFit() {
        final FieldExtrema stock = new FieldExtrema(4, 14, new Point2(0, 0), new Point2(1, 1));
        final FieldExtrema zoomedOut = new FieldExtrema(4, 16, new Point2(0, 0), new Point2(1, 1));
        PlotController.LevelRequest request = new PlotController.LevelRequest(14.5, 45, false);

        final PlotController.RangeResolution fitted = PlotController.resolveRange(
                0, 45, 14.5, 45, request.minimum(), request.maximum(),
                PlotController.RangeAdjustment.CLAMP, false, Optional.of(stock), true);
        request = request.after(PlotController.RangeAdjustment.CLAMP, fitted);
        assertEquals(new PlotController.LevelRequest(4.5, 13.5, true), request);

        final PlotController.RangeResolution after = PlotController.resolveRange(
                4, 14, fitted.levelMin(), fitted.levelMax(), request.minimum(), request.maximum(),
                PlotController.RangeAdjustment.CLAMP, false, Optional.of(zoomedOut), true);
        assertEquals(4.5, after.levelMin());
        assertEquals(13.5, after.levelMax());
        assertFalse(after.rangeChanged());
    }

    /** Typed levels that the opening view has none of are shown as soon as a view reaches them. */
    @Test
    void chosenLevelsWaitForAViewThatReachesThem() {
        final PlotController.LevelRequest chosen = new PlotController.LevelRequest(22, 40, true);
        final PlotController.RangeResolution missed = PlotController.resolveRange(
                0, 40, 22, 40, 22, 40, PlotController.RangeAdjustment.CLAMP, false, Optional.of(EXTREMA), true);
        assertLevels(10.5, 19.5, missed, "fitted meanwhile");
        assertEquals(chosen, chosen.after(PlotController.RangeAdjustment.CLAMP, missed));
    }

    /** Levels that were on screen once survive a view that misses them altogether. */
    @Test
    void levelsSeenBeforeReturnAfterAViewThatMissesThem() {
        final FieldExtrema elsewhere = new FieldExtrema(1, 2, new Point2(0, 0), new Point2(1, 1));
        PlotController.LevelRequest request = new PlotController.LevelRequest(12, 18, false);

        request = request.after(PlotController.RangeAdjustment.NONE, PlotController.resolveRange(
                0, 18, 12, 18, 12, 18, PlotController.RangeAdjustment.NONE, false, Optional.of(EXTREMA), true));
        assertEquals(new PlotController.LevelRequest(12, 18, true), request);

        final PlotController.RangeResolution missed = PlotController.resolveRange(
                10, 20, 12, 18, request.minimum(), request.maximum(),
                PlotController.RangeAdjustment.CLAMP, false, Optional.of(elsewhere), true);
        assertEquals(1.05, missed.levelMin());
        request = request.after(PlotController.RangeAdjustment.CLAMP, missed);
        assertEquals(new PlotController.LevelRequest(12, 18, true), request);
    }

    /** Beside a pole a fit takes the display range, not 5% to 95% of the way to one extreme sample. */
    @Test
    void aFitSpansTheDisplayRangeAndAClampAllowsLevelsBesideAPole() {
        final FieldExtrema pole = new FieldExtrema(0, 500, new Point2(0, 0), new Point2(1, 1), 0, 10);

        final PlotController.RangeResolution fit = PlotController.resolveRange(
                0, 45, 14.5, 45, 14.5, 45, PlotController.RangeAdjustment.AUTO_FIT, false, Optional.of(pole), true);
        assertEquals(0.5, fit.levelMin());
        assertEquals(9.5, fit.levelMax());
        assertEquals(10, fit.fullMax(), "the sliders span the display range too");

        final PlotController.RangeResolution chosen = PlotController.resolveRange(
                0, 10, 40, 400, 40, 400, PlotController.RangeAdjustment.CLAMP, false, Optional.of(pole), true);
        assertEquals(40, chosen.levelMin());
        assertEquals(400, chosen.levelMax());
        assertTrue(chosen.requestMet());
    }

    /**
     * To a logarithm a zero is a pole. A fit went from 5% to 95% of the values, and with weights
     * of 2 or more most of a Cassini plot lay below the lowest curve. The slider's left end was
     * the sample nearest to a focus, some 1e-17 or 0.
     */
    @Test
    void aLogarithmicFitTakesTheWholeDisplayRange() {
        final FieldExtrema cassini = new FieldExtrema(0, 100, new Point2(0, 0), new Point2(1, 1), 1.5, 70);
        final PlotController.RangeResolution fit = PlotController.resolveRange(
                0, 45, 14.5, 45, 14.5, 45, PlotController.RangeAdjustment.AUTO_FIT, true, Optional.of(cassini), true);
        assertEquals(1.5, fit.levelMin());
        assertEquals(70, fit.levelMax());
        assertEquals(1.5, fit.fullMin(), "the slider's left end");

        // Without positive values there is no logarithm, and the fit is a linear one
        final FieldExtrema negative = new FieldExtrema(-20, -10, new Point2(0, 0), new Point2(1, 1));
        assertEquals(-19.5, PlotController.resolveRange(0, 45, 14.5, 45, 14.5, 45,
                PlotController.RangeAdjustment.AUTO_FIT, true, Optional.of(negative), true).levelMin());
    }

    /** Clamped to the field's own extremes, the first and the last level had no curve. */
    @Test
    void aClampStaysALittleInsideTheField() {
        assertLevels(10.2, 19.8, clamp(EXTREMA, false, 0, 100));
        assertLevels(10.05, 19.95, clamp(EXTREMA, false, 9.95, 20.05), "just beyond the field is just inside");
    }

    /**
     * How far inside is a share of the levels asked for. A share of the view would grow with
     * every zoom out and with most pans, and move all contours but the highest.
     */
    @Test
    void aViewThatReachesFurtherDoesNotMoveTheLevels() {
        for (final double highest : new double[]{15, 20, 45, 1e6}) {
            assertLevels(10.1, 15, clamp(new FieldExtrema(10, highest, new Point2(0, 0), new Point2(1, 1)),
                    false, 0, 15), "field up to " + highest);
        }
        // Beside a pole the levels asked for can reach any distance beyond the display range
        assertLevels(10.2, 1e9, clamp(new FieldExtrema(10, 1e15, new Point2(0, 0), new Point2(1, 1), 10, 20),
                false, 0, 1e9), "beside a pole");
    }

    /**
     * 0..3 with four curves is typed to get 1, 2 and 3. In a field that comes down to 0 the
     * samples only come close to it, and the levels must keep their round values all the same.
     */
    @Test
    void aClampLeavesAZeroThatTheFieldComesCloseTo() {
        for (final double closest : new double[]{0, 1e-16, 0.05}) {
            assertLevels(0, 3, clamp(new FieldExtrema(closest, 5, new Point2(0, 0), new Point2(1, 1)),
                    false, 0, 3), "lowest value " + closest);
            assertLevels(-3, 0, clamp(new FieldExtrema(-5, -closest, new Point2(0, 0), new Point2(1, 1)),
                    false, -3, 0), "highest value " + -closest);
        }
        assertLevels(1.04, 3, clamp(new FieldExtrema(1, 5, new Point2(0, 0), new Point2(1, 1)), false, 0, 3),
                "a field that stays away from it");
    }

    /**
     * A clamp that always kept its distance from the field's end would move levels that lie
     * there: the inverse potential typed 1..100 must open with 1, 10, 19 and so on.
     */
    @Test
    void aClampLeavesLevelsInsideTheFieldAlone() {
        final FieldExtrema pole = new FieldExtrema(0.5, 3e15, new Point2(0, 0), new Point2(1, 1), 0.5, 9);
        for (final boolean logarithmic : new boolean[]{false, true}) {
            assertLevels(10.01, 19.99, clamp(EXTREMA, logarithmic, 10.01, 19.99));
            assertLevels(10, 20, clamp(EXTREMA, logarithmic, 10, 20), "the ends of the sliders");
            assertLevels(1, 100, clamp(pole, logarithmic, 1, 100));
        }
    }

    /**
     * The first pan or zoom clamps the levels just fitted. In a logarithmic spacing a fit takes
     * the whole display range, which can come closer to the field's end than a clamp goes.
     */
    @Test
    void aClampRightAfterAFitChangesNothing() {
        final PlotRenderer renderer = new PlotRenderer();
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        for (final CurveType type : CurveType.values()) {
            model.setCurveType(type);
            for (final boolean logarithmic : new boolean[]{false, true}) {
                model.setLogSpacing(logarithmic);
                final Optional<FieldExtrema> extrema = renderer.render(new RenderRequest(
                        model.snapshot(), 120, 90, RenderQuality.FULL), CancellationToken.NONE).extrema();
                final PlotController.RangeResolution fit = PlotController.resolveRange(
                        0, 45, 14.5, 45, 14.5, 45, PlotController.RangeAdjustment.AUTO_FIT, logarithmic, extrema, true);
                assertEquals(fit.levelMin(), clamp(extrema.orElseThrow(), logarithmic,
                        fit.levelMin(), fit.levelMax()).levelMin(), type + ", logarithmic: " + logarithmic);
                assertEquals(fit.levelMax(), clamp(extrema.orElseThrow(), logarithmic,
                        fit.levelMin(), fit.levelMax()).levelMax(), type + ", logarithmic: " + logarithmic);
            }
        }
    }

    /** In a logarithmic spacing 2% of the range can lie decades above the lowest value. */
    @Test
    void aLogarithmicClampKeepsLowLevels() {
        for (final double closest : new double[]{1e-17, 0}) {
            final FieldExtrema cassini = new FieldExtrema(
                    closest, 1e6, new Point2(0, 0), new Point2(1, 1), 1.5, 3e5);
            assertEquals(1.5, clamp(cassini, true, 1.5, 3e5).levelMin());
            assertEquals(1e-3, clamp(cassini, true, 1e-3, 3e5).levelMin(), "chosen beside a focus");
            // A zero or less can have no place there, as close as the field may come to it
            assertEquals(0.4, clamp(cassini, true, 0, 20).levelMin(), 1e-12);
            assertEquals(0.4, clamp(cassini, true, -7, 20).levelMin(), 1e-12);
        }

        final FieldExtrema away = new FieldExtrema(5, 1e6, new Point2(0, 0), new Point2(1, 1), 6, 3e5);
        assertEquals(9, clamp(away, true, 1, 3e5).levelMin(), 1e-12);

        // In a field that has negative values zero is a value like any other
        final FieldExtrema signed = new FieldExtrema(-5, 10, new Point2(0, 0), new Point2(1, 1), 0.1, 9);
        assertEquals(-3, clamp(signed, true, -3, 20).levelMin());
        assertEquals(-4.822, clamp(signed, true, -20, 20).levelMin(), 1e-12);
    }

    @Test
    void clampedLevelsAreAlwaysInOrder() {
        final Random random = new Random(0x1E7E15L);
        for (int iteration = 0; iteration < 100_000; iteration++) {
            final double[] field = ordered(random);
            final double[] request = ordered(random);
            if (random.nextInt(4) == 0) {
                request[request[0] > 0 ? 0 : 1] = 0; // often typed, and with rules of its own
            }
            final double from = Math.clamp(ScalarRanges.interpolate(
                    field[0], field[1], random.nextDouble() / 4), field[0], field[1]);
            final double to = Math.clamp(ScalarRanges.interpolate(
                    field[0], field[1], 1 - random.nextDouble() / 4), field[0], field[1]);
            final FieldExtrema extrema = from < to && random.nextBoolean()
                    ? new FieldExtrema(field[0], field[1], new Point2(0, 0), new Point2(1, 1), from, to)
                    : new FieldExtrema(field[0], field[1], new Point2(0, 0), new Point2(1, 1));
            for (final boolean logarithmic : new boolean[]{false, true}) {
                final PlotController.RangeResolution clamped =
                        clamp(extrema, logarithmic, request[0], request[1]);
                if (clamped.requestMet() && field[0] < field[1]) {
                    final String what = extrema + ", asked for " + request[0] + ".." + request[1] + ": " + clamped;
                    assertTrue(clamped.levelMin() <= clamped.levelMax(), what);
                    assertTrue(clamped.levelMin() >= Math.max(field[0], request[0])
                            || clamped.levelMin() == 0 && request[0] == 0, what);
                    assertTrue(clamped.levelMax() <= Math.min(field[1], request[1])
                            || clamped.levelMax() == 0 && request[1] == 0, what);
                    assertTrue(request[0] <= field[0] || clamped.levelMin() == request[0], what);
                    assertTrue(request[1] >= field[1] || clamped.levelMax() == request[1], what);
                }
            }
        }
    }

    private static void assertLevels(final double minimum, final double maximum,
            final PlotController.RangeResolution resolution) {
        assertLevels(minimum, maximum, resolution, "");
    }

    private static void assertLevels(final double minimum, final double maximum,
            final PlotController.RangeResolution resolution, final String what) {
        assertEquals(minimum, resolution.levelMin(), 1e-12, what);
        assertEquals(maximum, resolution.levelMax(), 1e-12, what);
    }

    private static PlotController.RangeResolution clamp(final FieldExtrema extrema,
            final boolean logarithmic, final double minimum, final double maximum) {
        return PlotController.resolveRange(0, 1, 0, 1, minimum, maximum,
                PlotController.RangeAdjustment.CLAMP, logarithmic, Optional.of(extrema), true);
    }

    /** Two finite numbers of any size, often next to each other. */
    private static double[] ordered(final Random random) {
        double first;
        do {
            first = Math.scalb(random.nextDouble() - 0.5, random.nextInt(2100) - 1074);
        } while (!Double.isFinite(first));
        double second = random.nextInt(3) == 0 ? Math.nextUp(first)
                : Math.scalb(random.nextDouble() - 0.5, random.nextInt(2098) - 1074);
        if (!Double.isFinite(second)) {
            second = first;
        }
        return new double[]{Math.min(first, second), Math.max(first, second)};
    }

    @Test
    void anExplicitFitBecomesTheRequest() {
        final PlotController.RangeResolution fit = PlotController.resolveRange(
                10, 20, 12, 18, 12, 18, PlotController.RangeAdjustment.AUTO_FIT, false, Optional.of(EXTREMA), true);

        assertEquals(new PlotController.LevelRequest(10.5, 19.5, true),
                new PlotController.LevelRequest(12, 18, true).after(PlotController.RangeAdjustment.AUTO_FIT, fit));
    }

    /** A configured region is fitted into every canvas; a view the user has chosen keeps its scale and centre. */
    @Test
    void aViewRequestFollowsTheCanvas() {
        final PlotController.ViewRequest configured =
                PlotController.ViewRequest.configured(new Viewport(-3, 3, -3, 3));
        assertEquals(new Viewport(-6, 6, -3, 3), configured.on(1025, 513));
        assertEquals(new Viewport(-3, 3, -6, 6), configured.on(513, 1025));

        final PlotController.ViewRequest zoomed = configured.zoomed(512, 256, 1025, 513, 0.5);
        assertFalse(zoomed.isConfigured());
        assertEquals(new Viewport(-3, 3, -1.5, 1.5), zoomed.on(1025, 513));
        assertEquals(new Viewport(-1.5, 1.5, -3, 3), zoomed.on(513, 1025));

        final PlotController.ViewRequest panned = zoomed.panned(128, -64);
        assertEquals(new Viewport(-3.75, 2.25, -1.875, 1.125), panned.on(1025, 513));
        assertEquals(new Viewport(-2.25, 0.75, -3.375, 2.625), panned.on(513, 1025));
    }

    /**
     * After 230 wheel notches the bounds are a few units in the last place apart, and rounding
     * has put the view out of shape. It used to keep that shape on the way back out: here
     * circles were 0.73 times as wide as high.
     */
    @Test
    void aZoomIntoTheLastDigitsAndBackLeavesCirclesRound() {
        PlotController.ViewRequest request =
                PlotController.ViewRequest.configured(new Viewport(-3, 3, -3, 3));
        for (final double scale : new double[]{0.85, 1 / 0.85}) {
            for (int notch = 0; notch < 230; notch++) {
                request = request.zoomed(700, 123, 1000, 600, scale);
            }
        }
        final Viewport back = request.on(1000, 600);
        assertTrue(back.xMax() - back.xMin() > 1, back.toString());
        assertEquals((back.xMax() - back.xMin()) / 999, (back.yMax() - back.yMin()) / 599, 1e-12);
    }

    @Test
    void clampRefitsOnlyWhenTheRequestedLevelsMissTheField() {
        final PlotController.RangeResolution disjoint = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.CLAMP, false,
                Optional.of(EXTREMA), true);
        assertEquals(10.5, disjoint.levelMin());
        assertEquals(19.5, disjoint.levelMax());
    }
}
