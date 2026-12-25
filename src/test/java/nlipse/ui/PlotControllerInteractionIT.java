package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Frame;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import nlipse.model.PlotConfigIO;
import nlipse.model.PlotModel;
import nlipse.model.PlotSnapshot;
import nlipse.render.AsyncRenderService;
import nlipse.render.PlotRenderer;
import nlipse.render.RenderQuality;
import nlipse.render.Viewport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Canvas gestures through the controller's real listeners, run in CI under Xvfb. */
class PlotControllerInteractionIT {
    private static final int SIZE = 400;

    /** What every render in a window of {@link #withPlot} fails with, or null. */
    private static volatile RuntimeException renderFailure;

    /** Delete during a drag removed the dragged focus but kept its index, so the drag moved a neighbour. */
    @Test
    void deletingTheDraggedFocusEndsTheDrag() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final PlotConfig defaults = PlotConfig.defaults();
            final PlotModel model = new PlotModel(new PlotConfig(defaults.curveType(),
                    defaults.familyParameter(),
                    List.of(new Focus(-2, 0, 1), new Focus(2, 0, 1), new Focus(0, 2, 1)),
                    defaults.distanceMin(), defaults.distanceMax(), defaults.curveCount(),
                    new Viewport(-5, 5, -5, 5), defaults.showBackground(), defaults.showExtrema(),
                    defaults.antiAlias(), defaults.logSpacing(), defaults.showLegend()));
            final PlotWindow view = new PlotWindow(model.snapshot(), "drag regression");
            final PlotRenderer renderer = new PlotRenderer();
            final PlotController controller = new PlotController(model, view, renderer,
                    new AsyncRenderService(renderer), true);
            try {
                view.canvas.setSize(SIZE, SIZE);
                final Viewport viewport = model.getViewport();
                mouse(view, MouseEvent.MOUSE_PRESSED, (int) Math.round(viewport.pixelX(-2, SIZE)),
                        (int) Math.round(viewport.pixelY(0, SIZE)));
                view.canvas.getActionMap().get("delete").actionPerformed(
                        new ActionEvent(view.canvas, ActionEvent.ACTION_PERFORMED, "delete"));
                mouse(view, MouseEvent.MOUSE_DRAGGED, 10, 10);
                assertEquals(2, model.getFocusCount());
                assertEquals(new Focus(2, 0, 1), model.getFocus(0), "a neighbour moved with the drag");
                assertEquals(new Focus(0, 2, 1), model.getFocus(1));
            } finally {
                controller.close();
                view.dispose();
            }
        });
    }

    /**
     * The first render fits the stock levels to the field. Zooming out one notch
     * then went back to the levels nobody had seen, and the contours were gone but
     * for the corners.
     */
    @Test
    void theFirstZoomKeepsTheLevelsFittedAtTheStart() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            final List<Double> fitted = levels(model);
            assertTrue(fitted.get(0) < PlotConfig.defaults().distanceMin(), "not fitted: " + fitted);

            final int before = fullRenders.get();
            SwingUtilities.invokeAndWait(() -> wheel(view, 300, 300, 1));
            awaitFullRender(fullRenders, before);
            assertEquals(fitted, levels(model));
        });
    }

    /**
     * A potential opened from the setup dialog keeps the stock levels, and one
     * picked in the window was fitted up to the sample nearest to a focus. Either
     * way every contour lay within a few pixels of a focus.
     */
    @Test
    void aPotentialOpensWithContoursAcrossTheView() throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        final PlotConfig potential = new PlotConfig(CurveType.POTENTIAL,
                CurveType.POTENTIAL.defaultParameter(), stock.foci(), stock.distanceMin(),
                stock.distanceMax(), stock.curveCount(), stock.viewport(), stock.showBackground(),
                stock.showExtrema(), stock.antiAlias(), false, stock.showLegend());
        withPlot(potential, (model, view, controller, fullRenders) -> {
            final List<Double> opened = levels(model);
            assertTrue(opened.get(0) < 2 && opened.get(1) < 20, "levels at the start: " + opened);
        });
        withPlot(stock, (model, view, controller, fullRenders) -> {
            final int before = fullRenders.get();
            SwingUtilities.invokeAndWait(() -> view.curveType.setSelectedItem(CurveType.POTENTIAL));
            awaitFullRender(fullRenders, before);
            final List<Double> switched = levels(model);
            assertTrue(switched.get(0) < 2 && switched.get(1) < 20, "levels after the switch: " + switched);
        });
    }

    /**
     * Mouse events come every few milliseconds, a preview takes longer. Each event
     * used to cancel the running preview, so the plot stood still during a drag.
     */
    @Test
    void aDragShowsLivePreviews() throws Exception {
        withPlot(PlotConfig.defaults(), 30, true, (model, view, controller, fullRenders) -> {
            final int[] start = new int[2];
            SwingUtilities.invokeAndWait(() -> {
                final Focus dragged = model.getFocus(0);
                start[0] = (int) Math.round(model.getViewport().pixelX(dragged.x(), view.canvas.getWidth()));
                start[1] = (int) Math.round(model.getViewport().pixelY(dragged.y(), view.canvas.getHeight()));
                mouse(view, MouseEvent.MOUSE_PRESSED, start[0], start[1]);
            });
            awaitPreviews(view, step -> mouse(view, MouseEvent.MOUSE_DRAGGED, start[0] - step % 200, start[1]));

            final int before = fullRenders.get();
            SwingUtilities.invokeAndWait(() -> mouse(view, MouseEvent.MOUSE_RELEASED, start[0], start[1]));
            awaitFullRender(fullRenders, before);
            assertTrue(view.renderInfo.getText().startsWith("Full"), view.renderInfo.getText());
        });
    }

    /**
     * A held key repeats every 33 ms, and each time a full render was asked for at once, which
     * cancelled the one before. The plot stood still until the key was let go.
     */
    @Test
    void aHeldArrowKeyShowsLivePreviews() throws Exception {
        withPlot(PlotConfig.defaults(), 30, true, (model, view, controller, fullRenders) -> {
            SwingUtilities.invokeAndWait(() -> model.setSelectedFocusIndex(0));
            awaitPreviews(view, step -> press(view.canvas, "nudge-" + KeyEvent.VK_LEFT + "-0"));
            awaitPreviews(view, step -> press(view.distanceMin,
                    step / 200 % 2 == 0 ? "positiveUnitIncrement" : "negativeUnitIncrement"));
            step(fullRenders, () -> press(view.distanceMax, "negativeUnitIncrement"));
            assertTrue(view.renderInfo.getText().startsWith("Full"), view.renderInfo.getText());
        });
    }

    /** After a deep zoom the labels and the cursor showed the same number everywhere. */
    @Test
    void theNumbersStillDifferAfterADeepZoom() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> wheel(view, 300, 300, -80));
            final List<String> levels = numbers(view.distanceMinLabel.getText() + view.distanceMaxLabel.getText());
            assertEquals(4, levels.stream().distinct().count(), levels.toString());

            // The pointer rests where the wheel turned, but the levels have moved since then
            final List<String> resting = numbers(view.cursorInfo.getText());
            assertEquals(cursorAt(view, 300, 300), resting);
            assertCursorTellsPixelsApart(view);

            // With one knob pushed past the other there is no second level to tell the first one from
            step(fullRenders, () -> {
                view.distanceMax.setValue(500);
                view.distanceMin.setValue(600);
            });
            final List<String> level = numbers(view.distanceMinLabel.getText() + view.distanceMaxLabel.getText());
            assertEquals(level.get(0), level.get(2));
            assertEquals(3, level.stream().distinct().count(), level.toString());
            assertCursorTellsPixelsApart(view);
        });
    }

    private static void assertCursorTellsPixelsApart(final PlotWindow view) throws Exception {
        final List<String> cursor = new ArrayList<>(cursorAt(view, 300, 300));
        cursor.addAll(cursorAt(view, 301, 301));
        assertEquals(6, cursor.stream().distinct().count(), cursor.toString());
    }

    /**
     * The view was laid over the canvas whatever its shape: in the maximised window the
     * stock view drew circles 1.57 times as wide as high.
     */
    @Test
    void oneUnitIsEquallyLongInBothDirections() throws Exception {
        final Viewport region = PlotConfig.defaults().viewport();
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            assertFits(region, model, view);
            step(fullRenders, () -> view.setSize(760, 900));
            assertFits(region, model, view);
            step(fullRenders, () -> view.setSize(1300, 560));
            assertFits(region, model, view);

            step(fullRenders, () -> wheel(view, 100, 150, -3));
            assertRound(model, view);
            step(fullRenders, () -> pan(view, 60, -30));
            assertRound(model, view);
            step(fullRenders, () -> view.resetView.doClick());
            assertFits(region, model, view);
        });
    }

    /** After a zoom the window's edge moves over the plot; the plot itself stays where it is. */
    @Test
    void resizingAfterAZoomKeepsTheScaleAndTheCentre() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> wheel(view, 100, 150, -3));
            final Viewport zoomed = model.getViewport();
            final double step = (zoomed.xMax() - zoomed.xMin()) / (view.canvas.getWidth() - 1);

            step(fullRenders, () -> view.setSize(760, 900));
            final Viewport narrow = model.getViewport();
            assertRound(model, view);
            assertEquals(step, (narrow.xMax() - narrow.xMin()) / (view.canvas.getWidth() - 1), 1e-12);
            assertEquals(zoomed.xMin() + zoomed.xMax(), narrow.xMin() + narrow.xMax(), 1e-12);
            assertEquals(zoomed.yMin() + zoomed.yMax(), narrow.yMin() + narrow.yMax(), 1e-12);

            step(fullRenders, () -> view.setSize(1000, 700));
            assertEquals(zoomed, model.getViewport(), "back at the old size");
        });
    }

    /**
     * Some 200 wheel notches in, a short pan moves the samples but not the bounds, which round
     * to the same numbers. It has to count all the same, or only long strokes move the plot.
     */
    @Test
    void shortPansAddUpInADeepView() throws Exception {
        final double unit = Math.ulp(1.0);
        final Viewport deep = new Viewport(1, 1 + 40 * unit, 1, 1 + 40 * unit);
        withPlot(config(CurveType.LIPSE, 14.5, 45, 12, deep), (model, view, controller, fullRenders) -> {
            final Viewport before = model.getViewport();
            step(fullRenders, () -> {
                for (int stroke = 0; stroke < 100; stroke++) {
                    pan(view, 1, 0);
                }
            });
            final double pixel = (before.xMax() - before.xMin()) / (view.canvas.getWidth() - 1);
            assertEquals(100, (before.xMin() - model.getViewport().xMin()) / pixel, 20, "pixels moved");
        });
    }

    /** Asked for before the canvas has told its new size, an export must not take the view of the old one. */
    @Test
    void anExportFitsTheViewToTheCanvasAsItIs() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            final String[] answer = new String[1];
            step(fullRenders, () -> {
                view.setSize(1300, 560);
                view.validate();
                answer[0] = dialogAfter(view.exportSvg::doClick);
                assertRound(model, view);
            });
            assertEquals("Export not ready", answer[0]);
        });
    }

    /** A wider window shows more of the field, and more of the levels that were asked for. */
    @Test
    void levelsFollowAViewThatGrowsWithTheWindow() throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        final PlotConfig wide = new PlotConfig(stock.curveType(), stock.familyParameter(), stock.foci(),
                8, 100, stock.curveCount(), stock.viewport(), stock.showBackground(), stock.showExtrema(),
                stock.antiAlias(), stock.logSpacing(), stock.showLegend());
        withPlot(wide, (model, view, controller, fullRenders) -> {
            final List<Double> before = levels(model);
            step(fullRenders, () -> view.setSize(1300, 560));
            final List<Double> after = levels(model);
            assertEquals(8, after.get(0));
            assertTrue(after.get(1) > before.get(1) + 2, before + " became " + after);
        });
    }

    /**
     * A zoomed view shows part of the levels, and only that part was saved: the next start and
     * a load knew nothing of the others.
     */
    @Test
    void aSetupKeepsTheLevelsThatWereAskedFor(@TempDir final Path folder) throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        final PlotConfig wide = new PlotConfig(stock.curveType(), stock.familyParameter(), stock.foci(),
                0, 100, stock.curveCount(), stock.viewport(), stock.showBackground(), stock.showExtrema(),
                stock.antiAlias(), stock.logSpacing(), stock.showLegend());
        withPlot(wide, (model, view, controller, fullRenders) -> {
            assertTrue(levels(model).get(1) < 20, "not clamped: " + levels(model));
            assertEquals(0, controller.setup().distanceMin());
            assertEquals(100, controller.setup().distanceMax());

            step(fullRenders, () -> view.distanceMin.setValue(300));
            final double chosen = levels(model).get(0);
            step(fullRenders, () -> wheel(view, 300, 300, -4));
            final PlotSnapshot saved = model.snapshot();
            final Path file = folder.resolve("zoomed.properties");
            PlotConfigIO.save(file, controller.setup());
            assertEquals(chosen, PlotConfigIO.load(file).distanceMin());
            assertEquals(100, PlotConfigIO.load(file).distanceMax());

            step(fullRenders, () -> view.resetView.doClick());
            assertNotEquals(saved, model.snapshot());
            final PlotConfig loaded = PlotConfigIO.load(file);
            step(fullRenders, () -> controller.applySetup(loaded));
            assertEquals(saved, model.snapshot(), "the plot is not the one that was saved");
        });
    }

    /**
     * Typed levels that the opening view has none of were replaced for good by the levels fitted
     * instead. They were not saved, and zooming out never brought them.
     */
    @Test
    void chosenLevelsComeWhenTheViewReachesThem() throws Exception {
        final PlotConfig beyond = config(CurveType.LIPSE, 20, 40, 12, PlotConfig.defaults().viewport());
        withPlot(beyond, (model, view, controller, fullRenders) -> {
            assertTrue(levels(model).get(1) < 20, "not fitted: " + levels(model));
            assertEquals(20, controller.setup().distanceMin());
            assertEquals(40, controller.setup().distanceMax());
            step(fullRenders, () -> wheel(view, 290, 330, 8));
            assertEquals(List.of(20.0, 40.0), levels(model));
        });
        // Left over from another plot they stay away, or the contours in the middle would vanish
        withPlot(beyond, 0, false, (model, view, controller, fullRenders) -> {
            final List<Double> fitted = levels(model);
            step(fullRenders, () -> wheel(view, 290, 330, 8));
            assertEquals(fitted, levels(model));
            assertEquals(fitted.get(0), controller.setup().distanceMin());

            step(fullRenders, () -> controller.applySetup(beyond));
            assertEquals(20, controller.setup().distanceMin(), "those of a setup from a file belong to it");
        });
    }

    /** Closed before a family just picked had been fitted, the plot was saved with the old family's levels. */
    @Test
    void aFitStillToComeIsSavedAsTheStockLevels() throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        withPlot(stock, (model, view, controller, fullRenders) -> {
            final PlotSnapshot[] hasty = new PlotSnapshot[1];
            step(fullRenders, () -> {
                view.curveType.setSelectedItem(CurveType.POTENTIAL);
                hasty[0] = controller.setup();
            });
            assertEquals(CurveType.POTENTIAL, hasty[0].curveType());
            assertEquals(stock.distanceMin(), hasty[0].distanceMin());
            assertEquals(stock.distanceMax(), hasty[0].distanceMax());

            final PlotSnapshot settled = controller.setup();
            assertEquals(levels(model), List.of(settled.distanceMin(), settled.distanceMax()));
        });
    }

    /** Saved as shown, the view would grow with every window of another shape. */
    @Test
    void anUntouchedViewIsSavedAsItWasConfigured() throws Exception {
        final Viewport region = PlotConfig.defaults().viewport();
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> view.setSize(760, 900));
            assertEquals(region, controller.setup().viewport());
            SwingUtilities.invokeAndWait(() -> wheel(view, 100, 150, 0));
            assertEquals(region, controller.setup().viewport(), "after a wheel event without a rotation");
            step(fullRenders, () -> wheel(view, 100, 150, 1));
            assertEquals(model.getViewport(), controller.setup().viewport());
            step(fullRenders, () -> view.resetView.doClick());
            assertEquals(region, controller.setup().viewport());
        });
    }

    /** The centre of the view shown is off by the rounding of its wider bounds: 1.2000000000000002. */
    @Test
    void addPutsTheFocusInTheCentreOfTheConfiguredRegion() throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        final PlotConfig high = new PlotConfig(stock.curveType(), stock.familyParameter(), stock.foci(),
                stock.distanceMin(), stock.distanceMax(), stock.curveCount(), new Viewport(0.7, 1.7, -8, 0.1),
                stock.showBackground(), stock.showExtrema(), stock.antiAlias(), stock.logSpacing(), stock.showLegend());
        withPlot(high, (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> view.addFocus.doClick());
            assertEquals(new Focus(1.2, -3.95, 1), model.getFocus(stock.foci().size()));
        });
    }

    /**
     * Nobody chose the stock levels, but they were fitted only where they missed the field
     * or beside a pole. In a view of 20 by 20 the n-ellipse had no contours in the middle,
     * the power mean none but in one corner.
     */
    @Test
    void theStockLevelsAreFittedInEveryView() throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        for (final CurveType type : List.of(CurveType.LIPSE, CurveType.POWER_MEAN)) {
            final PlotConfig wide = new PlotConfig(type, type.defaultParameter(), stock.foci(),
                    stock.distanceMin(), stock.distanceMax(), stock.curveCount(),
                    new Viewport(-10, 10, -10, 10), stock.showBackground(), stock.showExtrema(),
                    stock.antiAlias(), stock.logSpacing(), stock.showLegend());
            withPlot(wide, (model, view, controller, fullRenders) -> {
                final List<Double> opened = levels(model);
                step(fullRenders, () -> view.fitDistance.doClick());
                assertEquals(levels(model), opened, type + " did not open fitted");

                // A setup from a file opens like one from the dialog
                step(fullRenders, () -> wheel(view, 100, 150, -4));
                step(fullRenders, () -> controller.applySetup(wide));
                assertFits(wide.viewport(), model, view);
                assertEquals(opened, levels(model), type + " was not fitted after a load");
            });
        }
    }

    /**
     * The levels of a Cassini product are spaced logarithmically, but a fit left all that lies
     * below 5% of the largest value without a curve, the ovals around single foci with it. The
     * left end of "Level min" was the sample nearest to a focus: 5e-17, or 0 for a focus set
     * with the mouse, and then the levels became linear without a word.
     */
    @Test
    void cassiniLevelsReachTheOvalsAroundTheFoci() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> view.curveType.setSelectedItem(CurveType.CASSIN));
            final double lowest = levels(model).get(0);
            assertTrue(lowest > 0.5 && lowest < 3, "fitted to " + levels(model));

            step(fullRenders, () -> {
                mouse(view, MouseEvent.MOUSE_PRESSED, 60, 80);
                mouse(view, MouseEvent.MOUSE_RELEASED, 60, 80);
            });
            assertTrue(view.distanceMinLabel.getText().contains("(field min: 0.0000)"),
                    "the new focus is not on a sample: " + view.distanceMinLabel.getText());
            step(fullRenders, () -> view.fitDistance.doClick());
            final double fitted = levels(model).get(0);
            step(fullRenders, () -> view.distanceMin.setValue(1));
            step(fullRenders, () -> view.distanceMin.setValue(0));
            assertEquals(fitted, levels(model).get(0), "the left end is where a fit starts");
        });
    }

    /**
     * Every pan, zoom, resize and load clamps the levels. Any that could still move then would
     * do so at a pan by one pixel, and a saved plot would open with others than it had.
     */
    @Test
    void levelsDoNotMoveAtTheNextPanOrLoad(@TempDir final Path folder) throws Exception {
        final PlotConfig stock = PlotConfig.defaults();
        final PlotConfig fromZero = new PlotConfig(stock.curveType(), stock.familyParameter(), stock.foci(),
                0, 12, stock.curveCount(), stock.viewport(), stock.showBackground(), stock.showExtrema(),
                stock.antiAlias(), stock.logSpacing(), stock.showLegend());
        withPlot(fromZero, (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> view.logSpacing.doClick());
            assertAPanMovesNoLevel(model, view, fullRenders);
            step(fullRenders, () -> view.distanceMax.setValue(20));
            assertAPanMovesNoLevel(model, view, fullRenders);
            assertALoadMovesNoLevel(folder, model, controller, fullRenders);
            step(fullRenders, () -> view.fitDistance.doClick());
            assertAPanMovesNoLevel(model, view, fullRenders);
            assertALoadMovesNoLevel(folder, model, controller, fullRenders);
        });
        // A zero stays in an even spacing and has no place in a logarithmic one
        withPlot(config(CurveType.NEAREST, 0, 3, 4, stock.viewport()), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> view.logSpacing.doClick());
            assertTrue(levels(model).get(0) > 0.01, "logarithmic from " + levels(model));
            assertAPanMovesNoLevel(model, view, fullRenders);
            step(fullRenders, () -> view.logSpacing.doClick());
            assertEquals(List.of(0.0, 3.0), levels(model));
        });
    }

    /**
     * The lowest of levels typed from below the field is drawn a little inside it. If that were
     * a share of the view, all contours but the highest would move with every zoom out. And
     * levels typed from 0 on to get round values, such as 1, 2 and 3, have to keep them.
     */
    @Test
    void levelsStayWhereTheyAreWhenMoreOfTheFieldComesIntoSight() throws Exception {
        final Viewport region = PlotConfig.defaults().viewport();
        withPlot(config(CurveType.LIPSE, 0, 12, 12, region), (model, view, controller, fullRenders) -> {
            final List<Double> opened = levels(model);
            step(fullRenders, () -> wheel(view, 290, 330, 3));
            assertEquals(opened.get(0), levels(model).get(0), 1e-3);
            step(fullRenders, () -> pan(view, 90, 60));
            assertEquals(opened.get(0), levels(model).get(0), 1e-3);
            assertEquals(12, levels(model).get(1));
        });
        withPlot(config(CurveType.NEAREST, 0, 3, 4, region), (model, view, controller, fullRenders) -> {
            assertEquals(List.of(0.0, 3.0), levels(model));
            step(fullRenders, () -> wheel(view, 290, 330, 3));
            assertEquals(List.of(0.0, 3.0), levels(model));
        });
    }

    /**
     * Beside a focus on a sample the sliders reach down to 0, where the nearest distance has
     * points and no curve. The knob must not spring back from there to the first curve.
     */
    @Test
    void aSliderStaysAtItsLeftEnd() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> {
                view.curveType.setSelectedItem(CurveType.NEAREST);
                mouse(view, MouseEvent.MOUSE_PRESSED, 60, 80);
                mouse(view, MouseEvent.MOUSE_RELEASED, 60, 80);
            });
            assertTrue(view.distanceMinLabel.getText().contains("(field min: 0.0000)"),
                    "the new focus is not on a sample: " + view.distanceMinLabel.getText());
            step(fullRenders, () -> view.distanceMin.setValue(0));
            assertEquals(0, levels(model).get(0));
            assertEquals(0, view.distanceMin.getValue());
            assertAPanMovesNoLevel(model, view, fullRenders);
        });
    }

    /** The labels showed a guess from the stock levels as the field's range until the first picture came. */
    @Test
    void theLevelLabelsDoNotInventAField() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final PlotModel model = new PlotModel(PlotConfig.defaults());
            final PlotWindow view = new PlotWindow(model.snapshot(), "labels");
            final PlotRenderer renderer = new PlotRenderer();
            final PlotController controller = new PlotController(model, view, renderer,
                    new AsyncRenderService(renderer), true);
            try {
                assertTrue(view.distanceMinLabel.getText().contains("unavailable"), view.distanceMinLabel.getText());
                assertTrue(view.distanceMaxLabel.getText().contains("unavailable"), view.distanceMaxLabel.getText());
            } finally {
                controller.close();
                view.dispose();
            }
        });
    }

    /** Grabbed beside its middle, a focus jumped to the pointer: a move by one pixel made (1.93, 0.02) of (2, 0). */
    @Test
    void aGrabbedFocusDoesNotJump() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> step(fullRenders, () -> {
            final Focus grabbed = model.getFocus(0);
            final Viewport shown = model.getViewport();
            final double pixel = (shown.xMax() - shown.xMin()) / (view.canvas.getWidth() - 1);
            final int x = (int) shown.pixelX(grabbed.x(), view.canvas.getWidth()) - 8;
            final int y = (int) shown.pixelY(grabbed.y(), view.canvas.getHeight()) - 4;
            mouse(view, MouseEvent.MOUSE_PRESSED, x, y);
            mouse(view, MouseEvent.MOUSE_DRAGGED, x + 1, y + 30);
            assertEquals(grabbed.x() + pixel, model.getFocus(0).x(), 1e-9);
            assertEquals(grabbed.y() - 30 * pixel, model.getFocus(0).y(), 1e-9);
            mouse(view, MouseEvent.MOUSE_RELEASED, x + 1, y + 30);

            // A new one has its middle at the pointer from the start
            mouse(view, MouseEvent.MOUSE_PRESSED, 60, 80);
            mouse(view, MouseEvent.MOUSE_DRAGGED, 95, 101);
            assertEquals(new Focus(shown.worldX(95, view.canvas.getWidth()),
                    shown.worldY(101, view.canvas.getHeight()), 1), model.getFocus(3));
            mouse(view, MouseEvent.MOUSE_RELEASED, 95, 101);
        }));
    }

    /**
     * A click that trembles gives the focus its old coordinates back. The pointer's and the distance
     * to it can add up to 0.09999999999999998 instead of 0.1, and the table and a saved setup would
     * show that.
     */
    @Test
    void aFocusMovedBackHasItsOldCoordinates() throws Exception {
        final Focus focus = new Focus(0.1, -0.05, 1);
        withPlot(config(List.of(focus, new Focus(15, 0, 1)), new Viewport(-20, 20, -20, 20)),
                (model, view, controller, fullRenders) -> step(fullRenders, () -> {
                    final Point middle = pixel(focus, model, view);
                    for (int beside = -7; beside <= 7; beside++) {
                        final int x = middle.x + beside;
                        final int y = middle.y - beside;
                        mouse(view, MouseEvent.MOUSE_PRESSED, x, y);
                        mouse(view, MouseEvent.MOUSE_DRAGGED, x + 1, y);
                        assertNotEquals(focus.x(), model.getFocus(0).x());
                        assertEquals(focus.y(), model.getFocus(0).y(), "moved to the side only");
                        mouse(view, MouseEvent.MOUSE_DRAGGED, x, y);
                        assertEquals(focus, model.getFocus(0), "grabbed " + beside + " pixels beside its middle");
                        mouse(view, MouseEvent.MOUSE_RELEASED, x, y);
                    }
                }));
    }

    /** Dragged beyond the edge of a view that reaches to the largest numbers, a focus threw an exception. */
    @Test
    void aFocusDraggedBeyondAllNumbersStays() throws Exception {
        final Focus focus = new Focus(1.2e308, 0, 1);
        withPlot(config(List.of(focus, new Focus(0, 1e308, 1)), new Viewport(-1.7e308, 1.7e308, -1.7e308, 1.7e308)),
                (model, view, controller, fullRenders) -> step(fullRenders, () -> {
                    final Point middle = pixel(focus, model, view);
                    mouse(view, MouseEvent.MOUSE_PRESSED, middle.x, middle.y);
                    mouse(view, MouseEvent.MOUSE_DRAGGED, 5 * view.canvas.getWidth(), middle.y);
                    assertEquals(focus, model.getFocus(0));
                    mouse(view, MouseEvent.MOUSE_DRAGGED, middle.x - 9, middle.y);
                    assertNotEquals(focus, model.getFocus(0), "the drag goes on when the pointer is back");
                    mouse(view, MouseEvent.MOUSE_RELEASED, middle.x - 9, middle.y);
                }));
    }

    /**
     * Released while the wheel button was down as well, a focus went on with that one. A pan or a
     * mere click of the wheel in between must not end its drag, though.
     */
    @Test
    void theLeftButtonHoldsAFocusUntilItIsReleased() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> step(fullRenders, () -> {
            final Viewport start = model.getViewport();
            final Point at = pixel(model.getFocus(0), model, view);
            mouse(view, MouseEvent.MOUSE_PRESSED, at.x, at.y);
            mouse(view, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON2, at.x, at.y);
            mouse(view, MouseEvent.MOUSE_DRAGGED, MouseEvent.BUTTON2, at.x - 20, at.y);
            mouse(view, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON2, at.x - 20, at.y);
            final PlotSnapshot panned = model.snapshot();
            assertNotEquals(start, panned.viewport());
            mouse(view, MouseEvent.MOUSE_DRAGGED, at.x - 50, at.y);
            assertNotEquals(panned.foci(), model.getFociCopy(), "the left button has lost the focus");
            assertEquals(panned.viewport(), model.getViewport());

            mouse(view, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON2, at.x - 50, at.y);
            mouse(view, MouseEvent.MOUSE_RELEASED, at.x - 50, at.y);
            final List<Focus> dropped = model.getFociCopy();
            mouse(view, MouseEvent.MOUSE_DRAGGED, MouseEvent.BUTTON2, at.x - 80, at.y);
            assertEquals(dropped, model.getFociCopy(), "the focus goes on with the wheel button");
            mouse(view, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON2, at.x - 80, at.y);
        }));
    }

    /** Turned while the middle button pans, the wheel zoomed until the next move took it back. */
    @Test
    void theWheelRestsDuringAPan() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> step(fullRenders, () -> {
            mouse(view, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON2, 200, 200);
            mouse(view, MouseEvent.MOUSE_DRAGGED, MouseEvent.BUTTON2, 220, 200);
            final Viewport panned = model.getViewport();
            wheel(view, 220, 200, -3);
            assertEquals(panned, model.getViewport());
            mouse(view, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON2, 220, 200);
            wheel(view, 220, 200, -3);
            assertNotEquals(panned, model.getViewport(), "the wheel still rests after the pan");
        }));
    }

    /**
     * The box of a failed export gets the release that should end a drag. The focus or the view
     * then went along with the next drag of any button.
     */
    @Test
    void aDragEndsWhenAnotherWindowComesUp() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            for (final int button : List.of(MouseEvent.BUTTON1, MouseEvent.BUTTON2)) {
                step(fullRenders, () -> {
                    final Point at = pixel(model.getFocus(0), model, view);
                    final PlotSnapshot before = model.snapshot();
                    mouse(view, MouseEvent.MOUSE_PRESSED, button, at.x, at.y);
                    mouse(view, MouseEvent.MOUSE_DRAGGED, button, at.x + 10, at.y + 10);
                    final PlotSnapshot dragged = model.snapshot();
                    assertNotEquals(before, dragged);
                    for (final WindowListener listener : view.getWindowListeners()) {
                        listener.windowDeactivated(new WindowEvent(view, WindowEvent.WINDOW_DEACTIVATED));
                    }
                    mouse(view, MouseEvent.MOUSE_DRAGGED, MouseEvent.BUTTON3, at.x + 60, at.y + 60);
                    assertEquals(dragged, model.snapshot(), "the drag with button " + button + " goes on");
                });
            }
        });
    }

    /**
     * The plot is drawn behind the box of a failed export, too. Its status line went on naming the
     * export, and then nothing changed it any more.
     */
    @Test
    void aFailedExportIsNotNamedAsRunning(@TempDir final Path folder) throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            SwingUtilities.invokeAndWait(() -> choose(view.exportSvg, folder.resolve("missing").resolve("plot.svg")));
            final JDialog box = awaitDialog("Export SVG failed");
            step(fullRenders, view.showExtrema::doClick);
            SwingUtilities.invokeAndWait(() -> {
                box.dispose();
                assertTrue(view.renderInfo.getText().startsWith("Full"), view.renderInfo.getText());
                assertFalse(view.renderInfo.getText().contains("export"), view.renderInfo.getText());
            });
        });
    }

    /** README and the window promise it, but with the keyboard in the table the key opened an editor. */
    @Test
    void deleteInTheTableRemovesTheSelectedFocus() throws Exception {
        final List<Focus> foci = PlotConfig.defaults().foci();
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> step(fullRenders, () -> {
            view.focusTable.setRowSelectionInterval(1, 1);
            view.focusTable.editCellAt(1, 2);
            press(view.focusTable, KeyEvent.VK_DELETE);
            assertEquals(foci, model.getFociCopy(), "during an edit the key belongs to the number");
            view.focusTable.getCellEditor().cancelCellEditing();
            press(view.focusTable, KeyEvent.VK_DELETE);
            assertEquals(List.of(foci.get(0), foci.get(2)), model.getFociCopy());
            press(view.focusTable, KeyEvent.VK_DELETE);
            assertEquals(2, model.getFocusCount(), "nothing is selected any more");
        }));
    }

    /** A focus added or chosen in the plot was selected in the table, but out of sight in a long one. */
    @Test
    void theTableShowsTheFocusChosenInThePlot() throws Exception {
        final List<Focus> many = IntStream.range(0, 40).mapToObj(index -> new Focus(index / 20.0 - 1, 0, 1)).toList();
        withPlot(config(many, PlotConfig.defaults().viewport()), (model, view, controller, fullRenders) -> {
            step(fullRenders, () -> {
                mouse(view, MouseEvent.MOUSE_PRESSED, 60, 80);
                mouse(view, MouseEvent.MOUSE_RELEASED, 60, 80);
                assertInSight(view.focusTable, 40);
            });
            step(fullRenders, () -> {
                final Point at = pixel(many.get(0), model, view);
                mouse(view, MouseEvent.MOUSE_PRESSED, at.x, at.y);
                mouse(view, MouseEvent.MOUSE_RELEASED, at.x, at.y);
                assertInSight(view.focusTable, 0);
            });
            step(fullRenders, () -> {
                view.addFocus.doClick();
                assertInSight(view.focusTable, 41);
            });
        });
    }

    /** Next to a picture the window said only that rendering had failed, and never why. */
    @Test
    void aFailedRenderTellsTheReason() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, controller, fullRenders) -> {
            renderFailure = new IllegalStateException("no memory");
            try {
                SwingUtilities.invokeAndWait(view.showExtrema::doClick);
                final long deadline = System.nanoTime() + 60_000_000_000L;
                while (!view.renderInfo.getText().equals("Rendering failed: no memory")) {
                    assertTrue(System.nanoTime() < deadline, view.renderInfo.getText());
                    Thread.sleep(20);
                }
                SwingUtilities.invokeAndWait(() -> {
                    final BufferedImage failed = PlotCanvasTest.paint(view.canvas);
                    view.canvas.setMessage("Rendering failed: no memory");
                    assertArrayEquals(PlotCanvasTest.pixels(PlotCanvasTest.paint(view.canvas)),
                            PlotCanvasTest.pixels(failed), "the note over the plot does not give the reason");
                });
            } finally {
                renderFailure = null;
            }
            step(fullRenders, view.showExtrema::doClick);
            assertTrue(view.renderInfo.getText().startsWith("Full"), view.renderInfo.getText());
        });
    }

    private static void assertInSight(final JTable table, final int row) {
        assertEquals(row, table.getSelectedRow());
        final Rectangle shown = ((JViewport) table.getParent()).getViewRect();
        assertTrue(shown.contains(table.getCellRect(row, 0, true)), "row " + row + " is not within " + shown);
    }

    /** What a key does to a table that has the keyboard. */
    static void press(final JTable table, final int key) {
        final Object action = table.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, 0));
        assertNotNull(action, "the table has no use for the key");
        table.getActionMap().get(action).actionPerformed(
                new ActionEvent(table, ActionEvent.ACTION_PERFORMED, String.valueOf(action)));
    }

    /** One unit is as many pixels wide as it is high. */
    private static void assertRound(final PlotModel model, final PlotWindow view) {
        final Viewport shown = model.getViewport();
        assertEquals(1, (shown.xMax() - shown.xMin()) / (view.canvas.getWidth() - 1)
                / ((shown.yMax() - shown.yMin()) / (view.canvas.getHeight() - 1)), 1e-12, shown.toString());
    }

    /** The whole region is in sight, as large as the canvas allows. */
    private static void assertFits(final Viewport region, final PlotModel model, final PlotWindow view) {
        assertRound(model, view);
        final Viewport shown = model.getViewport();
        assertTrue(shown.xMin() <= region.xMin() && shown.xMax() >= region.xMax()
                && shown.yMin() <= region.yMin() && shown.yMax() >= region.yMax(), shown.toString());
        assertTrue(shown.xMin() == region.xMin() && shown.xMax() == region.xMax()
                || shown.yMin() == region.yMin() && shown.yMax() == region.yMax(), shown.toString());
    }

    private static void assertAPanMovesNoLevel(final PlotModel model, final PlotWindow view,
            final AtomicInteger fullRenders) throws Exception {
        final List<Double> put = levels(model);
        step(fullRenders, () -> pan(view, 1, 0));
        final List<Double> panned = levels(model);
        assertEquals(put.get(0), panned.get(0), 1e-3, put + " became " + panned);
        assertEquals(put.get(1), panned.get(1), 1e-3, put + " became " + panned);
    }

    private static void assertALoadMovesNoLevel(final Path folder, final PlotModel model,
            final PlotController controller, final AtomicInteger fullRenders) throws Exception {
        final List<Double> put = levels(model);
        final Path file = folder.resolve("levels.properties");
        PlotConfigIO.save(file, controller.setup());
        final PlotConfig loaded = PlotConfigIO.load(file);
        step(fullRenders, () -> controller.applySetup(loaded));
        assertEquals(put, levels(model), "saved and loaded");
    }

    /** The title of the modal dialog that an action on the event thread opens. It is closed at once. */
    private static String dialogAfter(final Runnable action) {
        final String[] title = new String[1];
        final Timer closing = new Timer(50, event -> {
            for (final Window window : Window.getWindows()) {
                if (window instanceof JDialog dialog && dialog.isShowing()) {
                    title[0] = dialog.getTitle();
                    dialog.dispose();
                }
            }
        });
        closing.start();
        action.run();
        closing.stop();
        return title[0];
    }

    /** Presses a button that asks for a file, and gives it this one. */
    private static void choose(final JButton button, final Path file) {
        final Timer choosing = new Timer(50, event -> {
            for (final JDialog dialog : dialogs()) {
                if (dialog.getContentPane().getComponent(0) instanceof JFileChooser chooser) {
                    chooser.setSelectedFile(file.toFile());
                    chooser.approveSelection();
                }
            }
        });
        choosing.start();
        button.doClick();
        choosing.stop();
    }

    private static JDialog awaitDialog(final String title) throws Exception {
        final long deadline = System.nanoTime() + 60_000_000_000L;
        while (true) {
            for (final JDialog dialog : dialogs()) {
                if (title.equals(dialog.getTitle())) {
                    return dialog;
                }
            }
            assertTrue(System.nanoTime() < deadline, "no box '" + title + "' within a minute");
            Thread.sleep(20);
        }
    }

    private static List<JDialog> dialogs() {
        return Stream.of(Window.getWindows()).filter(Window::isShowing)
                .filter(JDialog.class::isInstance).map(JDialog.class::cast).toList();
    }

    private static PlotConfig config(final List<Focus> foci, final Viewport viewport) {
        final PlotConfig stock = PlotConfig.defaults();
        return new PlotConfig(stock.curveType(), stock.familyParameter(), foci, stock.distanceMin(),
                stock.distanceMax(), stock.curveCount(), viewport, stock.showBackground(), stock.showExtrema(),
                stock.antiAlias(), stock.logSpacing(), stock.showLegend());
    }

    private static PlotConfig config(final CurveType type, final double distanceMin,
            final double distanceMax, final int curveCount, final Viewport viewport) {
        final PlotConfig stock = PlotConfig.defaults();
        return new PlotConfig(type, type.defaultParameter(), stock.foci(), distanceMin, distanceMax,
                curveCount, viewport, stock.showBackground(), stock.showExtrema(), stock.antiAlias(),
                type.defaultLogSpacing(), stock.showLegend());
    }

    /** Repeats a gesture every few milliseconds until five previews have been shown meanwhile. */
    private static void awaitPreviews(final PlotWindow view, final IntConsumer gesture) throws Exception {
        final AtomicInteger previews = new AtomicInteger();
        final PropertyChangeListener counter = event -> {
            if (((String) event.getNewValue()).startsWith("Preview")) {
                previews.incrementAndGet();
            }
        };
        SwingUtilities.invokeAndWait(() -> view.renderInfo.addPropertyChangeListener("text", counter));
        final long deadline = System.nanoTime() + 60_000_000_000L;
        for (int step = 1; previews.get() < 5; step++) {
            assertTrue(System.nanoTime() < deadline, "only " + previews + " previews in a minute");
            final int now = step;
            SwingUtilities.invokeAndWait(() -> gesture.accept(now));
            Thread.sleep(8);
        }
        SwingUtilities.invokeAndWait(() -> view.renderInfo.removePropertyChangeListener("text", counter));
    }

    /** What a key bound to this action does. */
    private static void press(final JComponent component, final String action) {
        component.getActionMap().get(action).actionPerformed(
                new ActionEvent(component, ActionEvent.ACTION_PERFORMED, action));
    }

    private static List<String> numbers(final String text) {
        return Pattern.compile("-?\\d+\\.\\d+").matcher(text).results().map(found -> found.group()).toList();
    }

    /** The coordinates and the value that the side panel shows for a place in the plot. */
    private static List<String> cursorAt(final PlotWindow view, final int x, final int y) throws Exception {
        SwingUtilities.invokeAndWait(() -> view.canvas.dispatchEvent(new MouseEvent(view.canvas,
                MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0, false)));
        final long deadline = System.nanoTime() + 60_000_000_000L;
        while (view.cursorInfo.getText().endsWith("…")) {
            assertTrue(System.nanoTime() < deadline, "no value for the cursor within a minute");
            Thread.sleep(10);
        }
        return numbers(view.cursorInfo.getText());
    }

    /** Does something on the event thread and waits for the picture that follows. */
    private static void step(final AtomicInteger fullRenders, final Runnable action) throws Exception {
        final int before = fullRenders.get();
        SwingUtilities.invokeAndWait(action);
        awaitFullRender(fullRenders, before);
    }

    @FunctionalInterface
    private interface PlotAction {
        void accept(PlotModel model, PlotWindow view, PlotController controller,
                AtomicInteger fullRenders) throws Exception;
    }

    /** Opens a real window on a configuration, waits for its first full render and runs the action. */
    private static void withPlot(final PlotConfig config, final PlotAction action) throws Exception {
        withPlot(config, 0, true, action);
    }

    private static void withPlot(final PlotConfig config, final long previewMillis,
            final boolean levelsChosen, final PlotAction action) throws Exception {
        final PlotModel model = new PlotModel(config);
        final PlotRenderer renderer = new PlotRenderer();
        final AtomicInteger fullRenders = new AtomicInteger();
        final AsyncRenderService service = new AsyncRenderService((request, token) -> {
            if (request.quality() == RenderQuality.PREVIEW) {
                final long end = System.nanoTime() + previewMillis * 1_000_000;
                while (System.nanoTime() < end) {
                    token.throwIfCancelled();
                    Thread.onSpinWait();
                }
            }
            if (renderFailure != null) {
                throw renderFailure;
            }
            final var result = renderer.render(request, token);
            if (result.quality() == RenderQuality.FULL) {
                fullRenders.incrementAndGet();
            }
            return result;
        });
        final PlotWindow[] view = new PlotWindow[1];
        final PlotController[] controller = new PlotController[1];
        SwingUtilities.invokeAndWait(() -> {
            view[0] = new PlotWindow(model.snapshot(), "level regression");
            controller[0] = new PlotController(model, view[0], renderer, service, levelsChosen);
            view[0].setExtendedState(Frame.NORMAL);
            view[0].setSize(1000, 700);
            view[0].setVisible(true);
        });
        try {
            awaitFullRender(fullRenders, 0);
            action.accept(model, view[0], controller[0], fullRenders);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                controller[0].close();
                view[0].dispose();
            });
        }
    }

    /** Waits for a full render after the first {@code before}, and until none has followed for a second. */
    private static void awaitFullRender(final AtomicInteger fullRenders, final int before) throws Exception {
        final long deadline = System.nanoTime() + 60_000_000_000L;
        int seen = before;
        int quiet = 0;
        while (seen == before || quiet < 10) {
            assertTrue(System.nanoTime() < deadline, "no settled full render within a minute");
            Thread.sleep(100);
            quiet = fullRenders.get() == seen ? quiet + 1 : 0;
            seen = fullRenders.get();
        }
    }

    private static List<Double> levels(final PlotModel model) throws Exception {
        final double[] levels = new double[2];
        SwingUtilities.invokeAndWait(() -> {
            levels[0] = model.getDistanceMin();
            levels[1] = model.getDistanceMax();
        });
        return List.of(levels[0], levels[1]);
    }

    private static Point pixel(final Focus focus, final PlotModel model, final PlotWindow view) {
        final Viewport shown = model.getViewport();
        return new Point((int) Math.round(shown.pixelX(focus.x(), view.canvas.getWidth())),
                (int) Math.round(shown.pixelY(focus.y(), view.canvas.getHeight())));
    }

    private static void mouse(final PlotWindow view, final int id, final int x, final int y) {
        mouse(view, id, MouseEvent.BUTTON1, x, y);
    }

    private static void mouse(final PlotWindow view, final int id, final int button, final int x, final int y) {
        view.canvas.dispatchEvent(new MouseEvent(view.canvas, id, System.currentTimeMillis(),
                InputEvent.getMaskForButton(button), x, y, 1, false, button));
    }

    private static void pan(final PlotWindow view, final int dx, final int dy) {
        mouse(view, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON2, 200, 200);
        mouse(view, MouseEvent.MOUSE_DRAGGED, MouseEvent.BUTTON2, 200 + dx, 200 + dy);
        mouse(view, MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON2, 200 + dx, 200 + dy);
    }

    private static void wheel(final PlotWindow view, final int x, final int y, final int notches) {
        view.canvas.dispatchEvent(new MouseWheelEvent(view.canvas, MouseEvent.MOUSE_WHEEL,
                System.currentTimeMillis(), 0, x, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, notches));
    }
}
