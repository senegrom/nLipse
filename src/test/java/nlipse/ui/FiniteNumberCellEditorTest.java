package nlipse.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.util.EventObject;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class FiniteNumberCellEditorTest {
    private final JTable table = new JTable(new Object[][]{{"1.0"}}, new Object[]{"Weight"});

    /** 5 typed into a selected weight of 1.0 made it 1.05. */
    @Test
    void aNumberTypedIntoASelectedCellReplacesTheOldOne() throws Exception {
        assertEquals("5", typedAfter(typed(table, '5', 0)));
    }

    /** F2 comes as the action that it is bound to. It opens the old number for a change. */
    @Test
    void f2KeepsTheOldNumber() throws Exception {
        assertEquals("1.05", typedAfter(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, "startEditing")));
    }

    /**
     * A table opens its cell for every key pressed that it has no use for. Opened by one that types
     * nothing it stayed so without a sign, and Delete would spare the row.
     */
    @Test
    void aKeyThatTypesNothingOpensNoCell() throws Exception {
        assertFalse(opens(pressed(table, KeyEvent.VK_WINDOWS, KeyEvent.CHAR_UNDEFINED, 0)));
        assertFalse(opens(pressed(table, KeyEvent.VK_ESCAPE, (char) KeyEvent.VK_ESCAPE, 0)));
        // The press names a digit, but none is typed
        assertFalse(opens(pressed(table, KeyEvent.VK_5, '5', InputEvent.CTRL_DOWN_MASK)));
        assertFalse(opens(pressed(table, KeyEvent.VK_NUMPAD5, '5',
                InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK)));
        // A character comes, but a text field does not take it
        assertFalse(opens(typed(table, '5', InputEvent.ALT_DOWN_MASK)));
        assertFalse(opens(typed(table, (char) KeyEvent.VK_DELETE, 0)));

        assertFalse(opens(typed(table, ' ', 0)), "it selects a row");
        assertTrue(opens(pressed(table, KeyEvent.VK_BACK_SPACE, '\b', 0)), "it empties the cell for a new number");
        assertFalse(opens(pressed(table, KeyEvent.VK_BACK_SPACE, '\b', InputEvent.CTRL_DOWN_MASK)));
    }

    /**
     * Types a 5 over a number in a table of one of the windows. Without the keyboard, which a test
     * does not have, the key goes the way that JTable takes: the press is offered to the chosen cell,
     * and then the listeners hear of the character.
     */
    static void assertADigitReplacesTheNumber(final JTable table) {
        table.changeSelection(1, 2, false, false);
        table.editCellAt(1, 2, pressed(table, KeyEvent.VK_5, '5', 0));
        for (final KeyListener listener : table.getKeyListeners()) {
            listener.keyTyped(typed(table, '5', 0));
        }
        assertTrue(table.isEditing(), "the cell stays shut");
        assertEquals(table.getValueAt(1, 2), ((JTextField) table.getEditorComponent()).getSelectedText(),
                "the 5 joins the old number");
        table.getCellEditor().cancelCellEditing();
    }

    private static KeyEvent pressed(final JTable table, final int key, final char character, final int modifiers) {
        return new KeyEvent(table, KeyEvent.KEY_PRESSED, 0, modifiers, key, character);
    }

    private static KeyEvent typed(final JTable table, final char character, final int modifiers) {
        return new KeyEvent(table, KeyEvent.KEY_TYPED, 0, modifiers, KeyEvent.VK_UNDEFINED, character);
    }

    private boolean opens(final KeyEvent event) throws Exception {
        final boolean[] opened = new boolean[1];
        SwingUtilities.invokeAndWait(() -> {
            table.setDefaultEditor(Object.class, new FiniteNumberCellEditor());
            opened[0] = table.editCellAt(0, 0, event);
        });
        return opened[0];
    }

    /** Has the event open the cell, as JTable does, then types a 5, as Swing does, and ends the edit. */
    private Object typedAfter(final EventObject opening) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            table.setDefaultEditor(Object.class, new FiniteNumberCellEditor());
            assertTrue(table.editCellAt(0, 0, opening));
            ((JTextField) table.getEditorComponent()).replaceSelection("5");
            assertTrue(table.getCellEditor().stopCellEditing());
        });
        return table.getValueAt(0, 0);
    }
}
