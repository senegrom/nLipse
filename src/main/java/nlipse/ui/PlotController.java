package nlipse.ui;

import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.TableModelEvent;
import nlipse.io.PlotExports;
import nlipse.math.DistanceField;
import nlipse.math.DistanceFields;
import nlipse.math.ScalarRanges;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import nlipse.model.PlotConfigIO;
import nlipse.model.PlotModel;
import nlipse.model.PlotSnapshot;
import nlipse.render.AsyncRenderService;
import nlipse.render.FieldExtrema;
import nlipse.render.PlotRenderer;
import nlipse.render.RenderQuality;
import nlipse.render.RenderRequest;
import nlipse.render.RenderResult;
import nlipse.render.Viewport;

/** Coordinates model mutations, view events, rendering and durable background exports. */
public final class PlotController implements AutoCloseable {
    private static final int SLIDER_TICKS = 1000;
    private static final double ZOOM_STEP = 0.85;
    private static final double NUDGE_STEP = 0.1;
    private static final double NUDGE_FINE = 0.01;
    private static final double HIT_RADIUS = 11;
    /** What a fit leaves out of the field's display range at either end, and what a clamp does at most. */
    private static final double FIT_MARGIN = 0.05;
    private static final double CLAMP_MARGIN = 0.02;
    /** How long closing waits for a cancelled export to stop writing. */
    private static final long EXPORT_STOP_WAIT_MILLIS = 3000;

    enum RangeAdjustment {
        NONE,
        CLAMP,
        AUTO_FIT
    }

    record RangeResolution(
            double fullMin,
            double fullMax,
            double levelMin,
            double levelMax,
            boolean rangeChanged,
            boolean adjustmentDeferred,
            boolean requestMet) {
    }

    /**
     * The level range the user last asked for (slider, fit, load); the model
     * holds its display, clamped to the visible field.
     *
     * @param chosen whether the range was chosen for this plot or has been on screen in it
     */
    record LevelRequest(double minimum, double maximum, boolean chosen) {
        /**
         * The request after an exact full render. A fit is an explicit choice
         * and becomes the request. A clamp refits levels that miss the field
         * altogether. If nobody chose them for this plot, that fit is the only
         * range the user has seen. It becomes the request too, or the next pan
         * or zoom would jump to levels of another plot. Chosen ones stay the
         * request, so they return when the view returns or reaches them at last.
         */
        LevelRequest after(final RangeAdjustment adjustment, final RangeResolution resolution) {
            if (adjustment == RangeAdjustment.AUTO_FIT
                    || adjustment == RangeAdjustment.CLAMP && !resolution.requestMet() && !chosen) {
                return new LevelRequest(resolution.levelMin(), resolution.levelMax(), true);
            }
            return new LevelRequest(minimum, maximum, chosen || resolution.requestMet());
        }
    }

    /**
     * The view the user last asked for; the model holds its display on the canvas as it is
     * now. A configured view is a region to be seen, as large as the canvas allows. One that
     * was zoomed or panned to keeps its scale and centre when the window is resized.
     *
     * @param width width of the canvas on which it was zoomed or panned to, 0 if configured
     * @param height height of that canvas, 0 if configured
     */
    record ViewRequest(Viewport viewport, int width, int height) {
        static ViewRequest configured(final Viewport viewport) {
            return new ViewRequest(viewport, 0, 0);
        }

        boolean isConfigured() {
            return width == 0;
        }

        /** What a canvas shows of it, one unit equally long in both directions. */
        Viewport on(final int canvasWidth, final int canvasHeight) {
            return isConfigured() ? viewport.withEqualSteps(canvasWidth, canvasHeight)
                    : viewport.resized(width, height, canvasWidth, canvasHeight);
        }

        /**
         * The request after zooming on a canvas. Rounding puts a view of a few units in the
         * last place out of shape. The way back out would keep that shape, so every zoom
         * makes the steps equal again.
         */
        ViewRequest zoomed(final double pixelX, final double pixelY,
                final int canvasWidth, final int canvasHeight, final double scale) {
            return new ViewRequest(on(canvasWidth, canvasHeight)
                    .zoomAtPixel(pixelX, pixelY, canvasWidth, canvasHeight, scale)
                    .withEqualSteps(canvasWidth, canvasHeight), canvasWidth, canvasHeight);
        }

        /** The request after a pan on the canvas that this view belongs to. */
        ViewRequest panned(final double dxPixels, final double dyPixels) {
            return new ViewRequest(viewport.panPixels(dxPixels, dyPixels, width, height), width, height);
        }
    }

    private final PlotModel model;
    private final PlotWindow view;
    private final PlotRenderer renderer;
    private final AsyncRenderService renderService;
    private final AsyncCursorService cursorService;
    private final Timer previewTimer;
    private final Timer fullTimer;

    private boolean closed;
    private boolean suppressSliders;
    private boolean suppressTable;
    private boolean suppressControls;
    private double fullMin;
    private double fullMax;
    private double sampledMin;
    private double sampledMax;
    private boolean sampledRangeApproximate;
    private RangeAdjustment pendingRangeAdjustment;
    private LevelRequest levelRequest;
    private ViewRequest viewRequest;
    private DistanceField cursorField;
    /** What the cursor box says before the value, or null while it shows none. */
    private String cursorPlace;
    private double cursorValue;
    /** Format of an accepted export still being rendered or written, else null. */
    private String activeExport;
    /** The user chose to close once {@link #activeExport} finishes. */
    private boolean closeAfterExport;

    private int draggingFocus = -1;
    /** The dragged focus and the pointer as they were at the press, for it may be grabbed beside its middle. */
    private Focus grabbed;
    private double grabX;
    private double grabY;
    private boolean panning;
    private int panStartX;
    private int panStartY;
    private ViewRequest panStartView;

    /**
     * @param levelsChosen whether the user chose the model's levels for this plot; if they are
     *        only left over from another one, a fit replaces them for good where they miss it
     */
    public PlotController(final PlotModel model, final PlotWindow view, final PlotRenderer renderer,
            final AsyncRenderService renderService, final boolean levelsChosen) {
        if (model == null || view == null || renderer == null || renderService == null) {
            throw new IllegalArgumentException("Model, view and render services are required");
        }
        this.model = model;
        this.view = view;
        this.renderer = renderer;
        this.renderService = renderService;
        cursorService = new AsyncCursorService();
        startFromSetup(levelsChosen);
        refreshCursorField();

        previewTimer = new Timer(40, event -> submit(RenderQuality.PREVIEW));
        previewTimer.setRepeats(false);
        fullTimer = new Timer(180, event -> submit(RenderQuality.FULL));
        fullTimer.setRepeats(false);

        installControlListeners();
        installTableListeners();
        installMouseListeners();
        installKeyboardBindings();
        installWindowListeners();
        syncTableFromModel();
        syncSlidersFromModel();
        SwingUtilities.invokeLater(this::requestFullRender);
    }

