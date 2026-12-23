package org.openstreetmap.josm.plugins.treedimensions;

import java.awt.GridLayout;
import java.awt.event.KeyEvent;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JColorChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JList;
import javax.swing.SwingConstants;
import javax.swing.border.TitledBorder;

import org.openstreetmap.josm.gui.dialogs.ToggleDialog;
import org.openstreetmap.josm.spi.preferences.Config;
import org.openstreetmap.josm.tools.ImageProvider;
import org.openstreetmap.josm.tools.ImageProvider.ImageSizes;
import org.openstreetmap.josm.tools.Shortcut;

@SuppressWarnings("serial")
final class TreeMeasurementsDialog extends ToggleDialog {
    private static final String SELECTED_TAB_PREF = "treedimensions.sidebar-selected-tab";
    private static final Icon TREE_ICON = ImageProvider.get(
            "mapmode", "treedimensions/tree-broadleaved", ImageSizes.MENU);
    private static final Icon CROWN_ICON = ImageProvider.get(
            "statusline", "treedimensions/tree-broadleaved-BDOT", ImageSizes.MENU);
    private static final Icon TRUNK_ICON = ImageProvider.get(
            "statusline", "treedimensions/tree-stump", ImageSizes.MENU);

    private final Runnable toggleOverlay;
    private final Runnable startEditing;
    private final Consumer<String> selectMeasurement;
    private final Consumer<Boolean> setAutoTargeting;
    private final Runnable stopEditing;
    private final JCheckBox overlayCheckbox = new JCheckBox("Circles");
    private JCheckBox autoTargetingControl;
    private final JLabel modeStatus = new JLabel("Tool inactive");
    private boolean updatingOverlayState;
    private boolean updatingAutoTargetingControl;
    private boolean updatingAppearanceControls;
    private boolean updatingMeasurementControl;
    private JComboBox<MeasurementOption> measurementControl;
    private JComboBox<Integer> precisionControl;
    private JButton crownColorButton;
    private JButton circumferenceColorButton;
    private JSlider fillControl;
    private JSlider widthControl;
    private JSlider detailControl;
    private JLabel detailValue;
    private JSlider minimumZoomControl;
    private JLabel minimumZoomValue;
    private JCheckBox labelsControl;
    private boolean destroyed;

    TreeMeasurementsDialog(
            Runnable toggleOverlay,
            Runnable startEditing,
            Consumer<String> selectMeasurement,
            Consumer<Boolean> setAutoTargeting,
            Runnable stopEditing) {
        super(
                "Tree measurements",
                "treedimensions/tree-broadleaved-BDOT",
                "Render and edit tree circumference and crown diameter",
                Shortcut.registerShortcut(
                        "plugins/treedimensions/show-dialog",
                        "Show tree measurements panel",
                        KeyEvent.VK_UNDEFINED,
                        Shortcut.NONE),
                280);
        this.toggleOverlay = toggleOverlay;
        this.startEditing = startEditing;
        this.selectMeasurement = selectMeasurement;
        this.setAutoTargeting = setAutoTargeting;
        this.stopEditing = stopEditing;

        JPanel editTab = new JPanel();
        editTab.setLayout(new BoxLayout(editTab, BoxLayout.Y_AXIS));
        editTab.add(createToolPanel());
        editTab.add(new JLabel(
                "<html>Click tree, move to size, click again.<br>"
                        + "Drag center or circle to scale.</html>"));

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Edit", CROWN_ICON, editTab);
        tabs.addTab("Appearance", createAppearancePanel());
        int selectedTab = Config.getPref().getInt(SELECTED_TAB_PREF, 0);
        tabs.setSelectedIndex(Math.max(0, Math.min(tabs.getTabCount() - 1, selectedTab)));
        tabs.addChangeListener(e ->
                Config.getPref().putInt(SELECTED_TAB_PREF, tabs.getSelectedIndex()));
        createLayout(tabs, false, List.of());
    }

