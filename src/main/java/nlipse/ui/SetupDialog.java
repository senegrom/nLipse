package nlipse.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.WindowConstants;
import javax.swing.table.DefaultTableModel;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotConfig;
import nlipse.render.Viewport;

/** Modal initial-configuration dialog. */
public final class SetupDialog extends JDialog {
    private static final long serialVersionUID = 1L;

    final JComboBox<CurveType> curveType = new JComboBox<>(CurveType.values());
    private final JLabel curveDescription = new JLabel();
    private final JLabel familyParameterLabel = new JLabel("Parameter:");
    final JTextField familyParameter = new JTextField(9);
    final DefaultTableModel focusModel = new DefaultTableModel(
            new String[]{"X", "Y", "Weight"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return String.class;
        }
    };
    final JTable focusTable = new JTable(focusModel);
    final JTextField distanceMin = new JTextField(8);
    final JTextField distanceMax = new JTextField(8);
    private final JTextField curveCount = new JTextField(4);
    private final JTextField xMin = new JTextField(7);
    private final JTextField xMax = new JTextField(7);
    private final JTextField yMin = new JTextField(7);
    private final JTextField yMax = new JTextField(7);
    private final JCheckBox showBackground = new JCheckBox("Show background field");
    private final JCheckBox showExtrema = new JCheckBox("Show sampled min/max");
    private final JCheckBox antiAlias = new JCheckBox("Anti-alias lines and markers");
    final JCheckBox logSpacing = new JCheckBox("Use logarithmic level spacing");
    private final JCheckBox showLegend = new JCheckBox("Show level legend");

    private transient PlotConfig result;
    /** The family the form currently shows; picking it again keeps its settings. */
    private CurveType appliedFamily;

    SetupDialog(final Frame owner, final PlotConfig initial) {
        super(owner, "nLipse Setup", true);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        initialise(initial);
        buildUi();
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    public static PlotConfig showDialog(final Frame owner, final PlotConfig initial) {
        final SetupDialog dialog = new SetupDialog(owner, initial);
        dialog.setVisible(true);
        return dialog.result;
    }

    private void initialise(final PlotConfig initial) {
        curveType.setSelectedItem(initial.curveType());
        appliedFamily = initial.curveType();
        familyParameter.setText(initial.curveType().usesParameter()
                ? initial.curveType().formatParameter(initial.familyParameter()) : "not used");
        updateCurvePresentation(initial.curveType(), initial.familyParameter());
        for (final Focus focus : initial.foci()) {
            focusModel.addRow(new Object[]{EditableNumbers.format(focus.x()),
                    EditableNumbers.format(focus.y()), EditableNumbers.format(focus.weight())});
        }
        focusTable.setRowHeight(22);
        // The main window's editor: an invalid number is marked and never committed.
        focusTable.setDefaultEditor(Object.class, new FiniteNumberCellEditor());
        focusTable.setPreferredScrollableViewportSize(new Dimension(285, 165));

        distanceMin.setText(EditableNumbers.format(initial.distanceMin()));
        distanceMax.setText(EditableNumbers.format(initial.distanceMax()));
        curveCount.setText(Integer.toString(initial.curveCount()));
        xMin.setText(EditableNumbers.format(initial.viewport().xMin()));
        xMax.setText(EditableNumbers.format(initial.viewport().xMax()));
        yMin.setText(EditableNumbers.format(initial.viewport().yMin()));
        yMax.setText(EditableNumbers.format(initial.viewport().yMax()));
        showBackground.setSelected(initial.showBackground());
        showExtrema.setSelected(initial.showExtrema());
        antiAlias.setSelected(initial.antiAlias());
        logSpacing.setSelected(initial.logSpacing());
        showLegend.setSelected(initial.showLegend());
    }

    private void buildUi() {
        final JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        final JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));

