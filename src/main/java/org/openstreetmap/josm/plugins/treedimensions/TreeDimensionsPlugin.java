package org.openstreetmap.josm.plugins.treedimensions;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import org.openstreetmap.josm.spi.preferences.Config;
import org.openstreetmap.josm.command.ChangePropertyCommand;
import org.openstreetmap.josm.data.Bounds;
import org.openstreetmap.josm.data.UndoRedoHandler;
import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.MapFrame;
import org.openstreetmap.josm.gui.MapView;
import org.openstreetmap.josm.gui.IconToggleButton;
import org.openstreetmap.josm.gui.layer.MapViewPaintable;
import org.openstreetmap.josm.actions.mapmode.MapMode;
import org.openstreetmap.josm.plugins.Plugin;
import org.openstreetmap.josm.plugins.PluginInformation;
import org.openstreetmap.josm.tools.GBC;
import org.openstreetmap.josm.tools.ImageProvider;
import org.openstreetmap.josm.tools.ImageProvider.ImageSizes;
import org.openstreetmap.josm.tools.Shortcut;

/**
 * Displays and edits ground-distance circles around mapped tree nodes.
 */
public final class TreeDimensionsPlugin extends Plugin {
    private static final String AUTO_TARGETING_PREF = "treedimensions.auto-targeting";
    private static final String OVERLAY_VISIBLE_PREF = "treedimensions.overlay-visible";
    private static final String MEASUREMENT_TYPE_PREF = "treedimensions.measurement-type";
    private static final Icon TREE_MENU_ICON = ImageProvider.get(
            "mapmode", "treedimensions/tree-broadleaved", ImageSizes.MENU);
    private static final Icon CROWN_MENU_ICON = ImageProvider.get(
            "statusline", "treedimensions/tree-broadleaved-BDOT", ImageSizes.MENU);
    private static final Icon TRUNK_MENU_ICON = ImageProvider.get(
            "statusline", "treedimensions/tree-stump", ImageSizes.MENU);

    private TreeOverlay overlay;
    private TreeMeasurementMapMode editingMode;
    private TreeMeasurementsDialog measurementsDialog;
    private boolean overlayVisible;
    private boolean autoTargetingEnabled;
    private String preferredMeasurementKey = TreeOverlay.CROWN_KEY;
    private JLabel measurementTypeIndicator;
    private final Shortcut editShortcut;
    private final AbstractAction editAction;
    private final Shortcut measurementTypeShortcut;
    private final AbstractAction measurementTypeAction;
    private final JCheckBoxMenuItem autoTargetingItem;

    public TreeDimensionsPlugin(PluginInformation info) {
        super(info);

        JMenu toolsMenu = MainApplication.getMenu().toolsMenu;
        autoTargetingEnabled = Config.getPref().getBoolean(AUTO_TARGETING_PREF, true);
        preferredMeasurementKey = validMeasurementKey(Config.getPref().get(
                MEASUREMENT_TYPE_PREF, TreeOverlay.CROWN_KEY));
        autoTargetingItem = new JCheckBoxMenuItem(
                "Auto-select existing measurement", autoTargetingEnabled);
        autoTargetingItem.setIcon(TREE_MENU_ICON);
        autoTargetingItem.addActionListener(
                e -> setAutoTargetingEnabled(autoTargetingItem.isSelected()));
        autoTargetingItem.setToolTipText(
                "Automatically choose an existing measurement when editing from a tree");
        toolsMenu.add(autoTargetingItem);

        JMenuItem toggleItem = new JMenuItem(new AbstractAction("Toggle tree measurements") {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleOverlay();
            }
        });
        toggleItem.setIcon(TREE_MENU_ICON);
        toggleItem.setToolTipText("Show or hide tree measurement circles");
        toolsMenu.add(toggleItem);