    @Override
    public void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        super.destroy();
    }

    void setOverlayEnabled(boolean enabled) {
        updatingOverlayState = true;
        overlayCheckbox.setSelected(enabled);
        updatingOverlayState = false;
    }

    void setEditing(boolean editing) {
        modeStatus.setText(editing ? "Tool active" : "Tool inactive");
    }

    void setAutoTargetingEnabled(boolean enabled) {
        updatingAutoTargetingControl = true;
        autoTargetingControl.setSelected(enabled);
        updatingAutoTargetingControl = false;
    }

    void setMeasurementSelection(String key) {
        MeasurementOption option = MeasurementOption.fromKey(key);
        if (option == null) {
            return;
        }
        updatingMeasurementControl = true;
        measurementControl.setSelectedItem(option);
        updatingMeasurementControl = false;
    }

    private JPanel createToolPanel() {
        JPanel panel = new JPanel(new GridLayout(0, 2, 4, 4));
        panel.setBorder(BorderFactory.createTitledBorder("Edit"));

        overlayCheckbox.addActionListener(e -> {
            if (!updatingOverlayState) {
                toggleOverlay.run();
            }
        });
        panel.add(overlayCheckbox);

        JButton startButton = new JButton("Editor", TREE_ICON);
        startButton.setToolTipText("Toggle the tree measurement editor");
        startButton.addActionListener(e -> startEditing.run());
        panel.add(startButton);

        panel.add(new JLabel("Measure"));
        measurementControl = new JComboBox<>(MeasurementOption.values());
        measurementControl.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(
                    JList<?> list,
                    Object value,
                    int index,
                    boolean isSelected,
                    boolean cellHasFocus) {
                super.getListCellRendererComponent(
                        list, value == null ? "" : value.toString(),
                        index, isSelected, cellHasFocus);
                setIcon(value instanceof MeasurementOption option ? option.icon() : null);
                return this;
            }
        });
        measurementControl.setToolTipText(
                "Choose which measurement type to add; circle-edge drags edit the hit circle");
        measurementControl.addActionListener(e -> {
            MeasurementOption selected =
                    (MeasurementOption) measurementControl.getSelectedItem();
            if (!updatingMeasurementControl && selected != null) {
                selectMeasurement.accept(selected.key());
            }
        });
        panel.add(measurementControl);

        panel.add(new JLabel("Precision"));
        precisionControl = new JComboBox<>(new Integer[] {0, 1, 2});
        precisionControl.setSelectedItem(TreeMeasurementSettings.get().precision());
        precisionControl.setRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(
                    JList<?> list,
                    Object value,
                    int index,
                    boolean isSelected,
                    boolean cellHasFocus) {
                String label = value instanceof Integer precision
                        ? "1" + (precision == 0 ? "" : "." + "0".repeat(precision)) + " m"
                        : "";
                super.getListCellRendererComponent(
                        list, label, index, isSelected, cellHasFocus);
                return this;
            }
        });
        precisionControl.setToolTipText("Decimal places for displayed and saved measurements");
        precisionControl.addActionListener(e -> {
            Integer selected = (Integer) precisionControl.getSelectedItem();
            if (selected != null && !updatingAppearanceControls) {
                TreeMeasurementSettings.setPrecision(selected);
            }
        });
        panel.add(precisionControl);

        panel.add(new JLabel("Auto", TREE_ICON, SwingConstants.LEADING));
        autoTargetingControl = new JCheckBox("On");
        autoTargetingControl.setToolTipText(
                "Choose the missing value when one exists; otherwise use Measure");
        autoTargetingControl.addActionListener(e -> {
            if (!updatingAutoTargetingControl) {
                setAutoTargeting.accept(autoTargetingControl.isSelected());
            }
        });
        panel.add(autoTargetingControl);

        JButton stopButton = new JButton("Previous tool");
        stopButton.setToolTipText("Return to the previous map tool");
        stopButton.addActionListener(e -> stopEditing.run());
        panel.add(stopButton);
        panel.add(modeStatus);
        return panel;
    }

    private JPanel createAppearancePanel() {
        TreeMeasurementSettings.Style style = TreeMeasurementSettings.get();
        JPanel panel = new JPanel(new GridLayout(0, 2, 4, 4));
        TitledBorder border = BorderFactory.createTitledBorder("Appearance");
        panel.setBorder(border);

        panel.add(new JLabel("Crown color", CROWN_ICON, SwingConstants.LEADING));
        crownColorButton = createColorButton(
                "Choose crown diameter color",
                TreeMeasurementSettings::get,
                TreeMeasurementSettings::setCrownColor,
                true);
        panel.add(crownColorButton);
        panel.add(new JLabel("Trunk color", TRUNK_ICON, SwingConstants.LEADING));
        circumferenceColorButton = createColorButton(
                "Choose circumference color",
                TreeMeasurementSettings::get,
                TreeMeasurementSettings::setCircumferenceColor,
                false);
        panel.add(circumferenceColorButton);

        panel.add(new JLabel("Fill"));
        fillControl = new JSlider(0, 100, style.fillAmount());
        fillControl.setPreferredSize(new java.awt.Dimension(110, 36));
        fillControl.setMajorTickSpacing(25);
        fillControl.setPaintTicks(true);
        fillControl.setPaintLabels(true);
        Hashtable<Integer, JLabel> fillLabels = new Hashtable<>();
        fillLabels.put(0, new JLabel("Lines"));
        fillLabels.put(100, new JLabel("Full"));
        fillControl.setLabelTable(fillLabels);
        fillControl.setToolTipText("0 = outline only; 100 = fully opaque fill");
        fillControl.addChangeListener(e -> {
            if (!updatingAppearanceControls) {
                TreeMeasurementSettings.setFillAmount(fillControl.getValue());
            }
        });
        panel.add(fillControl);

        panel.add(new JLabel("Line width"));
        widthControl = new JSlider(10, 50, Math.round(style.strokeWidth() * 10));
        widthControl.setPreferredSize(new java.awt.Dimension(110, 24));
        widthControl.setMajorTickSpacing(10);
        widthControl.setPaintTicks(true);
        JLabel widthValue = new JLabel(formatWidth(widthControl.getValue()));
        widthControl.addChangeListener(e -> {
            float value = widthControl.getValue() / 10.0f;
            widthValue.setText(formatWidth(widthControl.getValue()));
            if (!updatingAppearanceControls) {
                TreeMeasurementSettings.setStrokeWidth(value);
            }
        });
        JPanel widthPanel = new JPanel(new GridLayout(0, 1));
        widthPanel.add(widthControl);
        widthPanel.add(widthValue);
        panel.add(widthPanel);

        panel.add(new JLabel("Detail"));
        detailControl = new JSlider(6, 96, style.segments());
        detailControl.setPreferredSize(new java.awt.Dimension(110, 24));
        detailControl.setMajorTickSpacing(30);
        detailControl.setMinorTickSpacing(6);
        detailControl.setPaintTicks(true);
        detailValue = new JLabel(style.segments() + " points");
        detailControl.addChangeListener(e -> {
            int value = detailControl.getValue();
            detailValue.setText(value + " points");
            if (!updatingAppearanceControls) {
                TreeMeasurementSettings.setSegments(value);
            }
        });
        JPanel detailPanel = new JPanel(new GridLayout(0, 1));
        detailPanel.add(detailControl);
        detailPanel.add(detailValue);
        panel.add(detailPanel);

        panel.add(new JLabel("Minimum zoom"));
        minimumZoomControl = new JSlider(10, 22, style.minimumZoomLevel());
        minimumZoomControl.setPreferredSize(new java.awt.Dimension(110, 24));
        minimumZoomControl.setMajorTickSpacing(2);
        minimumZoomControl.setPaintTicks(true);
        minimumZoomValue = new JLabel("Zoom " + style.minimumZoomLevel());
        minimumZoomControl.setToolTipText(
                "Circles appear at this approximate map zoom level or closer");
        minimumZoomControl.addChangeListener(e -> {
            int value = minimumZoomControl.getValue();
            minimumZoomValue.setText("Zoom " + value);
            if (!updatingAppearanceControls) {
                TreeMeasurementSettings.setMinimumZoomLevel(value);
            }
        });
        JPanel minimumZoomPanel = new JPanel(new GridLayout(0, 1));
        minimumZoomPanel.add(minimumZoomControl);
        minimumZoomPanel.add(minimumZoomValue);
        panel.add(minimumZoomPanel);

        panel.add(new JLabel("Value labels"));
        labelsControl = new JCheckBox("Selected / edited", style.showLabels());
        labelsControl.addActionListener(
                e -> {
                    if (!updatingAppearanceControls) {
                        TreeMeasurementSettings.setShowLabels(labelsControl.isSelected());
                    }
                });
        panel.add(labelsControl);

        JButton reset = new JButton("Reset");
        reset.addActionListener(e -> {
            TreeMeasurementSettings.reset();
            refreshAppearanceControls();
        });
        panel.add(new JLabel());
        panel.add(reset);
        return panel;
    }

    private JButton createColorButton(
            String title,
            Supplier<TreeMeasurementSettings.Style> styleSupplier,
            Consumer<java.awt.Color> setter,
            boolean crown) {
        JButton button = new JButton();
        Runnable refresh = () -> {
            java.awt.Color color = crown
                    ? styleSupplier.get().crownColor()
                    : styleSupplier.get().circumferenceColor();
            updateColorButton(button, color);
        };
        refresh.run();
        button.addActionListener(e -> {
            java.awt.Color selected = JColorChooser.showDialog(this, title,
                    crown ? styleSupplier.get().crownColor()
                            : styleSupplier.get().circumferenceColor());
            if (selected != null) {
                setter.accept(selected);
                refresh.run();
            }
        });
        return button;
    }

    private void refreshAppearanceControls() {
        TreeMeasurementSettings.Style style = TreeMeasurementSettings.get();
        updatingAppearanceControls = true;
        try {
            updateColorButton(crownColorButton, style.crownColor());
            updateColorButton(circumferenceColorButton, style.circumferenceColor());
            fillControl.setValue(style.fillAmount());
            widthControl.setValue(Math.round(style.strokeWidth() * 10));
            detailControl.setValue(style.segments());
            detailValue.setText(style.segments() + " points");
            minimumZoomControl.setValue(style.minimumZoomLevel());
            minimumZoomValue.setText("Zoom " + style.minimumZoomLevel());
            precisionControl.setSelectedItem(style.precision());
            labelsControl.setSelected(style.showLabels());
        } finally {
            updatingAppearanceControls = false;
        }
        revalidate();
        repaint();
    }

    private static void updateColorButton(JButton button, java.awt.Color color) {
        button.setText(String.format(Locale.ROOT, "#%02X%02X%02X",
                color.getRed(), color.getGreen(), color.getBlue()));
        button.setBackground(color);
        button.setForeground(color.getRed() + color.getGreen() + color.getBlue() < 384
                ? java.awt.Color.WHITE : java.awt.Color.BLACK);
    }

    private static String formatWidth(int tenths) {
        return String.format(Locale.ROOT, "%.1f px", tenths / 10.0);
    }

    private enum MeasurementOption {
        CROWN("diameter_crown", "Crown"),
        CIRCUMFERENCE("circumference", "Trunk");

        private final String key;
        private final String label;

        MeasurementOption(String key, String label) {
            this.key = key;
            this.label = label;
        }

        String key() {
            return key;
        }

        Icon icon() {
            return this == CROWN ? CROWN_ICON : TRUNK_ICON;
        }

        static MeasurementOption fromKey(String key) {
            for (MeasurementOption option : values()) {
                if (java.util.Objects.equals(option.key, key)) {
                    return option;
                }
            }
            return null;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
