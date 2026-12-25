package nlipse.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotSnapshot;

class PlotRendererTest {
    @Test
    void rendersImageAndReusesFieldGridWhenOnlyDisplayLevelsChange() {
        final PlotRenderer renderer = new PlotRenderer();
        final PlotSnapshot first = snapshot(1, 3, 4, true, 0);
        final RenderResult firstResult = renderer.render(
                new RenderRequest(first, 120, 90, RenderQuality.FULL), CancellationToken.NONE);

        final PlotSnapshot second = snapshot(1.25, 2.5, 7, false, 0);
        final RenderResult secondResult = renderer.render(
                new RenderRequest(second, 120, 90, RenderQuality.FULL), CancellationToken.NONE);

        assertEquals(120, firstResult.image().getWidth());
        assertEquals(90, firstResult.image().getHeight());
        assertTrue(firstResult.extrema().isPresent());
        assertEquals(1, renderer.getCacheMisses());
        assertEquals(1, renderer.getCacheHits());
        assertEquals(2, renderer.getLayerCacheMisses());
        assertEquals(120, secondResult.image().getWidth());
    }

    /** Shaded up to its maximum beside a focus, 99% of a potential had the three lightest of 256 shades. */
    @Test
    void aPotentialIsShadedAcrossTheView() {
        final PlotSnapshot potential = new PlotSnapshot(CurveType.POTENTIAL,
                CurveType.POTENTIAL.defaultParameter(),
                List.of(new Focus(2, 0, 1), new Focus(0, 1, 1), new Focus(-1, -1.5, 1)),
                2, 3, 1, new Viewport(-3, 3, -3, 3), true, false, false, false, false, -1);
        for (final RenderQuality quality : RenderQuality.values()) {
            final RenderResult result = new PlotRenderer().render(
                    new RenderRequest(potential, 300, 300, quality), CancellationToken.NONE);
            int shaded = 0;
            for (int y = 0; y < 300; y++) {
                for (int x = 0; x < 300; x++) {
                    if ((result.image().getRGB(x, y) >> 16 & 0xFF) < 245) {
                        shaded++;
                    }
                }
            }
            assertTrue(shaded > 300 * 300 / 2, quality + ": only " + shaded + " pixels are shaded");
        }
    }

