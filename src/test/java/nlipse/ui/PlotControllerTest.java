package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import nlipse.geometry.Point2;
import nlipse.render.FieldExtrema;
import nlipse.render.RenderQuality;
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

    @Test
    void retainsEveryRepresentableLevelChange() {
        // A clamp moving a level by one ulp changes it; -0.0 and 0.0 are one level
        assertTrue(PlotController.resolveRange(-5, 5, 12, 18, 12, Math.nextUp(18.0),
                PlotController.RangeAdjustment.CLAMP, Optional.of(EXTREMA), true).rangeChanged());
        final FieldExtrema aroundZero = new FieldExtrema(-10, 10, new Point2(0, 0), new Point2(1, 1));
        assertFalse(PlotController.resolveRange(-5, 5, -0.0, 5, 0.0, 5,
                PlotController.RangeAdjustment.CLAMP, Optional.of(aroundZero), true).rangeChanged());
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
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.AUTO_FIT,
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
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.CLAMP,
                Optional.of(EXTREMA), false);

        assertFalse(PlotController.requiresExactRangeRetry(RenderQuality.PREVIEW, deferred));
        assertTrue(PlotController.requiresExactRangeRetry(RenderQuality.FULL, deferred));

        final PlotController.RangeResolution noAdjustment = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.NONE,
                Optional.of(EXTREMA), false);
        assertFalse(PlotController.requiresExactRangeRetry(
                RenderQuality.FULL, noAdjustment));
    }

    @Test
    void exactExtremaApplyDeferredAutoFit() {
        final PlotController.RangeResolution resolution = PlotController.resolveRange(
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.AUTO_FIT,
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
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.CLAMP,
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
                -5, 5, -20, -10, -20, -10, PlotController.RangeAdjustment.NONE,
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
                10, 20, 12, 18, 12, 18, PlotController.RangeAdjustment.CLAMP,
                Optional.of(new FieldExtrema(11, 14, new Point2(0, 0), new Point2(1, 1))), true);
        assertEquals(12, zoomedIn.levelMin());
        assertEquals(14, zoomedIn.levelMax());

        final PlotController.RangeResolution zoomedOut = PlotController.resolveRange(
                11, 14, zoomedIn.levelMin(), zoomedIn.levelMax(), 12, 18,
                PlotController.RangeAdjustment.CLAMP, Optional.of(EXTREMA), true);
        assertEquals(12, zoomedOut.levelMin());
        assertEquals(18, zoomedOut.levelMax());
        assertTrue(zoomedOut.rangeChanged());
    }

    /**
     * The stock levels 14.5..45 miss the stock view, so the first render fits
     * them. The next pan or zoom that touched 14.5 went back to the request
     * nobody had seen: one wheel notch out left contours in the corners only.
     */
    @Test
    void levelsThatNeverMetTheFieldGiveWayToTheirFit() {
        final FieldExtrema stock = new FieldExtrema(4, 14, new Point2(0, 0), new Point2(1, 1));
        final FieldExtrema zoomedOut = new FieldExtrema(4, 16, new Point2(0, 0), new Point2(1, 1));
        PlotController.LevelRequest request = new PlotController.LevelRequest(14.5, 45, false);

        final PlotController.RangeResolution fitted = PlotController.resolveRange(
                0, 45, 14.5, 45, request.minimum(), request.maximum(),
                PlotController.RangeAdjustment.CLAMP, Optional.of(stock), true);
        request = request.after(PlotController.RangeAdjustment.CLAMP, fitted);
        assertEquals(new PlotController.LevelRequest(4.5, 13.5, true), request);

        final PlotController.RangeResolution after = PlotController.resolveRange(
                4, 14, fitted.levelMin(), fitted.levelMax(), request.minimum(), request.maximum(),
                PlotController.RangeAdjustment.CLAMP, Optional.of(zoomedOut), true);
        assertEquals(4.5, after.levelMin());
        assertEquals(13.5, after.levelMax());
        assertFalse(after.rangeChanged());
    }

    /** Levels that were on screen once survive a view that misses them altogether. */
    @Test
    void levelsSeenBeforeReturnAfterAViewThatMissesThem() {
        final FieldExtrema elsewhere = new FieldExtrema(1, 2, new Point2(0, 0), new Point2(1, 1));
        PlotController.LevelRequest request = new PlotController.LevelRequest(12, 18, false);

        request = request.after(PlotController.RangeAdjustment.NONE, PlotController.resolveRange(
                0, 18, 12, 18, 12, 18, PlotController.RangeAdjustment.NONE, Optional.of(EXTREMA), true));
        assertEquals(new PlotController.LevelRequest(12, 18, true), request);

        final PlotController.RangeResolution missed = PlotController.resolveRange(
                10, 20, 12, 18, request.minimum(), request.maximum(),
                PlotController.RangeAdjustment.CLAMP, Optional.of(elsewhere), true);
        assertEquals(1.05, missed.levelMin());
        request = request.after(PlotController.RangeAdjustment.CLAMP, missed);
        assertEquals(new PlotController.LevelRequest(12, 18, true), request);
    }

    /** Beside a pole a fit takes the display range, not 5% to 95% of the way to one extreme sample. */
    @Test
    void aFitSpansTheDisplayRangeAndAClampAllowsLevelsBesideAPole() {
        final FieldExtrema pole = new FieldExtrema(0, 500, new Point2(0, 0), new Point2(1, 1), 0, 10);

        final PlotController.RangeResolution fit = PlotController.resolveRange(
                0, 45, 14.5, 45, 14.5, 45, PlotController.RangeAdjustment.AUTO_FIT, Optional.of(pole), true);
        assertEquals(0.5, fit.levelMin());
        assertEquals(9.5, fit.levelMax());
        assertEquals(10, fit.fullMax(), "the sliders span the display range too");

        final PlotController.RangeResolution chosen = PlotController.resolveRange(
                0, 10, 40, 400, 40, 400, PlotController.RangeAdjustment.CLAMP, Optional.of(pole), true);
        assertEquals(40, chosen.levelMin());
        assertEquals(400, chosen.levelMax());
        assertTrue(chosen.requestMet());
    }

    @Test
    void anExplicitFitBecomesTheRequest() {
        final PlotController.RangeResolution fit = PlotController.resolveRange(
                10, 20, 12, 18, 12, 18, PlotController.RangeAdjustment.AUTO_FIT, Optional.of(EXTREMA), true);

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
                -5, 5, 1, 2, 1, 2, PlotController.RangeAdjustment.CLAMP,
                Optional.of(EXTREMA), true);
        assertEquals(10.5, disjoint.levelMin());
        assertEquals(19.5, disjoint.levelMax());
    }
}
