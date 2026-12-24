package nlipse.ui;

import java.awt.Component;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.EventObject;
import javax.swing.DefaultCellEditor;
import javax.swing.JTable;
import javax.swing.JTextField;

/** Reject invalid values before JTable can commit them to its model. */
final class FiniteNumberCellEditor extends DefaultCellEditor {
    private static final long serialVersionUID = 1L;

    /** The cell was opened by a key typed into it, not by F2 or a double click. */
    private boolean typedInto;

    FiniteNumberCellEditor() {
        super(new JTextField());
        setClickCountToStart(2);
    }

    /** Makes this the editor of a table, and has a character typed there open the chosen cell. */
    static void install(final JTable table) {
        table.setDefaultEditor(Object.class, new FiniteNumberCellEditor());
        table.addKeyListener(new KeyAdapter() {
            @Override
            public void keyTyped(final KeyEvent event) {
                if (!table.isEditing()) {
                    table.editCellAt(table.getSelectionModel().getLeadSelectionIndex(),
                            table.getColumnModel().getSelectionModel().getLeadSelectionIndex(), event);
                }
            }
        });
    }

    /**
     * By itself a table opens the chosen cell for every key pressed that it has no use for. One that
     * types nothing, such as Escape, F5 or Ctrl+5, would leave it open, and Delete would then spare
     * the row. Whether a key types is known only when its character comes, so the cell waits for
     * that. It stays shut for a blank, with which a table selects a row. Backspace types nothing,
     * but it empties the cell for a new number.
     */
    @Override
    public boolean isCellEditable(final EventObject event) {
        typedInto = event instanceof KeyEvent;
        if (!(event instanceof KeyEvent key)) {
            return super.isCellEditable(event);
        }
        final boolean command = key.isControlDown() || key.isAltDown() || key.isMetaDown();
        return !command && (key.getID() == KeyEvent.KEY_TYPED
                ? key.getKeyChar() > ' ' && !Character.isISOControl(key.getKeyChar())
                : key.getKeyCode() == KeyEvent.VK_BACK_SPACE);
    }

    @Override
    public Component getTableCellEditorComponent(final JTable table, final Object value,
            final boolean selected, final int row, final int column) {
        final JTextField field = (JTextField) getComponent();
        InputValidation.accept(field);
        super.getTableCellEditorComponent(table, value, selected, row, column);
        if (typedInto) {
            // The key comes next and replaces the old number
            field.selectAll();
        }
        return field;
    }

    @Override
    public boolean stopCellEditing() {
        final JTextField field = (JTextField) getComponent();
        try {
            EditableNumbers.parseFinite(field.getText(), "Value");
        } catch (final IllegalArgumentException invalid) {
            InputValidation.reject(field, invalid.getMessage());
            return false;
        }
        InputValidation.accept(field);
        return super.stopCellEditing();
    }
}
