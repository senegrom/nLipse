package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import org.junit.jupiter.api.Test;

/** The setup dialog's focus table under real Swing editing, run in CI under Xvfb. */
class SetupDialogIT {
    @Test
    void removingTheEditedRowDropsItsEditInsteadOfMovingItToTheNextRow() throws Exception {
        withDialog(dialog -> {
            edit(dialog, 1, "99");
            dialog.focusTable.setRowSelectionInterval(1, 1);
            dialog.removeSelectedFoci();
            assertFalse(dialog.focusTable.isEditing());
            assertRows(dialog, 1, 10, 3, 30);
        });
    }

    @Test
    void removingTheLastRowWhileEditingItLeavesAConsistentTable() throws Exception {
        withDialog(dialog -> {
            edit(dialog, 2, "99");
            dialog.focusTable.setRowSelectionInterval(2, 2);
            dialog.removeSelectedFoci();
            assertFalse(dialog.focusTable.isEditing());
            assertRows(dialog, 1, 10, 2, 20);
        });
    }

    @Test
    void anEditInAnotherRowIsCommittedToThatRowBeforeTheRemoval() throws Exception {
        withDialog(dialog -> {
            edit(dialog, 2, "77");
            dialog.focusTable.setRowSelectionInterval(0, 0);
            dialog.removeSelectedFoci();
            assertRows(dialog, 2, 20, 77, 30);
        });
    }

    @Test
    void everySelectedRowIsRemoved() throws Exception {
        withDialog(dialog -> {
            dialog.focusTable.setRowSelectionInterval(0, 0);
            dialog.focusTable.addRowSelectionInterval(2, 2);
            dialog.removeSelectedFoci();
            assertRows(dialog, 2, 20);
        });
    }

    /** The key opened an editor and beeped, and the button was there for nothing without a selection. */
    @Test
    void deleteRemovesTheSelectedRowsAndTheButtonNeedsSome() throws Exception {
        withDialog(dialog -> {
            final JButton remove = button(dialog, "Remove selected");
            assertFalse(remove.isEnabled());
            edit(dialog, 0, "99");
            dialog.focusTable.setRowSelectionInterval(0, 1);
            assertTrue(remove.isEnabled());
            PlotControllerInteractionIT.press(dialog.focusTable, KeyEvent.VK_DELETE);
            assertRows(dialog, 1, 10, 2, 20, 3, 30);

            dialog.focusTable.getCellEditor().cancelCellEditing();
            PlotControllerInteractionIT.press(dialog.focusTable, KeyEvent.VK_DELETE);
            assertRows(dialog, 3, 30);
            assertFalse(remove.isEnabled());
            assertEquals(-1, dialog.focusTable.getSelectionModel().getLeadSelectionIndex(),
                    "a digit typed next would replace a number in the row beside");
        });
    }

    /** The digit was appended to the old number. */
    @Test
    void aDigitTypedOverANumberReplacesIt() throws Exception {
        withDialog(dialog -> FiniteNumberCellEditorTest.assertADigitReplacesTheNumber(dialog.focusTable));
    }

    /** Added to a long table it lay below the edge, and "Add" seemed to do nothing. */
    @Test
    void anAddedRowIsInSight() throws Exception {
        withDialog(dialog -> {
            final JButton add = button(dialog, "Add");
            // Without the window, whose table has hardly a row in sight on a very low screen
            final Container form = (Container) dialog.getContentPane().getComponent(0);
            form.setSize(form.getPreferredSize());
            form.validate();
            for (int row = 3; row < 20; row++) {
                add.doClick(0);
                form.validate();
                assertTrue(dialog.focusTable.getVisibleRect().contains(dialog.focusTable.getCellRect(row, 0, true)),
                        "row " + row + " is not within " + dialog.focusTable.getVisibleRect());
            }
        });
    }

