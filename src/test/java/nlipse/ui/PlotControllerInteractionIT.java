package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import nlipse.model.PlotModel;
import nlipse.render.AsyncRenderService;
import nlipse.render.PlotRenderer;
import nlipse.render.RenderQuality;
import nlipse.render.Viewport;
import org.junit.jupiter.api.Test;

/** Canvas gestures through the controller's real listeners, run in CI under Xvfb. */
class PlotControllerInteractionIT {
    private static final int SIZE = 400;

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
                    new AsyncRenderService(renderer));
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
     * The stock levels miss the field in the stock view, so the first render
     * fits them to it. Zooming out one notch then went back to the levels nobody
     * had seen, and the contours were gone but for the corners.
     */
    @Test
    void theFirstZoomKeepsTheLevelsFittedAtTheStart() throws Exception {
        withPlot(PlotConfig.defaults(), (model, view, fullRenders) -> {
            final List<Double> fitted = levels(model);
            assertTrue(fitted.get(1) < PlotConfig.defaults().distanceMin(), "not fitted: " + fitted);

            final int before = fullRenders.get();
            SwingUtilities.invokeAndWait(() -> view.canvas.dispatchEvent(new MouseWheelEvent(view.canvas,
                    MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, 300, 300, 0, false,
                    MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1)));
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
        withPlot(potential, (model, view, fullRenders) -> {
            final List<Double> opened = levels(model);
            assertTrue(opened.get(0) < 2 && opened.get(1) < 20, "levels at the start: " + opened);
        });
        withPlot(stock, (model, view, fullRenders) -> {
            final int before = fullRenders.get();
            SwingUtilities.invokeAndWait(() -> view.curveType.setSelectedItem(CurveType.POTENTIAL));
            awaitFullRender(fullRenders, before);
            final List<Double> switched = levels(model);
            assertTrue(switched.get(0) < 2 && switched.get(1) < 20, "levels after the switch: " + switched);
        });
    }

    @FunctionalInterface
    private interface PlotAction {
        void accept(PlotModel model, PlotWindow view, AtomicInteger fullRenders) throws Exception;
    }

    /** Opens a real window on a configuration, waits for its first full render and runs the action. */
    private static void withPlot(final PlotConfig config, final PlotAction action) throws Exception {
        final PlotModel model = new PlotModel(config);
        final PlotRenderer renderer = new PlotRenderer();
        final AtomicInteger fullRenders = new AtomicInteger();
        final AsyncRenderService service = new AsyncRenderService((request, token) -> {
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
            controller[0] = new PlotController(model, view[0], renderer, service);
            view[0].setExtendedState(Frame.NORMAL);
            view[0].setSize(1000, 700);
            view[0].setVisible(true);
        });
        try {
            awaitFullRender(fullRenders, 0);
            action.accept(model, view[0], fullRenders);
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

    private static void mouse(final PlotWindow view, final int id, final int x, final int y) {
        view.canvas.dispatchEvent(new MouseEvent(view.canvas, id, System.currentTimeMillis(),
                InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
    }
}
