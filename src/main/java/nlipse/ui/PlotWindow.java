package nlipse.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.table.DefaultTableModel;
import nlipse.model.CurveType;
import nlipse.model.Focus;
import nlipse.model.PlotSnapshot;

/** Swing view only; interaction and rendering orchestration live in PlotController. */
public final class PlotWindow extends JFrame {
    private static final long serialVersionUID = 1L;

    final PlotCanvas canvas = new PlotCanvas();
    final JComboBox<CurveType> curveType = new JComboBox<>(CurveType.values());
    private final JLabel curveDescription = new JLabel();
    private final JLabel familyParameterLabel = new JLabel("Parameter:");
    final JTextField familyParameter = new JTextField(9);
    final JSlider distanceMin = new JSlider(0, 1000, 50);
    final JSlider distanceMax = new JSlider(0, 1000, 950);
    final JLabel distanceMinLabel = new JLabel();
    final JLabel distanceMaxLabel = new JLabel();
    final JTextField curveCount = new JTextField(4);
    final JCheckBox logSpacing = new JCheckBox("Log spacing");
    final JCheckBox showBackground = new JCheckBox("Background field");
    final JCheckBox showExtrema = new JCheckBox("Min/max samples");
    final JCheckBox antiAlias = new JCheckBox("Anti-alias lines and markers");
    final JCheckBox showLegend = new JCheckBox("Level legend");
    final DefaultTableModel focusTableModel = new DefaultTableModel(
            new String[]{"X", "Y", "Weight"}, 0) {
        private static final long serialVersionUID = 1L;

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return String.class;
        }
    };
    final JTable focusTable = new JTable(focusTableModel);
    private final JScrollPane tableScroll = new JScrollPane(focusTable);
    final JButton addFocus = new JButton("Add");
    final JButton removeFocus = new JButton("Remove");
    final JButton fitDistance = new JButton("Fit levels");
    final JButton resetView = new JButton("Reset view");
    final JButton saveSetup = new JButton("Save setup…");
    final JButton loadSetup = new JButton("Load setup…");
    final JButton exportImage = new JButton("Export PNG…");
    final JButton exportSvg = new JButton("Export SVG…");
    final JLabel cursorInfo = new JLabel("Move over plot for coordinates");
    final JLabel renderInfo = new JLabel(" ", SwingConstants.LEFT);

    public PlotWindow(final PlotSnapshot snapshot, final String version) {
        super("nLipse " + version);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout());
        add(canvas, BorderLayout.CENTER);
        add(buildSidePanel(), BorderLayout.EAST);
        setMinimumSize(new Dimension(720, 500));
        syncControls(snapshot);
        // The size that "Restore down" returns to
        packOnScreen(this);
        setExtendedState(Frame.MAXIMIZED_BOTH);
    }

    /** Gives a window its natural size, or as much of it as the screen has room for, in the middle. */
    static void packOnScreen(final Window window) {
        window.pack();
        final Rectangle free = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        window.setSize(Math.min(window.getWidth(), free.width), Math.min(window.getHeight(), free.height));
        window.setLocationRelativeTo(null);
    }

    private JScrollPane buildSidePanel() {
        final JPanel side = new SidePanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        // The status line is often wider than the panel; its tooltip shows all of it
        renderInfo.addPropertyChangeListener("text",
                event -> renderInfo.setToolTipText((String) event.getNewValue()));

        final JPanel typePanel = new TitledColumn("Curve family");
        final JPanel typeRow = rowPanel();
        typeRow.add(curveType);
        typePanel.add(typeRow);
        curveDescription.setBorder(BorderFactory.createEmptyBorder(0, 7, 5, 7));
        typePanel.add(curveDescription);
        final JPanel parameterRow = rowPanel();
        parameterRow.add(familyParameterLabel);
        parameterRow.add(familyParameter);
        typePanel.add(parameterRow);
        side.add(typePanel);
        side.add(Box.createVerticalStrut(6));

        final JPanel distancePanel = new TitledColumn("Field levels");
        distancePanel.add(distanceMinLabel);
        distancePanel.add(leftAligned(distanceMin));
        distancePanel.add(distanceMaxLabel);
        distancePanel.add(leftAligned(distanceMax));
        final JPanel countRow = rowPanel();
        countRow.add(new JLabel("Count:"));
        countRow.add(curveCount);
        logSpacing.setToolTipText("The levels stay evenly spaced while the lower one is 0 or less");
        countRow.add(logSpacing);
        distancePanel.add(countRow);
        final JPanel distanceButtons = rowPanel();
        distanceButtons.add(fitDistance);
        distanceButtons.add(resetView);
        distancePanel.add(distanceButtons);
        side.add(distancePanel);
        side.add(Box.createVerticalStrut(8));

        final JPanel options = new TitledColumn("Display");
        options.add(showBackground);
        options.add(showExtrema);
        options.add(antiAlias);
        options.add(showLegend);
        side.add(options);
        side.add(Box.createVerticalStrut(8));

        final JPanel session = new TitledColumn("Session");
        final JPanel setupRow = rowPanel();
        setupRow.add(saveSetup);
        setupRow.add(loadSetup);
        session.add(setupRow);
        final JPanel exportRow = rowPanel();
        exportRow.add(exportImage);
        exportRow.add(exportSvg);
        session.add(exportRow);
        side.add(session);
        side.add(Box.createVerticalStrut(8));

        final JPanel cursorPanel = new TitledColumn("Cursor");
        cursorPanel.add(cursorInfo);
        side.add(cursorPanel);
        side.add(Box.createVerticalStrut(8));

        focusTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        focusTable.setRowHeight(22);
        FiniteNumberCellEditor.install(focusTable);
        final JPanel focusPanel = leftAligned(new JPanel(new BorderLayout(5, 5)));
        focusPanel.setBorder(BorderFactory.createTitledBorder("Focus points"));
        tableScroll.setPreferredSize(new Dimension(275, 210));
        // It would keep the wheel to itself even with all its rows in sight
        tableScroll.addMouseWheelListener(event -> {
            if (!tableScroll.getVerticalScrollBar().isVisible()) {
                focusPanel.dispatchEvent(SwingUtilities.convertMouseEvent(tableScroll, event, focusPanel));
            }
        });
        focusPanel.add(tableScroll, BorderLayout.CENTER);
        final JPanel focusButtons = rowPanel();
        focusButtons.add(addFocus);
        focusButtons.add(removeFocus);
        removeFocus.setEnabled(false);
        // The last focus cannot be removed
        focusTable.getSelectionModel().addListSelectionListener(event -> removeFocus.setEnabled(
                focusTable.getSelectedRow() >= 0 && focusTable.getRowCount() > 1));
        focusPanel.add(focusButtons, BorderLayout.SOUTH);
        side.add(focusPanel);
        side.add(Box.createVerticalStrut(8));

        final JPanel controls = new TitledColumn("Controls");
        controls.add(new JLabel("Left-click/drag: add or move focus"));
        controls.add(new JLabel("Right-click: remove focus"));
        controls.add(new JLabel("Middle-drag: pan"));
        controls.add(new JLabel("Mouse wheel: zoom"));
        controls.add(new JLabel("Plot-focused arrows: nudge"));
        controls.add(new JLabel("Shift+arrows: fine nudge"));
        controls.add(new JLabel("Delete: remove selected focus"));
        side.add(controls);
        side.add(Box.createVerticalStrut(8));
        side.add(renderInfo);
        side.add(Box.createVerticalGlue());

        final JScrollPane scroll = new JScrollPane(side);
        scroll.setBorder(null);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(new Dimension(405, 0));
        // Without this a wheel notch moves the panel by 3 pixels
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private static JPanel rowPanel() {
        return leftAligned(new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2)));
    }

    /**
     * A vertical box lines up its rows by their alignment. Panels and sliders are
     * centred by default, labels start on the left: mixed in one column, the
     * labels were pushed to the right and cut off there.
     */
    static <T extends JComponent> T leftAligned(final T component) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);
        return component;
    }

    /** A titled box as wide as its column and as high as its rows, which are left-aligned below each other. */
    static final class TitledColumn extends JPanel {
        private static final long serialVersionUID = 1L;

        TitledColumn(final String title) {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(BorderFactory.createTitledBorder(title));
            leftAligned(this);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    /**
     * The side panel keeps a fixed width but its natural height. A fixed
     * 800-pixel height made the scroll pane stop short: the panel needs about
     * 1000 pixels, so on smaller screens the lower controls and the status line
     * were cut off without a way to scroll to them.
     */
    static final class SidePanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private static final int PANEL_WIDTH = 390;
        /** What the panel's, the box's and the label's own borders leave for the family's description. */
        static final int TEXT_WIDTH = PANEL_WIDTH - 50;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(PANEL_WIDTH, super.getPreferredSize().height);
        }
    }

    /** Align every control but the sliders and the focus table with the model
     *  (after a setup load); the controller fills the table under its own flag.
     *  Callers must hold the controller's suppress flags: the combo and
     *  checkbox listeners fire on programmatic changes too. */
    void syncControls(final PlotSnapshot snapshot) {
        curveType.setSelectedItem(snapshot.curveType());
        setCurvePresentation(snapshot.curveType(), snapshot.familyParameter());
        curveCount.setText(Integer.toString(snapshot.curveCount()));
        logSpacing.setSelected(snapshot.logSpacing());
        showBackground.setSelected(snapshot.showBackground());
        showExtrema.setSelected(snapshot.showExtrema());
        antiAlias.setSelected(snapshot.antiAlias());
        showLegend.setSelected(snapshot.showLegend());
    }

    void setCurvePresentation(final CurveType type, final double parameter) {
        final boolean enabled = type.usesParameter();
        curveDescription.setText(type.htmlDescription(SidePanel.TEXT_WIDTH, parameter));
        curveType.setToolTipText(type.description());
        familyParameterLabel.setText(enabled ? type.parameterLabel() + ":" : "Parameter:");
        familyParameter.setEnabled(enabled);
        familyParameter.setEditable(enabled);
        familyParameter.setText(enabled ? type.formatParameter(parameter) : "not used");
        familyParameter.setToolTipText(enabled ? type.parameterDescription() : null);
    }

    void setFocusRows(final List<Focus> foci, final int selectedIndex) {
        focusTableModel.setRowCount(0);
        for (final Focus focus : foci) {
            focusTableModel.addRow(new Object[]{EditableNumbers.format(focus.x()),
                    EditableNumbers.format(focus.y()), EditableNumbers.format(focus.weight())});
        }
        if (selectedIndex >= 0 && selectedIndex < foci.size()) {
            selectFocusRow(selectedIndex);
        } else {
            focusTable.clearSelection();
        }
    }

    /**
     * Selects a focus and scrolls to its row. The side panel moves along only if it shows two
     * thirds of the table: on a small screen, where it shows less, every click in the plot
     * would push the controls above the table out of sight.
     */
    void selectFocusRow(final int index) {
        final boolean tableInSight = tableScroll.getVisibleRect().height > tableScroll.getHeight() * 2 / 3;
        focusTable.setRowSelectionInterval(index, index);
        final Rectangle row = focusTable.getCellRect(index, 0, true);
        focusTable.scrollRectToVisible(row);
        if (tableInSight) {
            tableScroll.scrollRectToVisible(SwingUtilities.convertRectangle(focusTable, row, tableScroll));
        }
    }

}
