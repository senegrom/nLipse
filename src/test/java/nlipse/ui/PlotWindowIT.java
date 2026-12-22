package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import nlipse.model.CurveType;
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