        // Picking a family applies its level-spacing default immediately (the
        // main window's type switch does the same); the checkbox stays editable.
        // Levels chosen for another family's field may miss most of this one's,
        // so the fields go back to the stock levels, which are fitted when the plot opens.
        curveType.addActionListener(event -> {
            final CurveType selected = (CurveType) curveType.getSelectedItem();
            // The combo also fires when the current family is picked again, which
            // must not reset a loaded parameter or spacing choice.
            if (selected != null && selected != appliedFamily) {
                appliedFamily = selected;
                logSpacing.setSelected(selected.defaultLogSpacing());
                distanceMin.setText(EditableNumbers.format(PlotConfig.defaults().distanceMin()));
                distanceMax.setText(EditableNumbers.format(PlotConfig.defaults().distanceMax()));
                familyParameter.setText(selected.usesParameter()
                        ? selected.formatParameter(selected.defaultParameter()) : "not used");
                updateCurvePresentation(selected, selected.defaultParameter());
            }
        });
        form.add(labelledRow("Curve family:", curveType));
        curveDescription.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        curveDescription.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(curveDescription);
        final JPanel parameterRow = rowPanel();
        parameterRow.add(familyParameterLabel);
        parameterRow.add(familyParameter);
        form.add(parameterRow);
        familyParameter.addActionListener(event -> refreshParameterExplanation());
        familyParameter.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(final FocusEvent event) {
                refreshParameterExplanation();
            }
        });
        form.add(Box.createVerticalStrut(7));

        final JPanel focusPanel = new JPanel(new BorderLayout(5, 5));
        focusPanel.setBorder(BorderFactory.createTitledBorder("Focus points"));
        focusPanel.add(new JScrollPane(focusTable), BorderLayout.CENTER);
        final JPanel focusButtons = rowPanel();
        final JButton add = new JButton("Add");
        final JButton remove = new JButton("Remove selected");
        add.addActionListener(event -> {
            if (focusModel.getRowCount() >= PlotConfig.MAX_FOCI) {
                JOptionPane.showMessageDialog(this,
                        "At most " + PlotConfig.MAX_FOCI + " focus points are supported.",
                        "Focus limit", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            focusModel.addRow(new Object[]{"0", "0", "1"});
        });
        remove.addActionListener(event -> removeSelectedFoci());
        focusButtons.add(add);
        focusButtons.add(remove);
        focusPanel.add(focusButtons, BorderLayout.SOUTH);
        form.add(focusPanel);
        form.add(Box.createVerticalStrut(7));

        final JPanel distancePanel = new JPanel(new GridBagLayout());
        distancePanel.setBorder(BorderFactory.createTitledBorder("Field levels"));
        final GridBagConstraints constraints = constraints();
        addGrid(distancePanel, constraints, 0, 0, new JLabel("Min:"));
        addGrid(distancePanel, constraints, 1, 0, distanceMin);
        addGrid(distancePanel, constraints, 2, 0, new JLabel("Max:"));
        addGrid(distancePanel, constraints, 3, 0, distanceMax);
        addGrid(distancePanel, constraints, 4, 0, new JLabel("Count:"));
        addGrid(distancePanel, constraints, 5, 0, curveCount);
        form.add(distancePanel);
        form.add(Box.createVerticalStrut(7));

        final JPanel viewportPanel = new JPanel(new GridBagLayout());
        viewportPanel.setBorder(BorderFactory.createTitledBorder("Initial viewport"));
        addGrid(viewportPanel, constraints, 0, 0, new JLabel("X:"));
        addGrid(viewportPanel, constraints, 1, 0, xMin);
        addGrid(viewportPanel, constraints, 2, 0, new JLabel("to"));
        addGrid(viewportPanel, constraints, 3, 0, xMax);
        addGrid(viewportPanel, constraints, 0, 1, new JLabel("Y:"));
        addGrid(viewportPanel, constraints, 1, 1, yMin);
        addGrid(viewportPanel, constraints, 2, 1, new JLabel("to"));
        addGrid(viewportPanel, constraints, 3, 1, yMax);
        addGrid(viewportPanel, constraints, 4, 0, new JLabel("The plot shows at least this region."));
        form.add(viewportPanel);
        form.add(Box.createVerticalStrut(7));

        final JPanel options = new JPanel();
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        options.setBorder(BorderFactory.createTitledBorder("Display"));
        options.add(showBackground);
        options.add(showExtrema);
        options.add(antiAlias);
        options.add(logSpacing);
        options.add(showLegend);
        form.add(options);
        root.add(form, BorderLayout.CENTER);

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        final JButton ok = new JButton("Open plot");
        final JButton cancel = new JButton("Cancel");
        ok.addActionListener(event -> accept());
        cancel.addActionListener(event -> dispose());
        buttons.add(ok);
        buttons.add(cancel);
        root.add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(ok);
        setContentPane(root);
    }

    /**
     * Removes every selected row. An open cell edit is tied to the table's row
     * numbering, which the removal shifts: JTable would later write it into
     * whichever row took that index (or throw past the end). So it is
     * cancelled when its own row goes, and otherwise committed first.
     */
    void removeSelectedFoci() {
        final int[] rows = focusTable.getSelectedRows();
        if (rows.length == 0) {
            return;
        }
        if (focusTable.isEditing()) {
            final int editing = focusTable.getEditingRow();
            if (Arrays.stream(rows).anyMatch(row -> row == editing)) {
                focusTable.getCellEditor().cancelCellEditing();
            } else if (!focusTable.getCellEditor().stopCellEditing()) {
                return; // invalid text in another row stays marked for the user to fix
            }
        }
        for (int index = rows.length - 1; index >= 0; index--) {
            focusModel.removeRow(focusTable.convertRowIndexToModel(rows[index]));
        }
    }

    private void updateCurvePresentation(final CurveType selected, final double parameter) {
        final boolean enabled = selected.usesParameter();
        curveDescription.setText(selected.htmlDescription(467, parameter));
        curveType.setToolTipText(selected.description());
        familyParameterLabel.setText(enabled ? selected.parameterLabel() + ":" : "Parameter:");
        familyParameter.setEnabled(enabled);
        familyParameter.setEditable(enabled);
        familyParameter.setToolTipText(enabled ? selected.parameterDescription() : null);
    }

    private void refreshParameterExplanation() {
        final CurveType selected = (CurveType) curveType.getSelectedItem();
        if (selected == null || !selected.usesParameter()) {
            return;
        }
        try {
            final double parameter = selected.parseParameter(familyParameter.getText());
            familyParameter.setText(selected.formatParameter(parameter));
            updateCurvePresentation(selected, parameter);
        } catch (final IllegalArgumentException ignored) {
            // Keep the user's text so Open plot can report the precise validation error.
        }
    }

    private void accept() {
        if (focusTable.isEditing() && !focusTable.getCellEditor().stopCellEditing()) {
            return;
        }
        try {
            final CurveType selectedType = (CurveType) curveType.getSelectedItem();
            if (selectedType == null) {
                throw new IllegalArgumentException("Select a curve family");
            }
            final List<Focus> foci = new ArrayList<>();
            for (int row = 0; row < focusModel.getRowCount(); row++) {
                foci.add(new Focus(
                        EditableNumbers.parseFinite(focusModel.getValueAt(row, 0), "Focus " + (row + 1) + " X"),
                        EditableNumbers.parseFinite(focusModel.getValueAt(row, 1), "Focus " + (row + 1) + " Y"),
                        EditableNumbers.parseFinite(focusModel.getValueAt(row, 2), "Focus " + (row + 1) + " weight")));
            }
            if (foci.isEmpty()) {
                throw new IllegalArgumentException("At least one focus point is required");
            }
            final double parsedFamilyParameter = selectedType.parseParameter(
                    familyParameter.getText());
            final double parsedDistanceMin = EditableNumbers.parseFinite(distanceMin.getText(), "Minimum level");
            final double parsedDistanceMax = EditableNumbers.parseFinite(distanceMax.getText(), "Maximum level");
            final int parsedCount = parseInteger(curveCount.getText(), "Curve count", 1,
                    PlotConfig.MAX_CURVES);
            final Viewport viewport = new Viewport(
                    EditableNumbers.parseFinite(xMin.getText(), "X min"),
                    EditableNumbers.parseFinite(xMax.getText(), "X max"),
                    EditableNumbers.parseFinite(yMin.getText(), "Y min"),
                    EditableNumbers.parseFinite(yMax.getText(), "Y max"));
            result = new PlotConfig(selectedType, parsedFamilyParameter, foci,
                    parsedDistanceMin, parsedDistanceMax,
                    parsedCount, viewport, showBackground.isSelected(), showExtrema.isSelected(),
                    antiAlias.isSelected(), logSpacing.isSelected(), showLegend.isSelected());
            dispose();
        } catch (final IllegalArgumentException exception) {
            JOptionPane.showMessageDialog(this, exception.getMessage(), "Invalid input",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private static int parseInteger(final Object value, final String field,
            final int minimum, final int maximum) {
        final String text = String.valueOf(value).trim();
        final int parsed;
        try {
            parsed = Integer.parseInt(text);
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException(field + ": '" + text + "' is not an integer");
        }
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException(field + " must be between " + minimum + " and " + maximum);
        }
        return parsed;
    }

    private static JPanel labelledRow(final String label, final Component component) {
        final JPanel row = rowPanel();
        row.add(new JLabel(label));
        row.add(component);
        return row;
    }

    private static JPanel rowPanel() {
        return new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
    }

    private static GridBagConstraints constraints() {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(2, 4, 2, 4);
        constraints.anchor = GridBagConstraints.WEST;
        return constraints;
    }

    private static void addGrid(final JPanel panel, final GridBagConstraints constraints,
            final int x, final int y, final Component component) {
        constraints.gridx = x;
        constraints.gridy = y;
        panel.add(component, constraints);
    }
}
