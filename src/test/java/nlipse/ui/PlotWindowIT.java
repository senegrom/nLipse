package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import nlipse.model.PlotModel;
import org.junit.jupiter.api.Test;

/** The side panel's real layout, run in CI under Xvfb. */
class PlotWindowIT {
    /** The description was laid out 448 pixels wide in a panel of 390, and started 64 pixels in. */
    @Test
    void everyFamilysDescriptionFitsTheSidePanel() throws Exception {
        withWindow(view -> {
            final JPanel side = sidePanel(view);
            for (final CurveType type : CurveType.values()) {
                view.setCurvePresentation(type, type.defaultParameter());
                view.validate();
                final JLabel label = description(side);
                assertTrue(label.getWidth() >= label.getPreferredSize().width
                        && label.getHeight() >= label.getPreferredSize().height,
                        type + ": " + label.getPreferredSize() + " in " + label.getSize());
                final Rectangle shown = SwingUtilities.convertRectangle(label.getParent(), label.getBounds(), side);
                assertTrue(shown.x < 25, type + " starts at " + shown.x);
                assertTrue(shown.x + label.getPreferredSize().width <= side.getWidth() - 10,
                        type + " ends beyond the panel: " + shown);
            }
        });
    }

    /** The Display and Controls boxes were narrower than the others and indented. */
    @Test
    void allBoxesOfTheSidePanelLineUp() throws Exception {
        withWindow(view -> {
            final List<Integer> lefts = new ArrayList<>();
            final List<Integer> widths = new ArrayList<>();
            for (final Component box : sidePanel(view).getComponents()) {
                if (box instanceof JPanel) {
                    lefts.add(box.getX());
                    widths.add(box.getWidth());
                }
            }
            assertEquals(7, lefts.size());
            assertEquals(1, lefts.stream().distinct().count(), "left edges " + lefts);
            assertEquals(1, widths.stream().distinct().count(), "widths " + widths);
        });
    }

    /** The line of text in the Cursor box took a third of the height that a large window has to spare. */
    @Test
    void onlyTheFocusTableTakesTheSpareHeight() throws Exception {
        withWindow(view -> {
            // Not by way of the window, which Windows makes no higher than the screen
            final JPanel side = sidePanel(view);
            side.setSize(side.getWidth(), side.getPreferredSize().height + 200);
            side.validate();
            final Component foci = SwingUtilities.getAncestorOfClass(JPanel.class, view.focusTable);
            for (final Component box : side.getComponents()) {
                if (box instanceof JPanel && box != foci) {
                    assertEquals(box.getPreferredSize().height, box.getHeight(), box.toString());
                }
            }
        });
    }

    /** Over the table the wheel did nothing, also with all foci in sight and the panel longer than the window. */
    @Test
    void theWheelOverAShortTableScrollsThePanel() throws Exception {
        withWindow(view -> {
            final JScrollPane table = (JScrollPane) view.focusTable.getParent().getParent();
            final JScrollPane panel = (JScrollPane) sidePanel(view).getParent().getParent();
            setFoci(view, 3, -1);
            wheel(view.focusTable);
            assertTrue(panel.getVerticalScrollBar().getValue() > 0, "the panel stands still");

            panel.getVerticalScrollBar().setValue(0);
            setFoci(view, 30, -1);
            wheel(view.focusTable);
            assertTrue(table.getVerticalScrollBar().getValue() > 0, "the table stands still");
            assertEquals(0, panel.getVerticalScrollBar().getValue());
        });
    }

    /**
     * The last row can lie at the lower end of the table and that below the edge of the panel. On
     * a small screen, where the panel shows little of the table, the panel must stay, or the first
     * click in the plot would push the curve family out of sight.
     */
    @Test
    void thePanelMovesForARowIfItShowsMostOfTheTable() throws Exception {
        withWindow(view -> {
            view.setSize(1100, 500);
            setFoci(view, 30, -1);
            final JPanel side = sidePanel(view);
            final JScrollPane panel = (JScrollPane) side.getParent().getParent();
            final JComponent table = (JComponent) view.focusTable.getParent().getParent();
            final int most = table.getHeight() * 2 / 3;
            final int mostShown = SwingUtilities.convertPoint(table, 0, most, side).y
                    - panel.getViewport().getHeight();
            panel.getVerticalScrollBar().setValue(mostShown + 1);
            assertEquals(most + 1, table.getVisibleRect().height);
            view.selectFocusRow(29);
            assertTrue(view.focusTable.getVisibleRect().contains(view.focusTable.getCellRect(29, 0, true)),
                    "the row is out of sight: " + view.focusTable.getVisibleRect());

            panel.getVerticalScrollBar().setValue(mostShown);
            view.selectFocusRow(28);
            assertEquals(mostShown, panel.getVerticalScrollBar().getValue(), "the panel leaves the other controls");
        });
    }