    private void installControlListeners() {
        view.curveType.addActionListener(event -> {
            if (suppressControls) {
                return;
            }
            final CurveType type = (CurveType) view.curveType.getSelectedItem();
            if (type == null || type == model.getCurveType()) {
                return;
            }
            if (!commitPendingEdits()) {
                suppressControls = true;
                view.curveType.setSelectedItem(model.getCurveType());
                suppressControls = false;
                return;
            }
            model.setCurveType(type);
            view.setCurvePresentation(type, model.getFamilyParameter());
            suppressControls = true;
            view.logSpacing.setSelected(type.defaultLogSpacing());
            suppressControls = false;
            model.setLogSpacing(type.defaultLogSpacing());
            refreshCursorField();
            markRangeAdjustment(RangeAdjustment.AUTO_FIT);
            requestFullRender(true);
        });

        view.distanceMin.addChangeListener(event -> distanceSliderChanged(true));
        view.distanceMax.addChangeListener(event -> distanceSliderChanged(false));

        commitOnEnterOrFocusLoss(view.familyParameter, this::applyFamilyParameter);
        commitOnEnterOrFocusLoss(view.curveCount, this::applyCurveCount);

        bindToggle(view.logSpacing, value -> {
            model.setLogSpacing(value);
            reclampLevels();
        });
        bindToggle(view.showBackground, model::setShowBackground);
        bindToggle(view.showExtrema, model::setShowExtrema);
        bindToggle(view.antiAlias, model::setAntiAlias);
        bindToggle(view.showLegend, model::setShowLegend);
        view.saveSetup.addActionListener(event -> saveSetup());
        view.loadSetup.addActionListener(event -> loadSetup());
        view.exportImage.addActionListener(event -> exportImage());
        view.exportSvg.addActionListener(event -> exportSvg());

        view.addFocus.addActionListener(event -> {
            if (!commitPendingEdits()) {
                return;
            }
            if (model.getFocusCount() >= PlotConfig.MAX_FOCI) {
                JOptionPane.showMessageDialog(view,
                        "At most " + PlotConfig.MAX_FOCI + " focus points are supported.",
                        "Focus limit", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            // The view shown has the same centre, but for the rounding of its wider bounds
            final Viewport viewport = viewRequest.viewport();
            model.addFocus(new Focus(
                    ScalarRanges.interpolate(viewport.xMin(), viewport.xMax(), 0.5),
                    ScalarRanges.interpolate(viewport.yMin(), viewport.yMax(), 0.5), 1));
            refreshCursorField();
            syncTableFromModel();
            markRangeAdjustment(RangeAdjustment.CLAMP);
            requestFullRender();
        });
        view.removeFocus.addActionListener(event -> removeFocusAt(view.focusTable.getSelectedRow()));
        view.fitDistance.addActionListener(event -> {
            if (!commitPendingEdits()) {
                return;
            }
            markRangeAdjustment(RangeAdjustment.AUTO_FIT);
            requestFullRender(true);
        });
        view.resetView.addActionListener(event -> {
            if (!commitPendingEdits()) {
                return;
            }
            invalidateCursorInfo();
            model.resetViewport();
            viewRequest = ViewRequest.configured(model.getViewport());
            markRangeAdjustment(RangeAdjustment.CLAMP);
            requestFullRender();
        });
    }

    private void installTableListeners() {
        view.focusTableModel.addTableModelListener(event -> {
            if (suppressTable || event.getType() != TableModelEvent.UPDATE) {
                return;
            }
            final int row = event.getFirstRow();
            final int column = event.getColumn();
            if (row < 0 || row >= model.getFocusCount() || column < 0 || column > 2) {
                return;
            }
            try {
                final double value = EditableNumbers.parseFinite(
                        view.focusTableModel.getValueAt(row, column), "Value");
                final Focus focus = model.getFocus(row);
                if (column == 0) {
                    model.setFocusPosition(row, value, focus.y());
                } else if (column == 1) {
                    model.setFocusPosition(row, focus.x(), value);
                } else {
                    model.setFocusWeight(row, value);
                }
                refreshCursorField();
                markRangeAdjustment(RangeAdjustment.CLAMP);
                requestFullRender();
            } catch (final IllegalArgumentException exception) {
                syncTableFromModel();
            }
        });
        view.focusTable.getSelectionModel().addListSelectionListener(event -> {
            if (suppressTable || event.getValueIsAdjusting()) {
                return;
            }
            model.setSelectedFocusIndex(view.focusTable.getSelectedRow());
            requestFullRender();
        });
    }

    private void installMouseListeners() {
        final PlotCanvas canvas = view.canvas;
        canvas.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(final ComponentEvent event) {
                if (canvas.isShowing() && !panning) {
                    showRequestedView();
                    invalidateCursorInfo();
                    requestInteractiveRender();
                }
            }
        });

        final MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                if (!commitPendingEdits()) {
                    return;
                }
                canvas.requestFocusInWindow();
                if (SwingUtilities.isMiddleMouseButton(event)) {
                    invalidateCursorInfo();
                    panning = true;
                    panStartX = event.getX();
                    panStartY = event.getY();
                    showRequestedView();
                    panStartView = new ViewRequest(model.getViewport(),
                            canvas.getWidth(), canvas.getHeight());
                    previewTimer.stop();
                    fullTimer.stop();
                    renderService.cancel();
                    canvas.beginPanPreview();
                    return;
                }
                final int hit = hitTest(event.getX(), event.getY());
                if (SwingUtilities.isRightMouseButton(event)) {
                    removeFocusAt(hit);
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(event)) {
                    return;
                }
                if (hit >= 0) {
                    grabFocus(hit, event);
                    selectFocus(hit);
                } else if (canvas.getWidth() >= 2 && canvas.getHeight() >= 2) {
                    if (model.getFocusCount() >= PlotConfig.MAX_FOCI) {
                        return;
                    }
                    final Viewport viewport = model.getViewport();
                    final int index = model.addFocus(new Focus(
                            viewport.worldX(event.getX(), canvas.getWidth()),
                            viewport.worldY(event.getY(), canvas.getHeight()), 1));
                    grabFocus(index, event);
                    refreshCursorField();
                    syncTableFromModel();
                    markRangeAdjustment(RangeAdjustment.CLAMP);
                    requestInteractiveRender();
                }
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                endPan();
                // The left button may still hold a focus when the wheel has been clicked or has panned the view
                if (!SwingUtilities.isMiddleMouseButton(event)) {
                    endFocusDrag();
                }
            }