        editShortcut = Shortcut.registerShortcut(
                "plugins/treedimensions/toggle-measurement-editor",
                "Toggle tree measurement editor",
                KeyEvent.VK_UNDEFINED,
                Shortcut.NONE);
        editAction = new AbstractAction("Toggle tree measurement editor", TREE_MENU_ICON) {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (editingMode != null && editingMode.isActive()) {
                    stopMeasurementEdit();
                } else {
                    startMeasurementEdit();
                }
            }
        };
        MainApplication.registerActionShortcut(editAction, editShortcut);
        editShortcut.setTooltip(editAction,
                "Toggle the tree measurement tool; click a tree to edit or drag a circle");
        toolsMenu.add(new JMenuItem(editAction));

        measurementTypeShortcut = Shortcut.registerShortcut(
                "plugins/treedimensions/toggle-measurement-type",
                "Toggle tree measurement type",
                KeyEvent.VK_UNDEFINED,
                Shortcut.NONE);
        measurementTypeAction = new AbstractAction(
                "Toggle tree measurement type", CROWN_MENU_ICON) {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleMeasurementType();
            }
        };
        measurementTypeAction.putValue(
                Action.SMALL_ICON, measurementMenuIcon(preferredMeasurementKey));
        MainApplication.registerActionShortcut(measurementTypeAction, measurementTypeShortcut);
        measurementTypeShortcut.setTooltip(
                measurementTypeAction, "Toggle the measurement type used when adding a value");
        toolsMenu.add(new JMenuItem(measurementTypeAction));
    }

    @Override
    public void mapFrameInitialized(MapFrame oldFrame, MapFrame newFrame) {
        if (oldFrame != null && overlay != null && overlay.mapView == oldFrame.mapView) {
            // JOSM destroys the old frame before notifying map-frame listeners.
            measurementTypeIndicator = null;
            if (editingMode != null) {
                editingMode.disposeMode();
            }
            overlay.dispose();
            if (measurementsDialog != null) {
                measurementsDialog.destroy();
            }
            overlay = null;
            editingMode = null;
            measurementsDialog = null;
            overlayVisible = false;
        }

        if (newFrame != null && overlay == null) {
            overlay = new TreeOverlay(newFrame.mapView);
            overlay.setMeasurementSelection(preferredMeasurementKey);
            overlay.setAutoTargetingEnabled(autoTargetingEnabled);
            measurementsDialog = new TreeMeasurementsDialog(
                    this::toggleOverlay,
                    this::toggleMeasurementEdit,
                    this::selectMeasurement,
                    this::setAutoTargetingEnabled,
                    this::stopMeasurementEdit);
            measurementsDialog.setMeasurementSelection(preferredMeasurementKey);
            measurementsDialog.setAutoTargetingEnabled(autoTargetingEnabled);
            editingMode = new TreeMeasurementMapMode(
                    newFrame, overlay, this::setEditingStatus, this::ensureOverlayVisible);
            newFrame.addToggleDialog(measurementsDialog);
            newFrame.addMapMode(new IconToggleButton(editingMode));
            installMeasurementIndicator(newFrame);
            if (Config.getPref().getBoolean(OVERLAY_VISIBLE_PREF, false)) {
                toggleOverlay();
            }
        }
    }

    private void installMeasurementIndicator(MapFrame mapFrame) {
        if (mapFrame.statusLine == null) {
            return;
        }
        measurementTypeIndicator = new JLabel();
        measurementTypeIndicator.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        measurementTypeIndicator.setVisible(false);
        mapFrame.statusLine.add(measurementTypeIndicator, GBC.std(), 0);
        updateMeasurementIndicator();
        mapFrame.statusLine.revalidate();
        mapFrame.statusLine.repaint();
    }

    private void updateMeasurementIndicator() {
        if (measurementTypeIndicator == null) {
            return;
        }
        boolean crown = TreeOverlay.CROWN_KEY.equals(preferredMeasurementKey);
        String iconName = crown
                ? "tree-broadleaved-BDOT" : "tree-stump";
        String measurementName = crown ? "Crown diameter" : "Trunk circumference";
        measurementTypeIndicator.setIcon(ImageProvider.get(
                "statusline", "treedimensions/" + iconName, ImageSizes.STATUSLINE));
        measurementTypeIndicator.setText(crown ? "Crown" : "Trunk");
        measurementTypeIndicator.setToolTipText("Current value type: " + measurementName);
    }

    private void setEditingStatus(boolean editing) {
        if (measurementTypeIndicator != null) {
            measurementTypeIndicator.setVisible(editing);
        }
        if (measurementsDialog != null) {
            measurementsDialog.setEditing(editing);
        }
    }

    private void toggleOverlay() {
        if (overlay == null) {
            if (measurementsDialog != null) {
                measurementsDialog.setOverlayEnabled(false);
            }
            return;
        }
        if (overlayVisible) {
            stopMeasurementEdit();
            overlay.mapView.removeTemporaryLayer(overlay);
            overlayVisible = false;
            Config.getPref().putBoolean(OVERLAY_VISIBLE_PREF, false);
            if (measurementsDialog != null) {
                measurementsDialog.setOverlayEnabled(false);
            }
            return;
        }

        if (!overlay.mapView.addTemporaryLayer(overlay)) {
            if (measurementsDialog != null) {
                measurementsDialog.setOverlayEnabled(false);
            }
            showError("Could not add the tree measurement overlay to the map.");
            return;
        }
        overlayVisible = true;
        Config.getPref().putBoolean(OVERLAY_VISIBLE_PREF, true);
        if (measurementsDialog != null) {
            measurementsDialog.setOverlayEnabled(true);
        }
        overlay.mapView.repaint();
    }

    private void startMeasurementEdit() {
        if (MainApplication.getMap() == null) {
            showError("Open a map and an editable data layer first.");
            return;
        }
        if (overlay == null || editingMode == null) {
            showError("The tree measurements tool is not available for this map.");
            return;
        }
        if (!ensureOverlayVisible()) {
            return;
        }
        editingMode.activate();
    }

    private boolean ensureOverlayVisible() {
        if (!overlayVisible) {
            toggleOverlay();
        }
        return overlayVisible;
    }

    private void toggleMeasurementEdit() {
        if (editingMode != null && editingMode.isActive()) {
            stopMeasurementEdit();
        } else {
            startMeasurementEdit();
        }
    }

    private void selectMeasurement(String key) {
        preferredMeasurementKey = validMeasurementKey(key);
        Config.getPref().put(MEASUREMENT_TYPE_PREF, preferredMeasurementKey);
        measurementTypeAction.putValue(
                Action.SMALL_ICON, measurementMenuIcon(preferredMeasurementKey));
        if (overlay != null) {
            overlay.setMeasurementSelection(preferredMeasurementKey);
        }
        if (measurementsDialog != null) {
            measurementsDialog.setMeasurementSelection(preferredMeasurementKey);
        }
        updateMeasurementIndicator();
        if (editingMode != null && !editingMode.isActive()) {
            startMeasurementEdit();
        }
    }

    private static String validMeasurementKey(String key) {
        return TreeOverlay.CIRCUMFERENCE_KEY.equals(key)
                ? TreeOverlay.CIRCUMFERENCE_KEY : TreeOverlay.CROWN_KEY;
    }

    private static Icon measurementMenuIcon(String key) {
        return TreeOverlay.CROWN_KEY.equals(key) ? CROWN_MENU_ICON : TRUNK_MENU_ICON;
    }

    private void toggleMeasurementType() {
        selectMeasurement(TreeOverlay.CROWN_KEY.equals(preferredMeasurementKey)
                ? TreeOverlay.CIRCUMFERENCE_KEY : TreeOverlay.CROWN_KEY);
    }

    private void setAutoTargetingEnabled(boolean enabled) {
        autoTargetingEnabled = enabled;
        Config.getPref().putBoolean(AUTO_TARGETING_PREF, enabled);
        autoTargetingItem.setSelected(enabled);
        if (overlay != null) {
            overlay.setAutoTargetingEnabled(enabled);
        }
        if (measurementsDialog != null) {
            measurementsDialog.setAutoTargetingEnabled(enabled);
        }
    }

    private void stopMeasurementEdit() {
        if (editingMode != null) {
            editingMode.exitTool();
        }
    }

    private static void showError(String message) {
        JOptionPane.showMessageDialog(
                MainApplication.getMainFrame(),
                message,
                "Tree measurements",
                JOptionPane.ERROR_MESSAGE);
    }

    @SuppressWarnings("serial")
    private static final class TreeMeasurementMapMode extends MapMode {
        private final MapFrame mapFrame;
        private final TreeOverlay overlay;
        private final java.util.function.Consumer<Boolean> stateListener;
        private final BooleanSupplier ensureOverlayVisible;
        private final java.awt.KeyEventDispatcher escapeDispatcher;
        private MapMode previousMode;
        private boolean active;

        TreeMeasurementMapMode(
                MapFrame mapFrame,
                TreeOverlay overlay,
                java.util.function.Consumer<Boolean> stateListener,
                BooleanSupplier ensureOverlayVisible) {
            super(
                    "Tree measurement editor",
                    "treedimensions/tree-broadleaved",
                    "Click a tree to set a value or drag a measurement circle",
                    java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.CROSSHAIR_CURSOR));
            this.mapFrame = mapFrame;
            this.overlay = overlay;
            this.stateListener = stateListener;
            this.ensureOverlayVisible = ensureOverlayVisible;
            escapeDispatcher = event -> {
                if (active && event.getID() == KeyEvent.KEY_PRESSED
                        && event.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    exitTool();
                    return true;
                }
                return false;
            };
        }

        void activate() {
            if (mapFrame.mapMode == this) {
                return;
            }
            if (MainApplication.getLayerManager().getEditDataSet() == null) {
                showError("Open an editable data layer to edit tree measurements.");
                return;
            }
            previousMode = mapFrame.mapMode;
            mapFrame.selectMapMode(this);
        }

        boolean isActive() {
            return mapFrame.mapMode == this;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (mapFrame.mapMode != this) {
                if (MainApplication.getLayerManager().getEditDataSet() == null) {
                    showError("Open an editable data layer to edit tree measurements.");
                    return;
                }
                if (!ensureOverlayVisible.getAsBoolean()) {
                    return;
                }
            }
            super.actionPerformed(e);
        }

        void exitTool() {
            if (mapFrame.mapMode == this) {
                MapMode restore = previousMode != null && previousMode != this
                        ? previousMode : mapFrame.mapModeSelect;
                mapFrame.selectMapMode(restore);
            } else {
                deactivate();
            }
        }

        void disposeMode() {
            if (active) {
                deactivate();
                Config.getPref().removePreferenceChangeListener(this);
                putValue("active", Boolean.FALSE);
            }
        }

        @Override
        public void enterMode() {
            super.enterMode();
            active = true;
            stateListener.accept(true);
            overlay.setInteractive(true);
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                    .addKeyEventDispatcher(escapeDispatcher);
        }

        @Override
        public void exitMode() {
            deactivate();
            super.exitMode();
        }

        private void deactivate() {
            if (!active) {
                return;
            }
            active = false;
            stateListener.accept(false);
            java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                    .removeKeyEventDispatcher(escapeDispatcher);
            overlay.setInteractive(false);
        }
    }

    private static final class TreeOverlay implements MapViewPaintable {
        private static final double EARTH_RADIUS_METRES = 6_371_008.8;
        private static final double MIN_MEASUREMENT_METRES = 0.01;
        private static final double HIT_TOLERANCE_PIXELS = 8.0;
        private static final double TREE_HIT_TOLERANCE_PIXELS = 20.0;
        private static final double TREE_CENTER_HIT_TOLERANCE_PIXELS = 2.0;
        private static final double MIN_CIRCLE_DIAMETER_PIXELS = 4.0;
        private static final String CROWN_KEY = "diameter_crown";
        private static final String CIRCUMFERENCE_KEY = "circumference";
        private static final List<String> MEASUREMENT_KEYS = List.of(CROWN_KEY, CIRCUMFERENCE_KEY);
        private static final Pattern METRES_SUFFIX =
                Pattern.compile("\\s*(meters|meter|metres|metre|m)\\s*$",
                        Pattern.CASE_INSENSITIVE);

        private final MapView mapView;
        private final MouseAdapter mouseHandler;
        private final Map<Node, Map<String, CachedCircle>> geometryCache = new WeakHashMap<>();
        private Node editingNode;
        private String editingKey;
        private String preferredMeasurementKey = CROWN_KEY;
        private boolean autoTargetingEnabled = true;
        private double editingPreview;
        private Node draggingNode;
        private String draggingKey;
        private double draggingPreview;
        private Point dragStartPoint;
        private boolean draggingStarted;
        private Point editStartPoint;
        private boolean editGestureActive;
        private boolean editDragStarted;
        private Point lastMousePosition;
        private boolean interactive;

        TreeOverlay(MapView mapView) {
            this.mapView = mapView;
            mouseHandler = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    lastMousePosition = e.getPoint();
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }

                    if (editingNode != null) {
                        updateEditPreview(e.getPoint());
                        finishEdit();
                        e.consume();
                        return;
                    }

                    Node nearbyTree = findClosestTree(e.getPoint());
                    boolean treeCenterClick = nearbyTree != null
                            && mapView.getPoint(nearbyTree).distance(e.getPoint())
                                    <= TREE_CENTER_HIT_TOLERANCE_PIXELS;
                    MeasurementHit hit = treeCenterClick ? null : findCircleHit(e.getPoint());
                    boolean clickTreeCenter = nearbyTree != null
                            && (treeCenterClick || hit == null);
                    if (clickTreeCenter) {
                        setEditingTarget(nearbyTree, e.getPoint());
                        updateEditPreview(e.getPoint());
                        editStartPoint = e.getPoint();
                        editGestureActive = true;
                        editDragStarted = false;
                        e.consume();
                        return;
                    }

                    if (hit != null) {
                        draggingNode = hit.node;
                        draggingKey = hit.key;
                        draggingPreview = hit.value;
                        dragStartPoint = e.getPoint();
                        draggingStarted = false;
                        e.consume();
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    lastMousePosition = e.getPoint();
                    if (draggingNode != null) {
                        if (dragStartPoint.distance(e.getPoint()) >= 2.0) {
                            if (!draggingStarted) {
                                clearEdit();
                            }
                            draggingStarted = true;
                        }
                        updateDraggingPreview(e.getPoint());
                        e.consume();
                    } else if (editGestureActive) {
                        if (editStartPoint.distance(e.getPoint()) >= 2.0) {
                            editDragStarted = true;
                        }
                        updateEditPreview(e.getPoint());
                        e.consume();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (draggingNode != null) {
                        updateDraggingPreview(e.getPoint());
                        finishDrag();
                        e.consume();
                    } else if (editGestureActive) {
                        if (editDragStarted) {
                            updateEditPreview(e.getPoint());
                            finishEdit();
                        }
                        editGestureActive = false;
                        editDragStarted = false;
                        editStartPoint = null;
                        e.consume();
                    }
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    lastMousePosition = e.getPoint();
                    if (editingNode != null && draggingNode == null && !editGestureActive) {
                        updateEditPreview(e.getPoint());
                    }
                }
            };
        }

        void setMeasurementSelection(String key) {
            preferredMeasurementKey = Objects.requireNonNull(key, "key");
            if (editingNode != null) {
                Point cursor = currentMousePosition();
                if (cursor == null) {
                    cursor = mapView.getPoint(editingNode);
                }
                editingKey = targetMeasurement(editingNode);
                updateEditPreview(cursor);
            }
            mapView.repaint();
        }

        void setAutoTargetingEnabled(boolean enabled) {
            autoTargetingEnabled = enabled;
            if (editingNode != null) {
                Point cursor = currentMousePosition();
                if (cursor == null) {
                    cursor = mapView.getPoint(editingNode);
                }
                editingKey = targetMeasurement(editingNode);
                updateEditPreview(cursor);
            }
            mapView.repaint();
        }

        void setInteractive(boolean enabled) {
            if (interactive == enabled) {
                return;
            }
            interactive = enabled;
            if (enabled) {
                mapView.addMouseListener(mouseHandler);
                mapView.addMouseMotionListener(mouseHandler);
            } else {
                mapView.removeMouseListener(mouseHandler);
                mapView.removeMouseMotionListener(mouseHandler);
                clearEdit();
                draggingNode = null;
                draggingKey = null;
                draggingPreview = 0;
                dragStartPoint = null;
                draggingStarted = false;
                editStartPoint = null;
                editGestureActive = false;
                editDragStarted = false;
            }
        }

        private Point currentMousePosition() {
            Point current = mapView.getMousePosition();
            if (current != null) {
                lastMousePosition = current;
                return current;
            }
            if (lastMousePosition != null) {
                return lastMousePosition;
            }
            return null;
        }

        private Node findClosestTree(Point cursor) {
            DataSet data = MainApplication.getLayerManager().getEditDataSet();
            if (data == null) {
                return null;
            }
            Node closest = null;
            double bestDistance = TREE_HIT_TOLERANCE_PIXELS;
            for (Node node : data.getNodes()) {
                if (!node.isUsable() || !node.isLatLonKnown() || !isTreeNode(node)) {
                    continue;
                }
                double distance = mapView.getPoint(node).distance(cursor);
                if (distance <= bestDistance) {
                    closest = node;
                    bestDistance = distance;
                }
            }
            return closest;
        }

        private void setEditingTarget(Node node, Point cursor) {
            if (node == editingNode) {
                return;
            }
            editingNode = node;
            editingKey = node == null ? null
                    : targetMeasurement(node);
            editingPreview = 0;
            mapView.repaint();
        }

        private String targetMeasurement(Node node) {
            if (!autoTargetingEnabled) {
                return preferredMeasurementKey;
            }
            boolean hasCrown = parseMetres(node.get(CROWN_KEY)) > 0;
            boolean hasCircumference = parseMetres(node.get(CIRCUMFERENCE_KEY)) > 0;
            if (hasCrown != hasCircumference) {
                return hasCrown ? CIRCUMFERENCE_KEY : CROWN_KEY;
            }
            return preferredMeasurementKey;
        }

        private void updateEditPreview(Point cursor) {
            if (editingNode == null || editingKey == null) {
                return;
            }
            double radius = groundDistance(
                    editingNode.getCoor(), mapView.getLatLon(cursor.x, cursor.y));
            if (!Double.isFinite(radius)) {
                return;
            }
            editingPreview = measurementForRadius(editingKey, radius);
            mapView.repaint();
        }

        private void finishEdit() {
            if (editingNode == null) {
                return;
            }
            Node node = editingNode;
            String key = editingKey;
            double value = editingPreview;
            commitMeasurement(node, key, value);
            clearEdit();
        }

        private void clearEdit() {
            editingNode = null;
            editingKey = null;
            editingPreview = 0;
            editStartPoint = null;
            editGestureActive = false;
            editDragStarted = false;
            mapView.repaint();
        }

        private void updateDraggingPreview(Point cursor) {
            if (draggingNode == null || draggingKey == null) {
                return;
            }
            double radius = groundDistance(
                    draggingNode.getCoor(), mapView.getLatLon(cursor.x, cursor.y));
            if (!Double.isFinite(radius)) {
                return;
            }
            draggingPreview = measurementForRadius(draggingKey, radius);
            mapView.repaint();
        }

        private void finishDrag() {
            Node node = draggingNode;
            String key = draggingKey;
            double value = draggingPreview;
            boolean shouldCommit = draggingStarted;
            draggingNode = null;
            draggingKey = null;
            draggingPreview = 0;
            dragStartPoint = null;
            draggingStarted = false;
            if (shouldCommit) {
                commitMeasurement(node, key, value);
            }
            mapView.repaint();
        }

        private void commitMeasurement(Node node, String key, double value) {
            DataSet data = MainApplication.getLayerManager().getEditDataSet();
            if (data == null || !data.containsNode(node) || node.getDataSet() != data
                    || !node.isUsable() || !isTreeNode(node)) {
                showError("The selected tree is no longer in the active editable data layer.");
                return;
            }

            String newValue = formatMetres(value);
            if (Objects.equals(node.get(key), newValue)) {
                return;
            }

            UndoRedoHandler.getInstance().add(new ChangePropertyCommand(
                    data, List.of(node), Map.of(key, newValue)));
        }

        private MeasurementHit findCircleHit(Point cursor) {
            DataSet data = MainApplication.getLayerManager().getEditDataSet();
            if (data == null) {
                return null;
            }

            MeasurementHit bestHit = null;
            double bestDistance = HIT_TOLERANCE_PIXELS;
            double metresPerPixel = mapView.getDist100Pixel() / 100.0;
            TreeMeasurementSettings.Style style = TreeMeasurementSettings.get();
            if (zoomLevel(mapView, metresPerPixel) < style.minimumZoomLevel()) {
                return null;
            }
            int segments = style.segments();
            for (Node node : data.getNodes()) {
                if (!node.isUsable() || !node.isLatLonKnown() || !isTreeNode(node)) {
                    continue;
                }
                Point center = mapView.getPoint(node);
                Point2D preciseCenter = mapView.getPoint2D(node);
                for (String key : MEASUREMENT_KEYS) {
                    double value = parseMetres(node.get(key));
                    if (value <= 0) {
                        continue;
                    }
                    double radius = circleRadius(key, value);
                    if (!circleMayContainPoint(center, radius, cursor, metresPerPixel)) {
                        continue;
                    }
                    CircleGeometry geometry =
                            circleGeometry(node, key, value, mapView, segments);
                    if (!circleMeetsMinimumSize(geometry)) {
                        continue;
                    }
                    double distance = distanceToCircle(
                            cursor, geometry, preciseCenter);
                    if (distance <= bestDistance) {
                        bestDistance = distance;
                        bestHit = new MeasurementHit(node, key, value);
                    }
                }
            }
            return bestHit;
        }

        @Override
        public void paint(Graphics2D g, MapView mv, Bounds bounds) {
            Graphics2D copy = (Graphics2D) g.create();
            try {
                copy.setRenderingHint(
                        RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                copy.setRenderingHint(
                        RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                copy.setRenderingHint(
                        RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                copy.setRenderingHint(
                        RenderingHints.KEY_TEXT_ANTIALIASING,
                        RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                DataSet data = MainApplication.getLayerManager().getEditDataSet();
                TreeMeasurementSettings.Style style = TreeMeasurementSettings.get();
                double metresPerPixel = mv.getDist100Pixel() / 100.0;
                if (data != null) {
                    if (zoomLevel(mv, metresPerPixel) < style.minimumZoomLevel()) {
                        return;
                    }
                    for (Node node : data.getNodes()) {
                        if (!node.isUsable() || !node.isLatLonKnown() || !isTreeNode(node)) {
                            continue;
                        }
                        boolean showLabels = style.showLabels()
                                && (node.isSelected() || node == editingNode || node == draggingNode);
                        Point center = mv.getPoint(node);
                        Point2D preciseCenter = mv.getPoint2D(node);
                        double crown = displayedValue(node, CROWN_KEY);
                        double circumference = displayedValue(node, CIRCUMFERENCE_KEY);
                        if (crown > 0 && circleMayBeVisible(
                                center, circleRadius(CROWN_KEY, crown), metresPerPixel,
                                mv.getWidth(), mv.getHeight())) {
                            drawCircle(copy, mv, node, preciseCenter, CROWN_KEY, crown,
                                    style.crownColor(),
                                    showLabels ? "Crown diameter: "
                                            + measurementLabelValue(node, CROWN_KEY, crown)
                                            + " m" : null,
                                    0, style);
                        }
                        if (circumference > 0 && circleMayBeVisible(
                                center, circleRadius(CIRCUMFERENCE_KEY, circumference),
                                metresPerPixel, mv.getWidth(), mv.getHeight())) {
                            drawCircle(copy, mv, node, preciseCenter, CIRCUMFERENCE_KEY,
                                    circumference,
                                    style.circumferenceColor(),
                                    showLabels ? "Circumference: "
                                            + measurementLabelValue(
                                                    node, CIRCUMFERENCE_KEY, circumference)
                                            + " m" : null,
                                    1, style);
                        }
                    }
                }
            } finally {
                copy.dispose();
            }
        }

        private double displayedValue(Node node, String key) {
            if (node == editingNode && key.equals(editingKey)) {
                return editingPreview;
            }
            if (node == draggingNode && key.equals(draggingKey)) {
                return draggingPreview;
            }
            return parseMetres(node.get(key));
        }

        private String measurementLabelValue(Node node, String key, double value) {
            if ((node == editingNode && key.equals(editingKey))
                    || (node == draggingNode && key.equals(draggingKey))) {
                return formatMetres(value);
            }
            String storedValue = node.get(key);
            if (storedValue == null) {
                return formatMetres(value);
            }
            return METRES_SUFFIX.matcher(storedValue.trim()).replaceFirst("").trim();
        }

        private void drawCircle(
                Graphics2D g, MapView mv, Node node, Point2D center, String key,
                double value, Color color, String label, int labelIndex,
                TreeMeasurementSettings.Style style) {
            CircleGeometry geometry = circleGeometry(node, key, value, mv, style.segments());
            Rectangle bounds = geometry.bounds();
            if (!circleMeetsMinimumSize(geometry)) {
                return;
            }
            double padding = Math.ceil(style.strokeWidth()) + 1;
            Rectangle2D screenBounds = new Rectangle2D.Double(
                    center.getX() + bounds.x - padding,
                    center.getY() + bounds.y - padding,
                    bounds.width + padding * 2,
                    bounds.height + padding * 2);
            if (!screenBounds.intersects(0, 0, mv.getWidth(), mv.getHeight())) {
                return;
            }

            g.translate(center.getX(), center.getY());
            try {
                if (style.fillAmount() > 0) {
                    int alpha = Math.round(style.fillAmount() * 2.55f);
                    g.setColor(new Color(
                            color.getRed(), color.getGreen(), color.getBlue(), alpha));
                    g.fill(geometry.path());
                }
                g.setColor(color);
                g.setStroke(new BasicStroke(style.strokeWidth()));
                g.draw(geometry.path());
            } finally {
                g.translate(-center.getX(), -center.getY());
            }

            if (label != null) {
                drawValueLabel(g, label, center, bounds, labelIndex, color);
            }
        }

        private static void drawValueLabel(
                Graphics2D g, String text, Point2D center, Rectangle circleBounds,
                int labelIndex, Color outline) {
            java.awt.Font previousFont = g.getFont();
            g.setFont(previousFont.deriveFont(java.awt.Font.BOLD, 12.0f));
            FontMetrics metrics = g.getFontMetrics();
            int width = metrics.stringWidth(text) + 16;
            int height = metrics.getHeight() + 8;
            int x = (int) Math.round(
                    center.getX() + circleBounds.x + (circleBounds.width - width) / 2.0);
            int y = (int) Math.round(labelIndex == 0
                    ? center.getY() + circleBounds.y - height - 5
                    : center.getY() + circleBounds.y + circleBounds.height + 5);
            g.setColor(new Color(20, 24, 28, 225));
            g.fillRoundRect(x, y, width, height, 10, 10);
            g.setColor(outline);
            g.setStroke(new BasicStroke(1.5f));
            g.drawRoundRect(x, y, width, height, 10, 10);
            g.setColor(Color.WHITE);
            g.drawString(text, x + 8, y + 4 + metrics.getAscent());
            g.setFont(previousFont);
        }

        private static double circleRadius(String key, double value) {
            return CIRCUMFERENCE_KEY.equals(key) ? value / (2.0 * Math.PI) : value / 2.0;
        }

        private static boolean circleMeetsMinimumSize(CircleGeometry geometry) {
            Rectangle bounds = geometry.bounds();
            return Math.max(bounds.width, bounds.height) >= MIN_CIRCLE_DIAMETER_PIXELS;
        }

        private static double zoomLevel(MapView mapView, double metresPerPixel) {
            if (!Double.isFinite(metresPerPixel) || metresPerPixel <= 0) {
                return Double.NEGATIVE_INFINITY;
            }
            double latitude = mapView.getLatLon(
                    mapView.getWidth() / 2, mapView.getHeight() / 2).lat();
            double latitudeScale = Math.max(
                    0.01, Math.cos(Math.toRadians(latitude)));
            double metresPerPixelAtZoomZero = 156543.03392 * latitudeScale;
            return Math.log(metresPerPixelAtZoomZero / metresPerPixel) / Math.log(2.0);
        }

        private static boolean circleMayBeVisible(
                Point center, double radiusMetres, double metresPerPixel,
                int viewWidth, int viewHeight) {
            double radiusPixels = conservativeRadiusPixels(radiusMetres, metresPerPixel);
            return center.x + radiusPixels >= 0
                    && center.y + radiusPixels >= 0
                    && center.x - radiusPixels <= viewWidth
                    && center.y - radiusPixels <= viewHeight;
        }

        private static boolean circleMayContainPoint(
                Point center, double radiusMetres, Point cursor, double metresPerPixel) {
            double radiusPixels = conservativeRadiusPixels(radiusMetres, metresPerPixel)
                    + HIT_TOLERANCE_PIXELS;
            return center.distance(cursor) <= radiusPixels;
        }

        private static double conservativeRadiusPixels(
                double radiusMetres, double metresPerPixel) {
            if (!Double.isFinite(metresPerPixel) || metresPerPixel <= 0) {
                return Double.POSITIVE_INFINITY;
            }
            return radiusMetres / metresPerPixel * 3.0 + 2.0;
        }

        void dispose() {
            setInteractive(false);
            clearEdit();
            draggingNode = null;
            draggingKey = null;
            dragStartPoint = null;
            draggingStarted = false;
        }

        private static boolean isTreeNode(Node node) {
            return node.hasTag("natural", "tree")
                    || node.hasTag("natural", "tree_row");
        }

        private static double parseMetres(String raw) {
            if (raw == null) {
                return 0;
            }

            String value = METRES_SUFFIX.matcher(raw.trim().toLowerCase(Locale.ROOT))
                    .replaceFirst("");
            try {
                double metres = Double.parseDouble(value);
                return Double.isFinite(metres) && metres > 0 ? metres : 0;
            } catch (NumberFormatException ex) {
                return 0;
            }
        }

        private static String formatMetres(double metres) {
            int precision = TreeMeasurementSettings.get().precision();
            BigDecimal rounded = BigDecimal.valueOf(Math.max(MIN_MEASUREMENT_METRES, metres))
                    .setScale(precision, RoundingMode.HALF_UP);
            if (rounded.signum() == 0) {
                rounded = BigDecimal.ONE.movePointLeft(precision);
            }
            return rounded.toPlainString();
        }

        private static double measurementForRadius(String key, double radiusMetres) {
            double value = CIRCUMFERENCE_KEY.equals(key)
                    ? radiusMetres * 2.0 * Math.PI
                    : radiusMetres * 2.0;
            return Math.max(MIN_MEASUREMENT_METRES, value);
        }

        private CircleGeometry circleGeometry(
                Node node, String key, double value, MapView mv, int segments) {
            double scale = mv.getScale();
            LatLon center = node.getCoor();
            Object projection = mv.getProjection();
            Map<String, CachedCircle> nodeCache =
                    geometryCache.computeIfAbsent(node, ignored -> new HashMap<>());
            CachedCircle cached = nodeCache.get(key);
            if (cached != null && cached.matches(
                    value, segments, scale, center.lat(), center.lon(), projection)) {
                return cached.geometry();
            }

            double radius = CIRCUMFERENCE_KEY.equals(key)
                    ? value / (2.0 * Math.PI)
                    : value / 2.0;
            double lat1 = Math.toRadians(center.lat());
            double lon1 = Math.toRadians(center.lon());
            double angularDistance = radius / EARTH_RADIUS_METRES;
            Point2D centerPoint = mv.getPoint2D(node);
            double[] xOffsets = new double[segments + 1];
            double[] yOffsets = new double[segments + 1];
            Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO, segments + 1);

            for (int i = 0; i <= segments; i++) {
                double bearing = 2.0 * Math.PI * i / segments;
                double lat2 = Math.asin(
                        Math.sin(lat1) * Math.cos(angularDistance)
                      + Math.cos(lat1) * Math.sin(angularDistance) * Math.cos(bearing));
                double lon2 = lon1 + Math.atan2(
                        Math.sin(bearing) * Math.sin(angularDistance) * Math.cos(lat1),
                        Math.cos(angularDistance) - Math.sin(lat1) * Math.sin(lat2));
                LatLon point = new LatLon(Math.toDegrees(lat2), Math.toDegrees(lon2));
                Point2D projected = mv.getPoint2D(point);
                xOffsets[i] = projected.getX() - centerPoint.getX();
                yOffsets[i] = projected.getY() - centerPoint.getY();
                if (i == 0) {
                    path.moveTo(xOffsets[i], yOffsets[i]);
                } else {
                    path.lineTo(xOffsets[i], yOffsets[i]);
                }
            }
            path.closePath();

            Rectangle bounds = path.getBounds();
            CircleGeometry geometry = new CircleGeometry(
                    path, xOffsets, yOffsets, bounds.x, bounds.y, bounds.width, bounds.height);
            nodeCache.put(key, new CachedCircle(
                    value, segments, scale, center.lat(), center.lon(), projection, geometry));
            return geometry;
        }

        private static double distanceToCircle(
                Point point, CircleGeometry circle, Point2D center) {
            double closest = Double.POSITIVE_INFINITY;
            for (int i = 1; i < circle.xOffsets().length; i++) {
                closest = Math.min(closest, Line2D.ptSegDist(
                        center.getX() + circle.xOffsets()[i - 1],
                        center.getY() + circle.yOffsets()[i - 1],
                        center.getX() + circle.xOffsets()[i],
                        center.getY() + circle.yOffsets()[i],
                        point.x, point.y));
            }
            return closest;
        }

        private static double groundDistance(LatLon first, LatLon second) {
            double lat1 = Math.toRadians(first.lat());
            double lat2 = Math.toRadians(second.lat());
            double deltaLat = lat2 - lat1;
            double deltaLon = Math.toRadians(second.lon() - first.lon());
            double haversine = Math.sin(deltaLat / 2.0) * Math.sin(deltaLat / 2.0)
                    + Math.cos(lat1) * Math.cos(lat2)
                    * Math.sin(deltaLon / 2.0) * Math.sin(deltaLon / 2.0);
            return 2.0 * EARTH_RADIUS_METRES
                    * Math.asin(Math.sqrt(Math.min(1.0, haversine)));
        }

        private record MeasurementHit(Node node, String key, double value) {
        }

        private record CircleGeometry(
                Path2D.Double path,
                double[] xOffsets,
                double[] yOffsets,
                int minX,
                int minY,
                int width,
                int height) {
            Rectangle bounds() {
                return new Rectangle(minX, minY, width, height);
            }
        }

        private record CachedCircle(
                double value,
                int segments,
                double scale,
                double latitude,
                double longitude,
                Object projection,
                CircleGeometry geometry) {
            boolean matches(
                    double requestedValue,
                    int requestedSegments,
                    double requestedScale,
                    double requestedLatitude,
                    double requestedLongitude,
                    Object requestedProjection) {
                return value == requestedValue
                        && segments == requestedSegments
                        && scale == requestedScale
                        && latitude == requestedLatitude
                        && longitude == requestedLongitude
                        && projection == requestedProjection;
            }
        }
    }
}