    /** The digit was appended to the old number. */
    @Test
    void aDigitTypedOverANumberReplacesIt() throws Exception {
        withWindow(view -> {
            setFoci(view, 3, -1);
            FiniteNumberCellEditorTest.assertADigitReplacesTheNumber(view.focusTable);
        });
    }

    /** "Remove" did nothing without a selection, and it never removes the last focus. */
    @Test
    void removeIsEnabledWhenThereIsAFocusToRemove() throws Exception {
        withWindow(view -> {
            assertFalse(view.removeFocus.isEnabled());
            setFoci(view, 2, 1);
            assertTrue(view.removeFocus.isEnabled());
            view.focusTable.clearSelection();
            assertFalse(view.removeFocus.isEnabled());
            setFoci(view, 1, 0);
            assertFalse(view.removeFocus.isEnabled());
            setFoci(view, 2, 0);
            assertTrue(view.removeFocus.isEnabled());
        });
    }

    private static void setFoci(final PlotWindow view, final int count, final int selected) {
        view.setFocusRows(Collections.nCopies(count, new Focus(0, 0, 1)), selected);
        view.validate();
    }

    private static void wheel(final Component target) {
        target.dispatchEvent(new MouseWheelEvent(target, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(),
                0, 5, 5, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1));
    }

    /** "Restore down" gave a window of 720 by 500 in the corner of the screen, more than half of it side panel. */
    @Test
    void theRestoredWindowHasRoomForThePlot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final PlotWindow view = new PlotWindow(new PlotModel(PlotConfig.defaults()).snapshot(), "restored");
            try {
                assertInTheMiddleOfTheScreen(view.getBounds());
                assertTrue(view.canvas.getWidth() > 600 && view.canvas.getHeight() > 500, "plot " + view.canvas.getSize());
            } finally {
                view.dispose();
            }
        });
    }

    @Test
    void aWindowIsNoLargerThanTheScreen() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = new JDialog();
            try {
                dialog.add(Box.createRigidArea(new Dimension(20_000, 20_000)));
                PlotWindow.packOnScreen(dialog);
                assertInTheMiddleOfTheScreen(dialog.getBounds());
            } finally {
                dialog.dispose();
            }
        });
    }

    static void assertInTheMiddleOfTheScreen(final Rectangle window) {
        final Rectangle free = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        assertTrue(free.contains(window), window + " on " + free);
        assertEquals(free.getCenterX(), window.getCenterX(), 1, window + " on " + free);
        assertEquals(free.getCenterY(), window.getCenterY(), 1, window + " on " + free);
    }

    /** The label with the family's HTML text, wherever it sits in the panel. */
    private static JLabel description(final Container container) {
        for (final Component child : container.getComponents()) {
            if (child instanceof JLabel label && label.getText() != null
                    && label.getText().startsWith("<html>")) {
                return label;
            }
            if (child instanceof Container inner) {
                final JLabel found = description(inner);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JPanel sidePanel(final PlotWindow view) {
        for (final Component child : view.getContentPane().getComponents()) {
            if (child instanceof JScrollPane scroll) {
                return (JPanel) scroll.getViewport().getView();
            }
        }
        throw new AssertionError("no side panel");
    }

    @FunctionalInterface
    private interface WindowAction {
        void accept(PlotWindow view);
    }

    private static void withWindow(final WindowAction action) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final PlotWindow view = new PlotWindow(new PlotModel(PlotConfig.defaults()).snapshot(), "layout");
            try {
                view.setExtendedState(Frame.NORMAL);
                view.setSize(1100, 700);
                view.setVisible(true);
                view.validate();
                action.accept(view);
            } finally {
                view.dispose();
            }
        });
    }
}