            @Override
            public void mouseMoved(final MouseEvent event) {
                updateCursorInfo(event.getX(), event.getY());
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                invalidateCursorInfo();
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                if (panning && panStartView != null
                        && canvas.getWidth() >= 2 && canvas.getHeight() >= 2) {
                    final int offsetX = event.getX() - panStartX;
                    final int offsetY = event.getY() - panStartY;
                    viewRequest = panStartView.panned(offsetX, offsetY);
                    showRequestedView();
                    if (canvas.isPanPreviewActive()) {
                        canvas.updatePanPreview(offsetX, offsetY);
                    } else {
                        requestInteractiveRender();
                    }
                } else if (draggingFocus >= 0 && draggingFocus < model.getFocusCount()
                        && canvas.getWidth() >= 2 && canvas.getHeight() >= 2) {
                    final Viewport viewport = model.getViewport();
                    final double x = dragged(grabbed.x(), grabX, viewport.worldX(event.getX(), canvas.getWidth()));
                    final double y = dragged(grabbed.y(), grabY, viewport.worldY(event.getY(), canvas.getHeight()));
                    if (!Double.isFinite(x) || !Double.isFinite(y)) {
                        return;
                    }
                    model.setFocusPosition(draggingFocus, x, y);
                    refreshCursorField();
                    syncFocusRow(draggingFocus);
                    markRangeAdjustment(RangeAdjustment.CLAMP);
                    requestInteractiveRender();
                }
                // Capture the coordinates and field after the drag mutation.
                updateCursorInfo(event.getX(), event.getY());
            }
        };
        // One adapter, registered for both delivery paths: mouseMoved only
        // reaches MouseMotionListener registrations, so registering it solely
        // as a MouseListener silently starves the hover coordinates.
        canvas.addMouseListener(mouse);
        canvas.addMouseMotionListener(mouse);
        canvas.addMouseWheelListener(this::zoom);
    }

    private void grabFocus(final int index, final MouseEvent event) {
        final Viewport viewport = model.getViewport();
        draggingFocus = index;
        grabbed = model.getFocus(index);
        grabX = viewport.worldX(event.getX(), view.canvas.getWidth());
        grabY = viewport.worldY(event.getY(), view.canvas.getHeight());
    }

    /**
     * A coordinate of the dragged focus, as far from the pointer as it was at the press. The sum is
     * rounded, so with the pointer where it was at the press it is the old number instead.
     */
    private static double dragged(final double focus, final double pressed, final double pointer) {
        return pointer == pressed ? focus : pointer + (focus - pressed);
    }

    private void endFocusDrag() {
        if (draggingFocus >= 0) {
            draggingFocus = -1;
            requestFullRender();
        }
    }

    private void endPan() {
        if (panning) {
            panning = false;
            panStartView = null;
            view.canvas.commitPanPreview();
            requestFullRender();
        }
    }

    private void installKeyboardBindings() {
        final PlotCanvas canvas = view.canvas;
        final InputMap inputMap = canvas.getInputMap(JComponent.WHEN_FOCUSED);
        final ActionMap actionMap = canvas.getActionMap();
        bind(inputMap, actionMap, KeyEvent.VK_DELETE, 0, "delete", () ->
                removeFocusAt(model.getSelectedFocusIndex()));
        bindDelete(view.focusTable, () -> removeFocusAt(view.focusTable.getSelectedRow()));
        bindNudge(inputMap, actionMap, KeyEvent.VK_LEFT, 0, -NUDGE_STEP, 0);
        bindNudge(inputMap, actionMap, KeyEvent.VK_RIGHT, 0, NUDGE_STEP, 0);
        bindNudge(inputMap, actionMap, KeyEvent.VK_UP, 0, 0, NUDGE_STEP);
        bindNudge(inputMap, actionMap, KeyEvent.VK_DOWN, 0, 0, -NUDGE_STEP);
        bindNudge(inputMap, actionMap, KeyEvent.VK_LEFT, KeyEvent.SHIFT_DOWN_MASK, -NUDGE_FINE, 0);
        bindNudge(inputMap, actionMap, KeyEvent.VK_RIGHT, KeyEvent.SHIFT_DOWN_MASK, NUDGE_FINE, 0);
        bindNudge(inputMap, actionMap, KeyEvent.VK_UP, KeyEvent.SHIFT_DOWN_MASK, 0, NUDGE_FINE);
        bindNudge(inputMap, actionMap, KeyEvent.VK_DOWN, KeyEvent.SHIFT_DOWN_MASK, 0, -NUDGE_FINE);
    }

    private void installWindowListeners() {
        view.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                // Ask about a running export before touching the edits: staying
                // open must keep an edit in progress, even an invalid one.
                if (activeExport != null && !confirmCloseDuringExport()) {
                    return;
                }
                finishClosing();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                close();
            }

            @Override
            public void windowDeactivated(final WindowEvent event) {
                // The box or window that has come up gets the release, and the plot never hears of it
                endPan();
                endFocusDrag();
            }
        });
    }

    /**
     * An accepted export dies with the window (its worker is a daemon and
     * closing cancels it), so ask first. Returns whether to close right now;
     * "close when it finishes" closes from the export's completion instead.
     */
    private boolean confirmCloseDuringExport() {
        final String finish = "Close when it finishes";
        final String discard = "Close now";
        final int choice = JOptionPane.showOptionDialog(view,
                "The " + activeExport + " export is still being written.\n"
                        + "Closing now discards it.",
                "Export in progress", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null, new Object[]{finish, discard, "Cancel"}, finish);
        if (choice == 1) {
            return true;
        }
        if (choice == 0) {
            if (activeExport == null) {
                return true; // it finished while the question was open
            }
            closeAfterExport = true;
            view.renderInfo.setText("Closing after the " + activeExport + " export finishes…");
        } else if (closeAfterExport) {
            // Cancel keeps the window, so it also withdraws an earlier
            // "close when it finishes"
            closeAfterExport = false;
            if (activeExport != null) {
                view.renderInfo.setText("Exporting " + activeExport + "…");
            }
        }
        return false;
    }

    /**
     * Closes for good, now or once a waited-for export has settled. Closing must
     * always succeed: pending edits are committed, and an unfinished invalid
     * edit is dropped instead of holding the window open.
     */
    private void finishClosing() {
        if (!commitPendingEdits()) {
            discardPendingEdits();
        }
        saveLastSession();
        view.dispose();
    }

    /** Keeps a running export visible in the status line that every render rewrites. */
    private String exportStatus() {
        if (activeExport == null) {
            return "";
        }
        return closeAfterExport ? " · closing after the " + activeExport + " export"
                : " · exporting " + activeExport + "…";
    }

    /** Clears the running export and closes if the user asked to wait for it. */
    private void exportSettled() {
        activeExport = null;
        if (closeAfterExport && !closed) {
            closeAfterExport = false;
            finishClosing();
        }
    }

    /**
     * The plot as it is saved: with what the user asked for, not what this view and this
     * window make of it. Levels clamped to a zoomed view would be all that is left at the
     * next start, and an untouched view would grow with every window of another shape. A
     * fit that is still to come is asked for by the stock levels, which every start fits.
     */
    PlotSnapshot setup() {
        final PlotSnapshot shown = model.snapshot();
        final PlotConfig stock = PlotConfig.defaults();
        final boolean fitPending = pendingRangeAdjustment == RangeAdjustment.AUTO_FIT;
        return new PlotSnapshot(shown.curveType(), shown.familyParameter(), shown.foci(),
                fitPending ? stock.distanceMin() : levelRequest.minimum(),
                fitPending ? stock.distanceMax() : levelRequest.maximum(), shown.curveCount(),
                viewRequest.isConfigured() ? viewRequest.viewport() : shown.viewport(),
                shown.showBackground(), shown.showExtrema(), shown.antiAlias(),
                shown.logSpacing(), shown.showLegend(), shown.selectedFocusIndex());
    }

    private void saveLastSession() {
        try {
            PlotConfigIO.save(PlotConfigIO.lastSessionFile(), setup());
        } catch (final IOException | RuntimeException failed) {
            // Last-session persistence is best-effort; never block closing.
            System.err.println("Could not save the last session: " + failed.getMessage());
        }
    }

    private void saveSetup() {
        if (!commitPendingEdits()) {
            return;
        }
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save plot setup");
        chooser.setSelectedFile(new File("nlipse-setup.properties"));
        if (chooser.showSaveDialog(view) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final Optional<Path> target = approvedSaveTarget(chooser.getSelectedFile(), "");
        if (target.isEmpty()) {
            return;
        }
        try {
            PlotConfigIO.save(target.orElseThrow(), setup());
        } catch (final IOException failed) {
            JOptionPane.showMessageDialog(view, failed.getMessage(), "Save failed",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void loadSetup() {
        if (!commitPendingEdits()) {
            return;
        }
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Load plot setup");
        if (chooser.showOpenDialog(view) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final PlotConfig config;
        try {
            // A typed name that is no valid path fails here too: InvalidPathException
            config = PlotConfigIO.load(chooser.getSelectedFile().toPath());
        } catch (final IOException | IllegalArgumentException failed) {
            JOptionPane.showMessageDialog(view, failed.getMessage(), "Load failed",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        applySetup(config);
    }

    /** Replaces the whole plot by a loaded setup. */
    void applySetup(final PlotConfig config) {
        renderService.cancel();
        model.apply(config);
        suppressControls = true;
        view.syncControls(model.snapshot());
        suppressControls = false;
        refreshCursorField();
        syncTableFromModel();
        startFromSetup(true);
        syncSlidersFromModel();
        requestFullRender();
    }

    @FunctionalInterface
    private interface ExportWriter {
        void write(RenderResult result, Path target) throws IOException;
    }

    private void exportImage() {
        exportPlot("PNG", "Export plot as PNG", "nlipse-plot.png", ".png",
                PlotExports::writePng);
    }

    private void exportSvg() {
        exportPlot("SVG", "Export plot as SVG", "nlipse-plot.svg", ".svg",
                PlotExports::writeSvg);
    }

    private void exportPlot(final String format, final String dialogTitle,
            final String suggestedName, final String extension, final ExportWriter writer) {
        if (activeExport != null) {
            // Say so before the file chooser, not after it and a replace prompt
            JOptionPane.showMessageDialog(view,
                    "Another export is already active. Let it finish before starting a new one.",
                    "Export busy", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!commitPendingEdits()) {
            return;
        }
        // The canvas may have a new size already, and the event that says so still be waiting
        showRequestedView();
        if (pendingRangeAdjustment != RangeAdjustment.NONE) {
            requestFullRender(true);
            JOptionPane.showMessageDialog(view,
                    "The exact field-level range is still being updated. Retry after the render finishes.",
                    "Export not ready", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        final PlotCanvas canvas = view.canvas;
        final int width = canvas.getWidth();
        final int height = canvas.getHeight();
        if (width < 2 || height < 2) {
            JOptionPane.showMessageDialog(view, "The plot area is not visible yet.",
                    "Export " + format, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // The view belongs to this canvas size, which may change while the chooser is open
        final PlotSnapshot snapshot = model.snapshot();

        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(dialogTitle);
        chooser.setSelectedFile(new File(suggestedName));
        if (chooser.showSaveDialog(view) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final Optional<Path> approved = approvedSaveTarget(chooser.getSelectedFile(), extension);
        if (approved.isEmpty()) {
            return;
        }
        final Path target = approved.orElseThrow();
        // Until the service accepts it, a failing export has no state to settle
        final RenderRequest request;
        try {
            request = new RenderRequest(snapshot, width, height, RenderQuality.FULL);
        } catch (final IllegalArgumentException tooLarge) {
            showExportError(format, tooLarge);
            return;
        }
        final boolean accepted;
        try {
            accepted = renderService.submitExport(request,
                    result -> writer.write(result, target),
                    result -> exportCompleted(format, target, result),
                    failure -> exportFailed(format, failure));
        } catch (final IllegalStateException closed) {
            showExportError(format, closed);
            return;
        }
        if (!accepted) {
            showExportError(format, new IllegalStateException("Another export is already active."));
            return;
        }
        activeExport = format;
        view.renderInfo.setText("Exporting " + format + "…");
    }

    private void exportCompleted(final String format, final Path target,
            final RenderResult result) {
        final PlotCanvas canvas = view.canvas;
        result.renderPackage().ifPresent(completed -> {
            final PlotSnapshot current = model.snapshot();
            if (completed.snapshot().equals(current)
                    && completed.width() == canvas.getWidth()
                    && completed.height() == canvas.getHeight()
                    && completed.snapshot().viewport().hasSameSamplingGrid(
                            current.viewport(), completed.width(), completed.height())) {
                renderCompleted(result);
            }
        });
        view.renderInfo.setText(
                "Exported " + format + " · " + target.toAbsolutePath());
        exportSettled();
    }

    private void exportFailed(final String format, final Throwable failure) {
        // The plot is still drawn behind the box, and its status line would name this export as a running one
        activeExport = null;
        showExportError(format, failure);
        exportSettled();
    }

    private void showExportError(final String format, final Throwable failure) {
        final String message = failure.getMessage() == null
                ? failure.getClass().getSimpleName() : failure.getMessage();
        view.renderInfo.setText("Export failed");
        JOptionPane.showMessageDialog(view, message, "Export " + format + " failed",
                JOptionPane.ERROR_MESSAGE);
    }

    /** The chooser takes names that are no valid path, such as plot|1.png on Windows. */
    private Optional<Path> approvedSaveTarget(final File selected, final String extension) {
        try {
            return SaveTargets.approve(selected.toPath(), extension, target ->
                    JOptionPane.showConfirmDialog(view,
                            "Replace the existing file?\n" + target.toAbsolutePath(),
                            "Confirm replacement", JOptionPane.YES_NO_OPTION,
                            JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION);
        } catch (final IllegalArgumentException invalid) {
            JOptionPane.showMessageDialog(view, invalid.getMessage(), "Invalid destination",
                    JOptionPane.ERROR_MESSAGE);
            return Optional.empty();
        }
    }

    private void bindNudge(final InputMap inputMap, final ActionMap actionMap,
            final int keyCode, final int modifiers, final double dx, final double dy) {
        bind(inputMap, actionMap, keyCode, modifiers,
                "nudge-" + keyCode + '-' + modifiers, () -> nudge(dx, dy));
    }

    /** A render option: unless the controls are being synced, the model follows the box and the plot re-renders. */
    private void bindToggle(final JCheckBox box, final Consumer<Boolean> setter) {
        box.addActionListener(event -> {
            if (!suppressControls) {
                setter.accept(box.isSelected());
                requestFullRender();
            }
        });
    }

    /** A text setting takes effect on Enter and when it loses the focus. */
    private static void commitOnEnterOrFocusLoss(final JTextField field, final Runnable commit) {
        field.addActionListener(event -> commit.run());
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(final FocusEvent event) {
                commit.run();
            }
        });
    }

    /**
     * Has Delete remove foci from their table. While a number is typed into a cell the table
     * keeps the keyboard, and then the key is not meant for the row.
     */
    static void bindDelete(final JTable table, final Runnable removal) {
        bind(table.getInputMap(JComponent.WHEN_FOCUSED), table.getActionMap(), KeyEvent.VK_DELETE, 0, "delete", () -> {
            if (!table.isEditing()) {
                removal.run();
            }
        });
    }

    private static void bind(final InputMap inputMap, final ActionMap actionMap,
            final int keyCode, final int modifiers, final String name, final Runnable action) {
        inputMap.put(KeyStroke.getKeyStroke(keyCode, modifiers), name);
        actionMap.put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                action.run();
            }
        });
    }

    private void nudge(final double dx, final double dy) {
        if (!commitPendingEdits()) {
            return;
        }
        final int selected = model.getSelectedFocusIndex();
        if (selected < 0 || selected >= model.getFocusCount()) {
            return;
        }
        final Focus focus = model.getFocus(selected);
        final double newX = focus.x() + dx;
        final double newY = focus.y() + dy;
        if (!Double.isFinite(newX) || !Double.isFinite(newY)) {
            return;
        }
        model.setFocusPosition(selected, newX, newY);
        refreshCursorField();
        syncFocusRow(selected);
        markRangeAdjustment(RangeAdjustment.CLAMP);
        requestInteractiveRender();
    }

    private void zoom(final MouseWheelEvent event) {
        final int width = view.canvas.getWidth();
        final int height = view.canvas.getHeight();
        // The wheel is also the button that pans, and turns easily while it is held down. The
        // next move of the pan would take the zoom back
        if (panning || width < 2 || height < 2) {
            return;
        }
        final double scale = Math.pow(ZOOM_STEP, -event.getPreciseWheelRotation());
        // An event without a rotation must not turn the configured view into a chosen one
        if (!Double.isFinite(scale) || scale <= 0 || scale == 1) {
            return;
        }
        viewRequest = viewRequest.zoomed(event.getX(), event.getY(), width, height, scale);
        showRequestedView();
        requestInteractiveRender();
        updateCursorInfo(event.getX(), event.getY());
    }

    private int hitTest(final int pixelX, final int pixelY) {
        final PlotCanvas canvas = view.canvas;
        if (canvas.getWidth() < 2 || canvas.getHeight() < 2) {
            return -1;
        }
        final Viewport viewport = model.getViewport();
        final List<Focus> foci = model.getFociCopy();
        int best = -1;
        double bestDistance = HIT_RADIUS * HIT_RADIUS;
        for (int index = 0; index < foci.size(); index++) {
            final Focus focus = foci.get(index);
            final double dx = viewport.pixelX(focus.x(), canvas.getWidth()) - pixelX;
            final double dy = viewport.pixelY(focus.y(), canvas.getHeight()) - pixelY;
            final double distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = index;
            }
        }
        return best;
    }

    private void selectFocus(final int index) {
        model.setSelectedFocusIndex(index);
        suppressTable = true;
        view.selectFocusRow(index);
        suppressTable = false;
        requestInteractiveRender();
    }

    private void removeFocusAt(final int index) {
        if (!commitPendingEdits() || !model.removeFocus(index)) {
            return;
        }
        // Delete (or a right-click) can land mid-drag: the dragged focus is gone,
        // or its index shifted down, so the drag must not move a neighbour.
        if (draggingFocus == index) {
            draggingFocus = -1;
        } else if (draggingFocus > index) {
            draggingFocus--;
        }
        refreshCursorField();
        syncTableFromModel();
        markRangeAdjustment(RangeAdjustment.CLAMP);
        requestFullRender();
    }

    /** Reverts rejected, uncommitted control text to the model state. */
    private void discardPendingEdits() {
        if (view.focusTable.isEditing()) {
            view.focusTable.getCellEditor().cancelCellEditing();
        }
        InputValidation.accept(view.familyParameter);
        InputValidation.accept(view.curveCount);
        view.setCurvePresentation(model.getCurveType(), model.getFamilyParameter());
        view.curveCount.setText(Integer.toString(model.getCurveCount()));
    }

    /** Validates without discarding invalid text; shared by actions and close. */
    boolean commitPendingEdits() {
        if (view.focusTable.isEditing()
                && !view.focusTable.getCellEditor().stopCellEditing()) {
            view.renderInfo.setText("Correct the highlighted focus value before continuing.");
            view.focusTable.getEditorComponent().requestFocusInWindow();
            return false;
        }
        if (!applyFamilyParameter()) {
            view.familyParameter.requestFocusInWindow();
            return false;
        }
        if (!applyCurveCount()) {
            view.curveCount.requestFocusInWindow();
            return false;
        }
        return true;
    }

    private boolean applyFamilyParameter() {
        if (suppressControls) {
            return true;
        }
        final CurveType type = model.getCurveType();
        if (!type.usesParameter()) {
            InputValidation.accept(view.familyParameter);
            view.setCurvePresentation(type, model.getFamilyParameter());
            return true;
        }
        try {
            final double parameter = type.parseParameter(view.familyParameter.getText());
            InputValidation.accept(view.familyParameter);
            if (Double.doubleToLongBits(parameter)
                    == Double.doubleToLongBits(model.getFamilyParameter())) {
                view.setCurvePresentation(type, parameter);
                return true;
            }
            model.setFamilyParameter(parameter);
            view.setCurvePresentation(type, parameter);
            refreshCursorField();
            markRangeAdjustment(RangeAdjustment.AUTO_FIT);
            requestFullRender(true);
            return true;
        } catch (final IllegalArgumentException exception) {
            InputValidation.reject(view.familyParameter, exception.getMessage());
            view.renderInfo.setText("Invalid parameter: " + exception.getMessage());
            return false;
        }
    }

    private boolean applyCurveCount() {
        if (suppressControls) {
            return true;
        }
        try {
            final int count = Integer.parseInt(view.curveCount.getText().trim());
            if (count < 1 || count > PlotConfig.MAX_CURVES) {
                throw new IllegalArgumentException("Count must be between 1 and "
                        + PlotConfig.MAX_CURVES);
            }
            if (count != model.getCurveCount()) {
                model.setCurveCount(count);
                requestFullRender();
            }
            InputValidation.accept(view.curveCount);
            view.curveCount.setText(Integer.toString(count));
            return true;
        } catch (final IllegalArgumentException exception) {
            final String message = "Enter an integer between 1 and " + PlotConfig.MAX_CURVES + ".";
            InputValidation.reject(view.curveCount, message);
            view.renderInfo.setText("Invalid curve count: " + message);
            return false;
        }
    }

    private void distanceSliderChanged(final boolean minimumChanged) {
        if (suppressSliders) {
            return;
        }
        final JSlider minimum = view.distanceMin;
        final JSlider maximum = view.distanceMax;
        final JSlider source = minimumChanged ? minimum : maximum;
        if (source.getValue() == distanceToSlider(minimumChanged
                ? model.getDistanceMin() : model.getDistanceMax())) {
            // Pressing or releasing the knob without moving it: the bound is
            // unchanged, so neither round it to its tick nor cancel a pending
            // fit or clamp.
            return;
        }
        final double changedDistance = sliderToDistance(source.getValue());
        // The untouched bound is exact model state, not its quantized slider
        // position. Move it only when the changed bound actually crosses it;
        // comparing ticks alone misses crossings within the same tick.
        final double newMinimum = minimumChanged ? changedDistance
                : Math.min(model.getDistanceMin(), changedDistance);
        final double newMaximum = minimumChanged
                ? Math.max(model.getDistanceMax(), changedDistance) : changedDistance;
        model.setDistanceRange(newMinimum, newMaximum);
        // Only the dragged bound becomes a new request. The other one stays what
        // the user last asked for, not its clamped display value, or dragging
        // one knob after a zoom-in would ratchet the range again.
        levelRequest = minimumChanged
                ? new LevelRequest(newMinimum, Math.max(levelRequest.maximum(), newMaximum), true)
                : new LevelRequest(Math.min(levelRequest.minimum(), newMinimum), newMaximum, true);
        pendingRangeAdjustment = RangeAdjustment.NONE;
        reclampLevels();
        syncSlidersFromModel();
        requestInteractiveRender();
    }

    /**
     * Has the next full render clamp the levels again if one is not shown where it was asked
     * for, since its place depends on the spacing and on the other one, or if the lower one is
     * a zero, for which a logarithmic spacing has no place. Otherwise it would move at the next
     * pan or load.
     */
    private void reclampLevels() {
        if (model.getDistanceMin() != levelRequest.minimum()
                || model.getDistanceMax() != levelRequest.maximum()
                || model.getDistanceMin() == 0 && model.snapshot().logSpacing()) {
            markRangeAdjustment(RangeAdjustment.CLAMP);
        }
    }

    /** Fits the requested view to the canvas as it is now; another view may reach other levels. */
    private void showRequestedView() {
        final int width = view.canvas.getWidth();
        final int height = view.canvas.getHeight();
        if (width < 2 || height < 2) {
            return;
        }
        final Viewport shown = viewRequest.on(width, height);
        // Compared by their samples: in a view of a few units in the last place a short pan
        // moves those, and its bounds still round to the same numbers
        if (!shown.hasSameSamplingGrid(model.getViewport(), width, height)) {
            model.setViewport(shown);
            markRangeAdjustment(RangeAdjustment.CLAMP);
        }
    }

    private void requestInteractiveRender() {
        // A full render of the state before this change must not settle the level
        // range any more, even if its callback is already queued for Swing. A
        // preview may finish: it is the live picture while the mouse moves.
        renderService.cancelFullRender();
        view.canvas.setRendering(true);
        if (!previewTimer.isRunning()) {
            previewTimer.start();
        }
        fullTimer.restart();
    }

    private void requestFullRender() {
        requestFullRender(false);
    }

    private void requestFullRender(final boolean exactRequired) {
        previewTimer.stop();
        fullTimer.stop();
        submit(RenderQuality.FULL, exactRequired);
    }

    private void submit(final RenderQuality quality) {
        submit(quality, false);
    }

    private void submit(final RenderQuality quality, final boolean exactRequired) {
        final int width = view.canvas.getWidth();
        final int height = view.canvas.getHeight();
        if (width < 2 || height < 2 || !view.isDisplayable()) {
            return;
        }
        showRequestedView();
        final RenderRequest request;
        try {
            final RenderRequest plain = new RenderRequest(model.snapshot(), width, height, quality);
            request = exactRequired ? plain.requiringExact() : plain;
        } catch (final IllegalArgumentException tooLarge) {
            // A canvas beyond this heap's pixel limit is refused by the request
            // itself: say so, rather than leave "Rendering…" up for good
            renderFailed(tooLarge);
            return;
        }
        view.canvas.setRendering(true);
        renderService.submitInteractive(request, this::renderCompleted, this::renderFailed);
    }

    private void renderCompleted(final RenderResult result) {
        final FieldExtrema extrema = result.extrema().orElse(null);
        sampledMin = extrema == null ? Double.NaN : extrema.minimum();
        sampledMax = extrema == null ? Double.NaN : extrema.maximum();
        final boolean trustedExtrema = trustsRangeExtrema(
                result.quality(), result.precisionLimited());
        sampledRangeApproximate = !trustedExtrema;

        final RangeResolution resolution = resolveRange(
                fullMin, fullMax, model.getDistanceMin(), model.getDistanceMax(),
                levelRequest.minimum(), levelRequest.maximum(), pendingRangeAdjustment,
                model.snapshot().logSpacing(), result.extrema(), trustedExtrema);
        fullMin = resolution.fullMin();
        fullMax = resolution.fullMax();
        if (trustedExtrema && extrema != null) {
            levelRequest = levelRequest.after(pendingRangeAdjustment, resolution);
        }
        if (!resolution.adjustmentDeferred()) {
            pendingRangeAdjustment = RangeAdjustment.NONE;
        }
        if (resolution.rangeChanged()) {
            model.setDistanceRange(resolution.levelMin(), resolution.levelMax());
        }

        syncSlidersFromModel();
        view.canvas.setRenderResult(result);
        view.renderInfo.setText(renderStatus(result, resolution.adjustmentDeferred(),
                exportStatus(), renderer.cacheSummary()));
        if (resolution.rangeChanged()) {
            requestFullRender();
        } else if (requiresExactRangeRetry(result.quality(), resolution)) {
            // Keep the limited frame responsive, but settle a pending fit or
            // clamp from exact extrema. Newer interaction can still cancel
            // this retry through the normal latest-wins scheduler.
            requestFullRender(true);
        }
    }

    private void renderFailed(final Throwable throwable) {
        final String message = throwable.getMessage() == null
                ? throwable.getClass().getSimpleName() : throwable.getMessage();
        view.canvas.setMessage("Rendering failed: " + message);
        view.renderInfo.setText("Rendering failed");
    }

    /**
     * The status line after a render. Its markers go before the cache summary,
     * which alone is wider than the side panel: after it they were always cut off.
     */
    static String renderStatus(final RenderResult result, final boolean adjustmentDeferred,
            final String exportStatus, final String cacheSummary) {
        final boolean logSpacingIgnored = result.renderPackage()
                .filter(drawn -> drawn.snapshot().logSpacing() && drawn.snapshot().distanceMin() <= 0)
                .isPresent();
        return String.format(Locale.ROOT, "%s · %.1f ms · %d×%d%s%s%s%s · cache %s",
                result.quality() == RenderQuality.FULL ? "Full" : "Preview",
                result.renderNanos() / 1_000_000.0,
                result.image().getWidth(), result.image().getHeight(),
                result.extrema().isEmpty() ? " · no finite samples" : "",
                logSpacingIgnored ? " · log spacing needs levels above 0" : "",
                result.precisionLimited()
                        ? adjustmentDeferred
                                ? " · precision limited · resolving exact range"
                                : " · precision limited"
                        : "",
                exportStatus, cacheSummary);
    }

    /**
     * Resolves the displayed level range {@code [oldMin, oldMax]} against newly
     * sampled field extrema. A {@link RangeAdjustment#CLAMP} derives the
     * display from the range the user last asked for, {@code [requestedMin,
     * requestedMax]}, not from the previous display: clamping to the visible
     * field while zoomed in must not permanently narrow the levels once the
     * view zooms back out. Fits and the sliders span the field's display range.
     * A clamp leaves a level among the sampled values where it was asked for,
     * also beside a pole. At its own extremes the field has points and no
     * curves, so a level asked for beyond them goes a little inside, as a fit
     * does. The display range of a logarithmic spacing has left out the
     * extremes already, and a fit takes all of it.
     */
    static RangeResolution resolveRange(final double previousFullMin,
            final double previousFullMax, final double oldMin, final double oldMax,
            final double requestedMin, final double requestedMax,
            final RangeAdjustment adjustment, final boolean logSpacing,
            final Optional<FieldExtrema> extrema, final boolean trustedExtrema) {
        if (!trustedExtrema) {
            return new RangeResolution(previousFullMin, previousFullMax, oldMin, oldMax,
                    false, adjustment != RangeAdjustment.NONE, false);
        }
        if (extrema.isEmpty()) {
            return new RangeResolution(previousFullMin, previousFullMax, oldMin, oldMax,
                    false, false, false);
        }

        final FieldExtrema sampled = extrema.orElseThrow();
        double resolvedFullMin = sampled.displayMinimum();
        double resolvedFullMax = sampled.displayMaximum();
        if (resolvedFullMax <= resolvedFullMin) {
            final double centre = resolvedFullMin;
            final double padding = Math.max(1, Math.abs(centre) * 0.05);
            resolvedFullMin = centre - padding;
            resolvedFullMax = centre + padding;
            if (!Double.isFinite(resolvedFullMin) || !Double.isFinite(resolvedFullMax)) {
                if (centre >= 0) {
                    resolvedFullMin = Math.nextDown(centre);
                    resolvedFullMax = centre;
                } else {
                    resolvedFullMin = centre;
                    resolvedFullMax = Math.nextUp(centre);
                }
            }
        }

        final double lowest = Math.min(resolvedFullMin, sampled.minimum());
        final double highest = Math.max(resolvedFullMax, sampled.maximum());
        final boolean requestMet = requestedMin <= highest && requestedMax >= lowest
                && requestedMin <= requestedMax;
        // A field without positive values gets linear levels all the same
        final boolean logarithmic = logSpacing && resolvedFullMin > 0;
        double newMin = oldMin;
        double newMax = oldMax;
        if (adjustment != RangeAdjustment.NONE) {
            if (adjustment == RangeAdjustment.AUTO_FIT || !requestMet) {
                final double margin = logarithmic ? 0 : FIT_MARGIN;
                newMin = ScalarRanges.interpolate(resolvedFullMin, resolvedFullMax, margin);
                newMax = ScalarRanges.interpolate(resolvedFullMin, resolvedFullMax, 1 - margin);
            } else {
                final double lower = Math.max(lowest, requestedMin);
                final double upper = Math.min(highest, requestedMax);
                // A share of the levels asked for, not of the view, or every pan and zoom would
                // move them. Beside a pole the display range is the smaller one.
                final double inset = Math.min(
                        ScalarRanges.interpolate(lower, upper, CLAMP_MARGIN) - lower,
                        ScalarRanges.interpolate(resolvedFullMin, resolvedFullMax, CLAMP_MARGIN)
                                - resolvedFullMin);
                // Zero has no place in a logarithmic spacing, however close the field comes to it
                newMin = logarithmic && requestedMin <= 0 && lowest >= 0
                        ? lowest + inset : clampedMinimum(requestedMin, lowest, inset);
                newMax = -clampedMinimum(-requestedMax, -highest, inset);
            }
        }
        // Configured levels are exact model state, not noisy measurements: any
        // representable change can alter a contour and must be retained.
        final boolean changed = oldMin != newMin || oldMax != newMax;
        return new RangeResolution(resolvedFullMin, resolvedFullMax, newMin, newMax,
                changed, false, requestMet);
    }

    /**
     * Where a clamp puts the lower level; the upper one is asked for with all signs turned.
     * Within the field it stays. From beyond the field's end it goes as far inside as it lies
     * outside, up to the inset, so that it does not leap when a pan or a zoom moves that end
     * past it. Zero stays, too, where the field comes that close to it, for how close depends
     * on where the samples lie. It has no curve, but 0..3 with four curves means 1, 2 and 3.
     */
    private static double clampedMinimum(final double requested, final double lowest,
            final double inset) {
        if (requested >= lowest || requested == 0 && lowest <= inset) {
            return requested;
        }
        return lowest + Math.min(inset, lowest - requested);
    }

    static boolean trustsRangeExtrema(final RenderQuality quality,
            final boolean precisionLimited) {
        return quality == RenderQuality.FULL && !precisionLimited;
    }

    static boolean requiresExactRangeRetry(final RenderQuality quality,
            final RangeResolution resolution) {
        return quality == RenderQuality.FULL && resolution.adjustmentDeferred();
    }

    static double initialFullMaximum(final double fullMinimum,
            final double levelMaximum) {
        final double unitExpanded = fullMinimum + 1;
        final double expanded = unitExpanded > fullMinimum
                ? unitExpanded : Math.nextUp(fullMinimum);
        return Math.max(expanded, levelMaximum);
    }

    /** The view and the levels of the setup the model has just been given are what the user asks for. */
    private void startFromSetup(final boolean levelsChosen) {
        viewRequest = ViewRequest.configured(model.getViewport());
        levelRequest = new LevelRequest(model.getDistanceMin(), model.getDistanceMax(), levelsChosen);
        fullMin = Math.min(0, model.getDistanceMin());
        fullMax = initialFullMaximum(fullMin, model.getDistanceMax());
        sampledMin = Double.NaN;
        sampledMax = Double.NaN;
        sampledRangeApproximate = true;
        // A clamp keeps levels that meet the field anywhere, if only in a corner of the
        // view. Nobody chose the stock levels, so fit them instead.
        pendingRangeAdjustment = stockLevels() ? RangeAdjustment.AUTO_FIT : RangeAdjustment.CLAMP;
    }

    private boolean stockLevels() {
        final PlotConfig stock = PlotConfig.defaults();
        return model.getDistanceMin() == stock.distanceMin()
                && model.getDistanceMax() == stock.distanceMax();
    }

    private void markRangeAdjustment(final RangeAdjustment adjustment) {
        if (adjustment == RangeAdjustment.AUTO_FIT
                || pendingRangeAdjustment == RangeAdjustment.NONE) {
            pendingRangeAdjustment = adjustment;
        }
    }

    /**
     * Pins the slider domain to {@code [minimum, maximum]} and resyncs both
     * sliders from the model, bypassing the sample-derived range resolution
     * a render would apply. This is the seam Swing tests use to drive slider
     * input against a known linear mapping; the range logic never calls it.
     */
    void pinSliderDomain(final double minimum, final double maximum) {
        if (!(minimum < maximum)) {
            throw new IllegalArgumentException("Slider domain requires minimum < maximum");
        }
        fullMin = minimum;
        fullMax = maximum;
        syncSlidersFromModel();
    }

    private void syncSlidersFromModel() {
        suppressSliders = true;
        view.distanceMin.setValue(distanceToSlider(model.getDistanceMin()));
        view.distanceMax.setValue(distanceToSlider(model.getDistanceMax()));
        suppressSliders = false;
        updateDistanceLabels();
        showCursorValue();
    }

    private void updateDistanceLabels() {
        final String fieldLabel = sampledRangeApproximate ? "approx. field" : "field";
        view.distanceMinLabel.setText("Level min: " + fieldText(model.getDistanceMin(), 1)
                + "   (" + fieldLabel + " min: " + sampledText(sampledMin) + ')');
        view.distanceMaxLabel.setText("Level max: " + fieldText(model.getDistanceMax(), 1)
                + "   (" + fieldLabel + " max: " + sampledText(sampledMax) + ')');
    }

    private double sliderToDistance(final int sliderValue) {
        return ScalarRanges.interpolate(fullMin, fullMax,
                sliderValue / (double) SLIDER_TICKS);
    }

    private int distanceToSlider(final double distance) {
        if (fullMax <= fullMin) {
            return SLIDER_TICKS / 2;
        }
        final int value = (int) Math.round(SLIDER_TICKS
                * ScalarRanges.fraction(distance, fullMin, fullMax));
        return Math.clamp(value, 0, SLIDER_TICKS);
    }

    private String sampledText(final double value) {
        return Double.isFinite(value) ? fieldText(value, 1) : "unavailable";
    }

    /** A value of the field with some digits more than the levels have in the legend. */
    private String fieldText(final double value, final int moreDigits) {
        return digitsText(value,
                Math.min(17, moreDigits
                        + PlotRenderer.levelDigits(model.snapshot(), sampledMin, sampledMax)));
    }

    /** A coordinate with the digits it takes to see it change from one pixel to the next. */
    private static String coordinateText(final double value, final double minimum,
            final double maximum, final int pixels) {
        return digitsText(value, ScalarRanges.significantDigits(
                Math.max(Math.abs(minimum), Math.abs(maximum)), (maximum - minimum) / pixels, 5));
    }

    static String digitsText(final double value, final int digits) {
        // Adding 0 takes the sign off a zero, which can be the rounding of a value below it
        return String.format(Locale.ROOT, "%." + digits + "g", value + 0.0);
    }

    private void syncTableFromModel() {
        suppressTable = true;
        view.setFocusRows(model.getFociCopy(), model.getSelectedFocusIndex());
        suppressTable = false;
    }

    private void syncFocusRow(final int index) {
        if (index < 0 || index >= model.getFocusCount()) {
            return;
        }
        final Focus focus = model.getFocus(index);
        suppressTable = true;
        view.focusTableModel.setValueAt(EditableNumbers.format(focus.x()), index, 0);
        view.focusTableModel.setValueAt(EditableNumbers.format(focus.y()), index, 1);
        view.focusTableModel.setValueAt(EditableNumbers.format(focus.weight()), index, 2);
        suppressTable = false;
    }

    private void refreshCursorField() {
        invalidateCursorInfo();
        final PlotSnapshot snapshot = model.snapshot();
        cursorField = DistanceFields.create(snapshot.curveType(), snapshot.foci(),
                snapshot.familyParameter());
    }

    private void invalidateCursorInfo() {
        cursorService.cancel();
        cursorPlace = null;
        view.cursorInfo.setText("Move over plot for coordinates");
        view.cursorInfo.setToolTipText(null);
    }

    private void updateCursorInfo(final int pixelX, final int pixelY) {
        final PlotCanvas canvas = view.canvas;
        final int width = canvas.getWidth();
        final int height = canvas.getHeight();
        if (closed || width < 2 || height < 2 || cursorField == null) {
            return;
        }
        final Viewport viewport = model.getViewport();
        final DistanceField field = cursorField;
        final double x = viewport.worldX(pixelX, width);
        final double y = viewport.worldY(pixelY, height);
        final String place = '(' + coordinateText(x, viewport.xMin(), viewport.xMax(), width) + ", "
                + coordinateText(y, viewport.yMin(), viewport.yMax(), height) + ")   f=";
        cursorPlace = null;
        view.cursorInfo.setText(place + '…');
        view.cursorInfo.setToolTipText(null);
        cursorService.submit(field, x, y, value -> {
            if (cursorRequestMatches(field, viewport, width, height)) {
                cursorPlace = place;
                cursorValue = value;
                showCursorValue();
            }
        }, failure -> {
            if (cursorRequestMatches(field, viewport, width, height)) {
                view.cursorInfo.setText(place + "unavailable");
                view.cursorInfo.setToolTipText(failure.getMessage());
            }
        });
    }

    /** The digits depend on the levels, and those follow a zoom while the pointer rests. */
    private void showCursorValue() {
        if (cursorPlace != null) {
            view.cursorInfo.setText(cursorPlace + fieldText(cursorValue, 2));
        }
    }

    private boolean cursorRequestMatches(final DistanceField field, final Viewport viewport,
            final int width, final int height) {
        return !closed && field == cursorField && viewport.equals(model.getViewport())
                && width == view.canvas.getWidth() && height == view.canvas.getHeight();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        previewTimer.stop();
        fullTimer.stop();
        cursorService.close();
        renderService.close();
        if (activeExport != null) {
            // "Close now" cancelled a running export: give its write a moment to
            // stop and remove its temporary file before the application exits
            renderService.awaitWorker(EXPORT_STOP_WAIT_MILLIS);
        }
    }
}