    private static JButton button(final Container container, final String text) {
        for (final Component child : container.getComponents()) {
            if (child instanceof JButton button && text.equals(button.getText())) {
                return button;
            }
            final JButton found = child instanceof Container inner ? button(inner, text) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static void edit(final SetupDialog dialog, final int row, final String text) {
        dialog.focusTable.editCellAt(row, 0);
        ((JTextField) dialog.focusTable.getEditorComponent()).setText(text);
    }

    /** Expected rows as x, y pairs, compared by value (the table shows 1.0 for 1). */
    private static void assertRows(final SetupDialog dialog, final double... xy) {
        assertEquals(xy.length / 2, dialog.focusModel.getRowCount());
        for (int row = 0; row < xy.length / 2; row++) {
            assertEquals(xy[2 * row], value(dialog, row, 0), "row " + row + " x");
            assertEquals(xy[2 * row + 1], value(dialog, row, 1), "row " + row + " y");
        }
    }

    private static double value(final SetupDialog dialog, final int row, final int column) {
        return Double.parseDouble(String.valueOf(dialog.focusModel.getValueAt(row, column)));
    }

    /**
     * The combo fires its action when the current family is picked again. That
     * reset a loaded parameter to the family default, and the spacing choice with it.
     */
    @Test
    void pickingTheCurrentFamilyAgainKeepsItsSettings() throws Exception {
        final CurveType family = CurveType.POWER_MEAN;
        withDialog(family, 2.5, dialog -> {
            dialog.logSpacing.setSelected(!family.defaultLogSpacing());
            dialog.curveType.setSelectedItem(family);
            assertEquals(family.formatParameter(2.5), dialog.familyParameter.getText());
            assertEquals(!family.defaultLogSpacing(), dialog.logSpacing.isSelected());

            dialog.curveType.setSelectedItem(CurveType.LIPSE);
            dialog.curveType.setSelectedItem(family);
            assertEquals(family.formatParameter(family.defaultParameter()),
                    dialog.familyParameter.getText(), "a new family still starts from its defaults");
        });
    }

    /**
     * From the second start on the fields offer the levels of the last session. Another family
     * kept them, and the plot opened with contours in some corners only.
     */
    @Test
    void pickingAnotherFamilyReturnsToTheStockLevels() throws Exception {
        withDialog(dialog -> {
            dialog.distanceMin.setText("5.19");
            dialog.distanceMax.setText("13.88");
            dialog.curveType.setSelectedItem(CurveType.LIPSE);
            assertEquals("5.19", dialog.distanceMin.getText(), "the same family keeps its levels");

            dialog.curveType.setSelectedItem(CurveType.FARTHEST);
            final PlotConfig stock = PlotConfig.defaults();
            assertEquals(stock.distanceMin(), Double.parseDouble(dialog.distanceMin.getText()));
            assertEquals(stock.distanceMax(), Double.parseDouble(dialog.distanceMax.getText()));
        });
    }

    /** The description and the Display box began in the middle, the fields of the two boxes stood there. */
    @Test
    void allRowsStandFlushLeft() throws Exception {
        withDialog(CurveType.POWER_MEAN, 1, dialog -> {
            final Container form = (Container) dialog.getContentPane().getComponent(0);
            final int width = form.getWidth();
            for (final Component row : form.getComponents()) {
                assertEquals(0, row.getX(), "left edge of " + row);
            }
            for (final JTextField first : List.of(dialog.familyParameter, dialog.distanceMin)) {
                final int left = SwingUtilities.convertPoint(first, 0, 0, form).x;
                assertTrue(left < width / 4, "a field at " + left + " of " + width);
            }
            assertTrue(Arrays.stream(form.getComponents()).filter(row -> row.getWidth() == width).count() >= 4,
                    "the four boxes are as wide as the dialog");
        });
    }

    /**
     * On a screen of 1280 by 720 "Open plot" lay behind the taskbar: the dialog needs up to 735
     * pixels and has 672 there. It gets no higher than the screen, and its table gives way.
     */
    @Test
    void onALowScreenTheTableGivesWay() throws Exception {
        withDialog(CurveType.POWER_MEAN, 1, dialog -> {
            final int missing = 735 - 672;
            final Container form = (Container) dialog.getContentPane().getComponent(0);
            final Component foci = SwingUtilities.getAncestorOfClass(JPanel.class, dialog.focusTable);
            // Without the window, which has its natural height only where the screen is high enough
            form.setSize(form.getPreferredSize());
            form.validate();
            final int[] heights = Arrays.stream(form.getComponents()).mapToInt(row ->
                    row == foci ? row.getHeight() - missing : row.getHeight()).toArray();
            form.setSize(form.getWidth(), form.getHeight() - missing);
            form.validate();

            assertArrayEquals(heights, Arrays.stream(form.getComponents()).mapToInt(Component::getHeight).toArray());
            final Component last = form.getComponent(form.getComponentCount() - 1);
            assertTrue(last.getY() + last.getHeight() <= form.getHeight(), last + " ends below " + form.getHeight());
            final int rows = dialog.focusTable.getParent().getHeight() / dialog.focusTable.getRowHeight();
            assertTrue(rows >= 3, "room for " + rows + " foci");
        });
    }

    @Test
    void theDialogStaysOnTheScreen() throws Exception {
        withDialog(CurveType.POWER_MEAN, 1, dialog -> PlotWindowIT.assertInTheMiddleOfTheScreen(dialog.getBounds()));
    }

    /** Swing gave it a hidden owner, and Windows has no button in the taskbar for an owned window. */
    @Test
    void theDialogHasNoOwner() throws Exception {
        withDialog(dialog -> assertNull(dialog.getOwner()));
    }

    private static void withDialog(final Consumer<SetupDialog> action) throws Exception {
        final PlotConfig defaults = PlotConfig.defaults();
        withDialog(defaults.curveType(), defaults.familyParameter(), action);
    }

    private static void withDialog(final CurveType family, final double parameter,
            final Consumer<SetupDialog> action) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final PlotConfig defaults = PlotConfig.defaults();
            final PlotConfig config = new PlotConfig(family, parameter,
                    List.of(new Focus(1, 10, 1), new Focus(2, 20, 1), new Focus(3, 30, 1)),
                    defaults.distanceMin(), defaults.distanceMax(), defaults.curveCount(),
                    defaults.viewport(), defaults.showBackground(), defaults.showExtrema(),
                    defaults.antiAlias(), defaults.logSpacing(), defaults.showLegend());
            final SetupDialog dialog = new SetupDialog(config);
            try {
                action.accept(dialog);
            } finally {
                dialog.dispose();
            }
        });
    }
}