    /**
     * Beside the darkest shade around it, the corner of a product that overflows was left white.
     * A sum that overflows below 0 is white like the smallest value beside it.
     */
    @Test
    void anOverflowIsShadedLikeTheExtremeItLiesBeyond() {
        final PlotSnapshot steep = new PlotSnapshot(CurveType.CASSIN, CurveType.CASSIN.defaultParameter(),
                List.of(new Focus(2, 0, 200), new Focus(0, 1, 200), new Focus(-1, -1.5, 200)),
                1, 2, 1, new Viewport(-3, 3, -3, 3), true, false, false, false, false, -1);
        final PlotSnapshot falling = new PlotSnapshot(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(0, 0, -1e308)), -1e308, 0, 1, new Viewport(-3, 3, -3, 3),
                true, false, false, false, false, -1);
        for (final RenderQuality quality : RenderQuality.values()) {
            final RenderResult result = new PlotRenderer().render(
                    new RenderRequest(steep, 100, 100, quality), CancellationToken.NONE);
            assertEquals(new Color(0, 100, 0), new Color(result.image().getRGB(2, 2)), quality.name());
            assertNotEquals(new Color(0, 100, 0), new Color(result.image().getRGB(60, 60)), quality.name());

            final BufferedImage below = new PlotRenderer().render(
                    new RenderRequest(falling, 100, 100, quality), CancellationToken.NONE).image();
            assertEquals(Color.WHITE, new Color(below.getRGB(2, 2)), quality.name());
            assertNotEquals(Color.WHITE, new Color(below.getRGB(60, 50)), quality.name());
        }
    }

    /**
     * Java2D moves the vertices of a line to the middle of their pixels unless it is told not
     * to. The circle was drawn up to 1 pixel beside its place, in steps.
     */
    @Test
    void anAntiAliasedContourIsDrawnWhereItIs() {
        final Viewport viewport = new Viewport(-3, 3, -3, 3);
        final PlotSnapshot circle = new PlotSnapshot(CurveType.NEAREST, CurveType.NEAREST.defaultParameter(),
                List.of(new Focus(0, 0, 1)), 2, 2, 1, viewport, false, false, true, false, false, -1);
        for (final RenderQuality quality : RenderQuality.values()) {
            final BufferedImage image = new PlotRenderer().render(
                    new RenderRequest(circle, 301, 301, quality), CancellationToken.NONE).image();
            for (int x = 90; x <= 210; x++) {
                if (Math.abs(x - 150) < 3) {
                    continue; // the axis crosses the circle here
                }
                final double expected = viewport.pixelY(Math.sqrt(4 - Math.pow(viewport.worldX(x, 301), 2)), 301);
                final int row = (int) expected;
                assertEquals(expected, darkCentre(image, x, row - 4, x, row + 5)[1], 0.15,
                        quality + ", column " + x);
            }
        }
    }

    /** Whole pixels suit lines without anti-aliasing, so there Java2D and round numbers place them. */
    @Test
    void withoutAntiAliasingOutlinesLieOnWholePixels() {
        final Viewport viewport = new Viewport(7, 13, 7, 13); // no axis is in sight
        final PlotSnapshot circle = new PlotSnapshot(CurveType.NEAREST, CurveType.NEAREST.defaultParameter(),
                List.of(new Focus(10.006, 9.986, 1)), 2, 2, 1, viewport, false, false, false, false, false, -1);
        for (final RenderQuality quality : RenderQuality.values()) {
            final RenderResult result = new PlotRenderer().render(
                    new RenderRequest(circle, 301, 301, quality), CancellationToken.NONE);
            final BufferedImage expected = new BufferedImage(301, 301, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D graphics = expected.createGraphics();
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, 301, 301);
            graphics.setColor(Color.BLACK);
            graphics.setStroke(new BasicStroke(quality == RenderQuality.FULL ? 1.25f : 1f,
                    BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            graphics.draw(result.renderPackage().orElseThrow().contours().path(
                    0, viewport, 301, 301, CancellationToken.NONE));
            graphics.setStroke(new BasicStroke(1f));
            graphics.setColor(PlotRenderer.FOCUS_COLOR);
            graphics.fillOval(146, 147, 8, 8); // the focus is at (150.3, 150.7)
            graphics.setColor(Color.WHITE);
            graphics.drawOval(146, 147, 8, 8);
            graphics.setColor(Color.BLACK);
            graphics.drawRect(0, 0, 300, 300);
            graphics.dispose();
            assertArrayEquals(expected.getRGB(0, 0, 301, 301, null, 0, 301),
                    result.image().getRGB(0, 0, 301, 301, null, 0, 301), quality.name());
        }
    }

    /** A marker was moved to whole pixels, too, and its white rim lay beside it. */
    @Test
    void anAntiAliasedMarkerIsCentredOnItsPoint() {
        for (final double shift : new double[]{0, 0.3, 0.5, 0.8}) {
            // One pixel is 1/64 wide, and no axis is in sight
            final PlotSnapshot point = new PlotSnapshot(CurveType.NEAREST, CurveType.NEAREST.defaultParameter(),
                    List.of(new Focus(1.5 + shift / 64, 1.5 - shift / 64, 1)), 50, 50, 1,
                    new Viewport(1, 2, 1, 2), false, false, true, false, false, -1);
            final BufferedImage image = new PlotRenderer().render(
                    new RenderRequest(point, 65, 65, RenderQuality.FULL), CancellationToken.NONE).image();
            final double[] centre = darkCentre(image, 20, 20, 44, 44);
            assertEquals(32 + shift, centre[0], 0.05, "x shifted by " + shift);
            assertEquals(32 + shift, centre[1], 0.05, "y shifted by " + shift);
        }
    }

    /** The sum of the distances from four foci is smallest in their middle, and with negative weights largest. */
    @Test
    void theMarkersOfTheExtremesAreCentredOnTheirSamples() {
        for (final int weight : new int[]{1, -1}) {
            final PlotSnapshot square = new PlotSnapshot(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                    List.of(new Focus(1.25, 1.5, weight), new Focus(1.75, 1.5, weight),
                            new Focus(1.5, 1.25, weight), new Focus(1.5, 1.75, weight)), 50, 50, 1,
                    new Viewport(1, 2, 1, 2), false, true, true, false, false, -1);
            final BufferedImage image = new PlotRenderer().render(
                    new RenderRequest(square, 65, 65, RenderQuality.FULL), CancellationToken.NONE).image();
            assertEquals(weight > 0 ? PlotRenderer.MIN_COLOR : PlotRenderer.MAX_COLOR,
                    new Color(image.getRGB(32, 32)));
            final double[] centre = darkCentre(image, 24, 24, 40, 40);
            assertEquals(32, centre[0], 0.05, "x with weight " + weight);
            assertEquals(32, centre[1], 0.05, "y with weight " + weight);
        }
    }

    /**
     * Some 38 widths from the foci a Gaussian is too small for a double. Its zeros counted as
     * positive whatever their sign, so level 0 of a peak and a well was drawn as a large D: a
     * part of the line between them and an arc.
     */
    @Test
    void theNodalLineOfAPeakAndAWellRunsStraightAcrossThePicture() {
        for (final double reach : new double[]{3, 20, 50, 3000, 1e12}) {
            assertStraightNodalLine(1, reach);
        }
    }

    /**
     * Beside each other the kernels of a wide Gaussian are nearly 1 all over the view, or the same 1
     * in double arithmetic. The nodal line ended with the samples within the allowance, and at the
     * ends of the double range there was none.
     */
    @Test
    void theNodalLineOfKernelsMuchWiderThanTheViewRunsStraightAsWell() {
        assertStraightNodalLine(1e5, 3);
        assertStraightNodalLine(1e8, 3);
        assertStraightNodalLine(1e150, 3);
        assertStraightNodalLine(1e200, 1.79e308);
    }

    private static void assertStraightNodalLine(final double sigma, final double reach) {
        final Focus peak = new Focus(-1, -0.3, 1);
        final Focus well = new Focus(1, 0.4, -1);
        final double distance = Math.hypot(2, 0.7);
        for (final RenderQuality quality : RenderQuality.values()) {
            final String label = quality + " of a view of +-" + reach + ", sigma " + sigma;
            final RenderPackage completed = new PlotRenderer().render(new RenderRequest(
                    gaussian(List.of(peak, well), sigma, -0.5, 0.5, reach), 301, 301, quality),
                    CancellationToken.NONE).renderPackage().orElseThrow();
            assertEquals(0, completed.level(5));
            assertEquals(1, completed.contours().polylines(5).size(), label);
            final ContourGeometry.Polyline line = completed.contours().polylines(5).getFirst();
            final double pixel = reach / 150;
            // Seen from still further away, two or three samples lie where the foci are
            final double tolerance = reach > 50 ? quality.sampleStep()
                    : quality == RenderQuality.FULL ? 0.02 : 0.5;
            for (int point = 0; point < line.pointCount(); point++) {
                final double away = 2 * (line.x(point) / pixel) + 0.7 * ((line.y(point) - 0.05) / pixel);
                assertEquals(0, away / distance, tolerance, label);
            }
            assertEquals(reach, Math.abs(line.y(0)), 1e-9 * reach, label);
            assertEquals(0, line.y(0) + line.y(line.pointCount() - 1), 1e-9 * reach, label);
        }
    }

    /**
     * In a logarithmic spacing the curves of a narrow Gaussian lie where it falls by a large factor
     * from pixel to pixel. They were staircases up to 0.7 pixels beside their circles, and up to
     * 3.6 in a preview.
     */
    @Test
    void theCurvesOfANarrowGaussianAreCircles() {
        final Focus focus = new Focus(0.11, -0.07, 1);
        final PlotSnapshot narrow = new PlotSnapshot(CurveType.GAUSSIAN, 0.05, List.of(focus), 1e-300, 1e-10, 9,
                new Viewport(-3, 3, -3, 3), false, false, true, true, false, -1);
        final double pixel = 6.0 / 300;
        for (final RenderQuality quality : RenderQuality.values()) {
            final RenderPackage completed = new PlotRenderer().render(new RenderRequest(
                    narrow, 301, 301, quality), CancellationToken.NONE).renderPackage().orElseThrow();
            for (int level = 0; level < 9; level++) {
                final double radius = 0.05 * Math.sqrt(-2 * Math.log(completed.level(level)));
                assertEquals(1, completed.contours().polylines(level).size());
                final ContourGeometry.Polyline circle = completed.contours().polylines(level).getFirst();
                for (int point = 0; point < circle.pointCount(); point++) {
                    assertEquals(radius / pixel, Math.hypot(circle.x(point) - focus.x(), circle.y(point) - focus.y()) / pixel,
                            quality == RenderQuality.FULL ? 0.02 : 0.1, quality + " of level " + completed.level(level));
                }
            }
        }
    }

    /**
     * Wells alone have no nodal line. A ring of 314 pixels was drawn, and listed in the legend.
     * With a peak and a well on one point beside them, a part of it was left.
     */
    @Test
    void wellsHaveNoContourOfLevelZero() {
        for (final List<Focus> foci : List.of(
                List.of(new Focus(-1, -0.3, -1), new Focus(1, 0.4, -1)),
                List.of(new Focus(20, 0.4, 1), new Focus(-20, -0.3, -1), new Focus(20, 0.4, -1)))) {
            for (final RenderQuality quality : RenderQuality.values()) {
                final RenderPackage completed = new PlotRenderer().render(new RenderRequest(
                        gaussian(foci, 1, -1, 0, 50), 301, 301, quality),
                        CancellationToken.NONE).renderPackage().orElseThrow();
                assertEquals(0, completed.level(10));
                assertTrue(completed.contours().polylines(10).isEmpty(), quality + " of " + foci);
                assertFalse(completed.contours().polylines(9).isEmpty(), quality + " of " + foci);
            }
        }
    }

    @Test
    void selectionOnlyChangeReusesMarkerFreeLayer() {
        final PlotRenderer renderer = new PlotRenderer();
        final RenderResult first = renderer.render(new RenderRequest(
                snapshot(1, 3, 8, true, 0), 180, 120, RenderQuality.FULL),
                CancellationToken.NONE);
        final RenderResult second = renderer.render(new RenderRequest(
                snapshot(1, 3, 8, true, 1), 180, 120, RenderQuality.FULL),
                CancellationToken.NONE);

        assertEquals(1, renderer.getCacheMisses());
        assertEquals(1, renderer.getCacheHits());
        assertEquals(1, renderer.getLayerCacheMisses());
        assertEquals(1, renderer.getLayerCacheHits());
        assertNotEquals(first.image().getRGB(45, 60), second.image().getRGB(45, 60));
    }

    @Test
    void identicalPreviewReusesTheCachedFullQualityLayer() {
        final PlotRenderer renderer = new PlotRenderer();
        final PlotSnapshot snapshot = snapshot(1, 3, 10, true, 0);
        renderer.render(new RenderRequest(snapshot, 200, 140, RenderQuality.FULL),
                CancellationToken.NONE);
        renderer.render(new RenderRequest(snapshot, 200, 140, RenderQuality.PREVIEW),
                CancellationToken.NONE);

        assertEquals(1, renderer.getCacheMisses());
        assertEquals(1, renderer.getCacheHits());
        assertEquals(0, renderer.getDerivedGridHits());
        assertEquals(1, renderer.getFullQualityPreviewHits());
    }

    @Test
    void changedLevelsPreviewIsDerivedFromCachedFullResolutionGrid() {
        final PlotRenderer renderer = new PlotRenderer();
        renderer.render(new RenderRequest(snapshot(1, 3, 10, true, 0),
                200, 140, RenderQuality.FULL), CancellationToken.NONE);
        renderer.render(new RenderRequest(snapshot(1.1, 2.9, 7, true, 0),
                200, 140, RenderQuality.PREVIEW), CancellationToken.NONE);

        assertEquals(1, renderer.getCacheMisses());
        assertEquals(1, renderer.getCacheHits());
        assertEquals(1, renderer.getDerivedGridHits());
        assertEquals(0, renderer.getFullQualityPreviewHits());
    }

    @Test
    void displayStyleChangeReusesCachedContourTopology() {
        final PlotRenderer renderer = new PlotRenderer();
        final PlotSnapshot withBackground = snapshot(1, 3, 8, true, 0);
        final PlotSnapshot withoutBackground = snapshot(1, 3, 8, false, 0);

        renderer.render(new RenderRequest(withBackground, 180, 120, RenderQuality.FULL),
                CancellationToken.NONE);
        renderer.render(new RenderRequest(withoutBackground, 180, 120, RenderQuality.FULL),
                CancellationToken.NONE);

        assertEquals(1, renderer.getCacheMisses());
        assertEquals(1, renderer.getCacheHits());
        assertEquals(1, renderer.getContourCacheMisses());
        assertEquals(1, renderer.getContourCacheHits());
        assertEquals(2, renderer.getLayerCacheMisses());
    }

    @Test
    void changedFamilyParameterInvalidatesFieldAndContourCaches() {
        final PlotRenderer renderer = new PlotRenderer();
        final List<Focus> foci = List.of(new Focus(-1, 0, 1), new Focus(1, 0, 2));
        final PlotSnapshot arithmetic = new PlotSnapshot(CurveType.POWER_MEAN, 1, foci,
                0.1, 4, 8, new Viewport(-2, 2, -2, 2),
                true, true, true, false, false, -1);
        final PlotSnapshot quadratic = new PlotSnapshot(CurveType.POWER_MEAN, 2, foci,
                0.1, 4, 8, new Viewport(-2, 2, -2, 2),
                true, true, true, false, false, -1);

        renderer.render(new RenderRequest(arithmetic, 100, 80, RenderQuality.FULL),
                CancellationToken.NONE);
        renderer.render(new RenderRequest(quadratic, 100, 80, RenderQuality.FULL),
                CancellationToken.NONE);

        assertEquals(2, renderer.getCacheMisses());
        assertEquals(2, renderer.getContourCacheMisses());
        assertEquals(0, renderer.getCacheHits());
    }

    @Test
    void changedGeometryInvalidatesFieldCache() {
        final PlotRenderer renderer = new PlotRenderer();
        renderer.render(new RenderRequest(snapshot(1, 3, 4, true, 0),
                80, 80, RenderQuality.FULL), CancellationToken.NONE);
        final PlotSnapshot moved = new PlotSnapshot(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(-0.5, 0, 1), new Focus(1, 0, 1)),
                1, 3, 4, new Viewport(-2, 2, -2, 2), true, true, true, false, false, 0);
        renderer.render(new RenderRequest(moved, 80, 80, RenderQuality.FULL), CancellationToken.NONE);

        assertEquals(2, renderer.getCacheMisses());
    }

    @Test
    void equivalentBoundsWithoutSamplingLineageDoNotReuseRendererCaches() {
        final int width = 129;
        final int height = 97;
        final Viewport initial = new Viewport(-2.3, 3.1, -1.7, 2.9);
        final Viewport panned = initial.panPixels(5, -3, width, height);
        final Viewport reconstructed = new Viewport(
                panned.xMin(), panned.xMax(), panned.yMin(), panned.yMax());
        assertEquals(panned, reconstructed);

        final List<Focus> foci = List.of(new Focus(-1, 0, 1), new Focus(1, 0, 1));
        final PlotSnapshot withLineage = new PlotSnapshot(
                CurveType.LIPSE, CurveType.LIPSE.defaultParameter(), foci,
                1, 3, 4, panned, true, true, true, false, false, -1);
        final PlotSnapshot withoutLineage = new PlotSnapshot(
                CurveType.LIPSE, CurveType.LIPSE.defaultParameter(), foci,
                1, 3, 4, reconstructed, true, true, true, false, false, -1);
        final PlotRenderer renderer = new PlotRenderer();

        renderer.render(new RenderRequest(withLineage, width, height, RenderQuality.FULL),
                CancellationToken.NONE);
        renderer.render(new RenderRequest(withoutLineage, width, height, RenderQuality.FULL),
                CancellationToken.NONE);

        assertEquals(2, renderer.getCacheMisses());
        assertEquals(2, renderer.getContourCacheMisses());
        assertEquals(2, renderer.getLayerCacheMisses());
    }

    @Test
    void honoursCancellation() {
        final PlotRenderer renderer = new PlotRenderer();

        assertThrows(RenderCancelledException.class, () -> renderer.render(
                new RenderRequest(snapshot(1, 3, 4, true, 0), 100, 100, RenderQuality.FULL),
                () -> true));
    }

    /** The token is polled throughout sampling and tracing, not just before the render starts. */
    @Test
    void honoursCancellationPartwayThroughTheRender() {
        final PlotRenderer renderer = new PlotRenderer();
        // Sampling may run on several threads, all polling the same token.
        final java.util.concurrent.atomic.AtomicInteger polls = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(RenderCancelledException.class, () -> renderer.render(
                new RenderRequest(snapshot(1, 3, 4, true, 0), 100, 100, RenderQuality.FULL),
                () -> polls.incrementAndGet() > 20));
        org.junit.jupiter.api.Assertions.assertTrue(polls.get() > 20,
                "cancelled before the render began: " + polls.get() + " polls");
    }

    @Test
    void generatesStableUniqueLinearAndLogarithmicLevels() {
        assertEquals(2, PlotRenderer.levels(1, 3, 3, false)[1], 1e-12);
        assertEquals(10, PlotRenderer.levels(1, 100, 3, true)[1], 1e-12);
        assertEquals(1, PlotRenderer.levels(2, 2, 20, false).length);
        final double[] extreme = PlotRenderer.levels(
                -Double.MAX_VALUE, Double.MAX_VALUE, 3, false);
        assertEquals(-Double.MAX_VALUE, extreme[0]);
        assertEquals(0, extreme[1]);
        assertEquals(Double.MAX_VALUE, extreme[2]);
        assertEquals(2, PlotRenderer.levels(1, Math.nextUp(1.0), 200, false).length);

        final double logarithmicMinimum = 3.1270742916138413e-84;
        final double logarithmicMaximum = 1.2345678901234567e123;
        final double[] logarithmic = PlotRenderer.levels(
                logarithmicMinimum, logarithmicMaximum, 17, true);
        assertEquals(Double.doubleToLongBits(logarithmicMinimum),
                Double.doubleToLongBits(logarithmic[0]));
        assertEquals(Double.doubleToLongBits(logarithmicMaximum),
                Double.doubleToLongBits(logarithmic[logarithmic.length - 1]));
    }

    /** In 919 of these 1152 lists the level between the negative and the positive ones was some 1e-17. */
    @Test
    void aLevelMeantToBeZeroIsZero() {
        for (final int hundredths : new int[]{5, 10, 20, 25, 30, 50, 100, 150}) {
            for (int below = 1; below <= 12; below++) {
                for (int above = 1; above <= 12; above++) {
                    final double[] levels = PlotRenderer.levels(-below * hundredths / 100.0,
                            above * hundredths / 100.0, below + above + 1, false);
                    assertEquals(below + above + 1, levels.length);
                    assertEquals(0.0, levels[below], levels[0] + ".." + levels[levels.length - 1]);
                }
            }
        }
        assertEquals(1e-9, PlotRenderer.levels(-1, 1 + 2e-9, 3, false)[1], 1e-16);
    }

    @Test
    void reportsWhenAFieldHasNoFiniteSamples() {
        final PlotSnapshot invalid = new PlotSnapshot(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(Double.MAX_VALUE, 0, Double.MAX_VALUE)),
                0, 1, 4, new Viewport(-1, 1, -1, 1),
                true, true, true, false, true, -1);

        final RenderResult result = new PlotRenderer().render(
                new RenderRequest(invalid, 40, 40, RenderQuality.FULL),
                CancellationToken.NONE);

        assertTrue(result.extrema().isEmpty());
        assertEquals(Color.WHITE.getRGB(), result.image().getRGB(2, 2));
    }

    @Test
    void legendOverlayDrawsWithoutInvalidatingTheStaticLayerCache() {
        final int width = 200;
        final int height = 140;
        final PlotRenderer renderer = new PlotRenderer();
        final PlotSnapshot plain = snapshot(1, 3, 8, true, -1);
        final PlotSnapshot legended = new PlotSnapshot(plain.curveType(),
                plain.familyParameter(), plain.foci(),
                plain.distanceMin(), plain.distanceMax(), plain.curveCount(), plain.viewport(),
                plain.showBackground(), plain.showExtrema(), plain.antiAlias(),
                plain.logSpacing(), true, plain.selectedFocusIndex());

        final RenderResult without = renderer.render(
                new RenderRequest(plain, width, height, RenderQuality.FULL),
                CancellationToken.NONE);
        final RenderResult with = renderer.render(
                new RenderRequest(legended, width, height, RenderQuality.FULL),
                CancellationToken.NONE);

        // The legend box occupies the top-right corner and only that corner.
        assertNotEquals(without.image().getRGB(width - 20, 20),
                with.image().getRGB(width - 20, 20));
        assertEquals(without.image().getRGB(10, height / 2),
                with.image().getRGB(10, height / 2));
        // The overlay is drawn per request; grid and static layer stay shared.
        assertEquals(1, renderer.getCacheMisses());
        assertEquals(1, renderer.getCacheHits());
        assertEquals(1, renderer.getLayerCacheMisses());
        assertEquals(1, renderer.getLayerCacheHits());
    }

    @Test
    void fullyOffscreenFocusMarkersDoNotWrapOntoTheCanvas() {
        final PlotSnapshot visibleOnly = new PlotSnapshot(CurveType.NEAREST,
                CurveType.NEAREST.defaultParameter(),
                List.of(new Focus(0, 0, 1)), 0, 2, 4,
                new Viewport(-1, 1, -1, 1),
                false, false, true, false, false, -1);
        final PlotSnapshot withFarDisabledFocus = new PlotSnapshot(CurveType.NEAREST,
                CurveType.NEAREST.defaultParameter(),
                List.of(new Focus(0, 0, 1), new Focus(Double.MAX_VALUE, 0, 0)),
                0, 2, 4, new Viewport(-1, 1, -1, 1),
                false, false, true, false, false, -1);
        final int width = 101;
        final int height = 101;

        final RenderResult expected = new PlotRenderer().render(
                new RenderRequest(visibleOnly, width, height, RenderQuality.FULL),
                CancellationToken.NONE);
        final RenderResult actual = new PlotRenderer().render(
                new RenderRequest(withFarDisabledFocus, width, height, RenderQuality.FULL),
                CancellationToken.NONE);

        assertArrayEquals(expected.image().getRGB(0, 0, width, height, null, 0, width),
                actual.image().getRGB(0, 0, width, height, null, 0, width));
    }

    @Test
    void legendSubsamplingKeepsBothEndpointsAndTheRowCap() {
        assertArrayEquals(new int[]{0, 1, 2}, PlotRenderer.legendLevelIndices(3, Integer.MAX_VALUE));
        final int[] subsampled = PlotRenderer.legendLevelIndices(200, Integer.MAX_VALUE);
        assertEquals(12, subsampled.length);
        assertEquals(0, subsampled[0]);
        assertEquals(199, subsampled[subsampled.length - 1]);
        for (int index = 1; index < subsampled.length; index++) {
            assertTrue(subsampled[index] > subsampled[index - 1]);
        }
        assertEquals(0, PlotRenderer.legendLevelIndices(0, Integer.MAX_VALUE).length);
        assertArrayEquals(new int[]{0, 50, 100, 149, 199},
                PlotRenderer.legendLevelIndices(200, 5));
        assertArrayEquals(new int[]{199}, PlotRenderer.legendLevelIndices(200, 1));
        assertEquals(0, PlotRenderer.legendLevelIndices(10, 0).length);
    }

    /** At its own minimum the field has a point and no curve, and beyond its maximum it has neither. */
    @Test
    void theLegendListsOnlyLevelsWithACurve() {
        final PlotSnapshot distance = new PlotSnapshot(CurveType.NEAREST,
                CurveType.NEAREST.defaultParameter(), List.of(new Focus(0, 0, 1)), 0, 6, 7,
                new Viewport(-4, 4, -4, 4), true, true, true, false, true, -1);
        final RenderPackage completed = new PlotRenderer().render(
                new RenderRequest(distance, 201, 201, RenderQuality.FULL),
                CancellationToken.NONE).renderPackage().orElseThrow();

        assertEquals(7, completed.levelCount());
        assertArrayEquals(new int[]{1, 2, 3, 4, 5}, PlotRenderer.legendLevels(completed, 12));
        assertArrayEquals(new int[]{1, 5}, PlotRenderer.legendLevels(completed, 2));
        final String svg = SvgPlotWriter.write(completed);
        assertTrue(svg.contains(">1.000<") && svg.contains(">5.000<"));
        assertFalse(svg.contains(">0.000<") || svg.contains(">6.000<"));
    }

    /** After 60 wheel notches the twelve rows of the legend showed two different numbers, after 80 one. */
    @Test
    void neighbouringLevelsAreToldApart() {
        for (final double span : new double[]{4, 0.1, 1e-4, 1e-9, 1e-13}) {
            final RenderResult result = distancesFrom5(span, 5 + span / 10, 5 + span * 0.9, 12);
            final String svg = SvgPlotWriter.write(result.renderPackage().orElseThrow());
            final List<String> rows = legendRows(svg);
            assertEquals(12, rows.size(), "span " + span);
            assertEquals(12, rows.stream().distinct().count(), "span " + span + ": " + rows);
            assertTrue(svg.contains("; levels " + rows.getLast() + " to " + rows.getFirst() + "<"), svg);
            if (span == 4) {
                assertEquals("5.400", rows.getLast());
            }
            // The legend in the picture has the same rows. Only their text is black in this part of it
            int left = 300;
            int right = 0;
            for (int y = 10; y < 290; y++) {
                for (int x = 100; x < 292; x++) {
                    if (result.image().getRGB(x, y) == Color.BLACK.getRGB()) {
                        left = Math.min(left, x);
                        right = Math.max(right, x);
                    }
                }
            }
            assertEquals(result.image().createGraphics().getFontMetrics().stringWidth(rows.getFirst()),
                    right - left + 1, 4, "width of " + rows.getFirst());
            assertTrue(svg.contains("y=\"8\" width=\"" + (38 + (int) Math.ceil(7.2 * rows.getFirst().length()))),
                    "room for " + rows.getFirst() + " in " + svg);
        }
    }

    /**
     * A level without neighbours is told apart from the other bound. With both bounds on one
     * place it looked like all the rest of the field after a deep zoom.
     */
    @Test
    void aSingleLevelIsToldApartFromTheField() {
        for (final double span : new double[]{4, 1e-4, 1e-9}) {
            final double level = 5 + span / 2;
            final List<String> alone = legendRows(SvgPlotWriter.write(
                    distancesFrom5(span, level, level, 12).renderPackage().orElseThrow()));
            assertEquals(1, alone.size(), "span " + span);
            assertEquals(level, Double.parseDouble(alone.getFirst()), span / 10, "span " + span);

            final List<String> beside = legendRows(SvgPlotWriter.write(
                    distancesFrom5(span, level, level + span / 1000, 1).renderPackage().orElseThrow()));
            assertEquals(level, Double.parseDouble(beside.getFirst()), span / 10_000, "span " + span);
            if (span == 4) {
                assertEquals(List.of("7.000", "7.0000"), List.of(alone.getFirst(), beside.getFirst()));
            }
        }
    }

    /** The distances from the origin in a square whose lower left corner is 5 away from it, with a legend. */
    private static RenderResult distancesFrom5(final double span, final double minimum,
            final double maximum, final int count) {
        return new PlotRenderer().render(new RenderRequest(new PlotSnapshot(CurveType.NEAREST,
                CurveType.NEAREST.defaultParameter(), List.of(new Focus(0, 0, 1)), minimum, maximum, count,
                new Viewport(5, 5 + span, 0, span), false, false, false, false, true, -1), 300, 300,
                RenderQuality.FULL), CancellationToken.NONE);
    }

    private static List<String> legendRows(final String svg) {
        return java.util.regex.Pattern.compile("<text[^>]*>([^<]*)<").matcher(svg).results()
                .map(row -> row.group(1)).toList();
    }

    @Test
    void rendersEveryCurveFamily() {
        final PlotRenderer renderer = new PlotRenderer();
        final List<Focus> foci = List.of(
                new Focus(-0.7, 0.1, 1),
                new Focus(0.8, -0.2, -0.75),
                new Focus(0.1, 1.1, 0.4));

        for (final CurveType type : CurveType.values()) {
            final double minimum = type == CurveType.POTENTIAL ? -3 : 0.05;
            final double maximum = type == CurveType.POTENTIAL ? 3 : 8;
            final PlotSnapshot snapshot = new PlotSnapshot(type, type.defaultParameter(), foci,
                    minimum, maximum, 9, new Viewport(-2, 2, -2, 2),
                    true, true, true, type.defaultLogSpacing(), false, -1);

            final RenderResult result = renderer.render(
                    new RenderRequest(snapshot, 96, 72, RenderQuality.FULL),
                    CancellationToken.NONE);

            assertEquals(96, result.image().getWidth());
            assertEquals(72, result.image().getHeight());
            assertTrue(result.extrema().isPresent(), type.name());
        }
        assertEquals(CurveType.values().length, renderer.getCacheMisses());
    }

    @Test
    void rendersMinimumSubnormalViewportAtFullAndPreviewQuality() {
        final PlotSnapshot tiny = new PlotSnapshot(CurveType.NEAREST,
                CurveType.NEAREST.defaultParameter(),
                List.of(new Focus(0, 0, 1)), 0, Double.MIN_VALUE, 2,
                new Viewport(0, Double.MIN_VALUE, 0, Double.MIN_VALUE),
                true, true, true, false, false, -1);
        final PlotRenderer renderer = new PlotRenderer();

        for (final RenderQuality quality : RenderQuality.values()) {
            final RenderResult result = renderer.render(
                    new RenderRequest(tiny, 5, 4, quality), CancellationToken.NONE);
            assertEquals(5, result.image().getWidth());
            assertEquals(4, result.image().getHeight());
            assertTrue(result.extrema().isPresent());
        }
    }

    @Test
    void rendersAViewportSpanningTheFullFiniteDoubleRange() {
        final double maximum = Double.MAX_VALUE;
        final PlotSnapshot fullRange = new PlotSnapshot(CurveType.NEAREST,
                CurveType.NEAREST.defaultParameter(),
                List.of(new Focus(0, 0, 1)), 0, maximum, 3,
                new Viewport(-maximum, maximum, -maximum, maximum),
                false, true, true, false, false, -1);
        final PlotRenderer renderer = new PlotRenderer();

        for (final int size : new int[] {2, 4}) {
            final RenderResult result = renderer.render(
                    new RenderRequest(fullRange, size, size, RenderQuality.FULL),
                    CancellationToken.NONE);
            assertEquals(size, result.image().getWidth());
            assertEquals(size, result.image().getHeight());
            assertEquals(size > 2, result.extrema().isPresent());
        }
    }

    /** Where the ink in a part of a white picture lies on the average, in pixels. */
    private static double[] darkCentre(final BufferedImage image, final int left, final int top,
            final int right, final int bottom) {
        double weight = 0;
        double x = 0;
        double y = 0;
        for (int row = top; row <= bottom; row++) {
            for (int column = left; column <= right; column++) {
                final Color color = new Color(image.getRGB(column, row));
                final int dark = 3 * 255 - color.getRed() - color.getGreen() - color.getBlue();
                weight += dark;
                x += dark * (double) column;
                y += dark * (double) row;
            }
        }
        return new double[]{x / weight, y / weight};
    }

    private static PlotSnapshot gaussian(final List<Focus> foci, final double sigma,
            final double minimum, final double maximum, final double reach) {
        return new PlotSnapshot(CurveType.GAUSSIAN, sigma, foci, minimum, maximum, 11,
                new Viewport(-reach, reach, -reach, reach), true, true, true, false, true, -1);
    }

    private static PlotSnapshot snapshot(final double minimum, final double maximum,
            final int count, final boolean background, final int selectedFocus) {
        return new PlotSnapshot(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(-1, 0, 1), new Focus(1, 0, 1)),
                minimum, maximum, count, new Viewport(-2, 2, -2, 2),
                background, true, true, false, false, selectedFocus);
    }
}
