package org.openstreetmap.josm.plugins.treedimensions;

import java.awt.Color;
import java.util.Objects;

import org.openstreetmap.josm.spi.preferences.Config;
import org.openstreetmap.josm.tools.Logging;

final class TreeMeasurementSettings {
    private static final String PREFIX = "treedimensions.style.";
    private static final Color DEFAULT_CROWN_COLOR = new Color(92, 192, 31);
    private static final Color DEFAULT_CIRCUMFERENCE_COLOR = new Color(71, 42, 0);
    private static final int DEFAULT_FILL_AMOUNT = 0;
    private static final double DEFAULT_STROKE_WIDTH = 1.5;
    private static final int DEFAULT_SEGMENTS = 64;
    private static final int DEFAULT_PRECISION = 2;
    private static final int MIN_ZOOM_LEVEL = 10;
    private static final int MAX_ZOOM_LEVEL = 22;
    private static final int DEFAULT_MIN_ZOOM_LEVEL = 16;

    record Style(
            Color crownColor,
            Color circumferenceColor,
            int fillAmount,
            float strokeWidth,
            int segments,
            int precision,
            int minimumZoomLevel,
            boolean showLabels) {
    }

    private static volatile Style style = load();

    private TreeMeasurementSettings() {
    }

    static Style get() {
        return style;
    }

    static void setCrownColor(Color color) {
        Objects.requireNonNull(color, "color");
        Config.getPref().putInt(PREFIX + "crown-color", color.getRGB() & 0xFFFFFF);
        update(color, null, null, null, null, null, null, null);
    }

    static void setCircumferenceColor(Color color) {
        Objects.requireNonNull(color, "color");
        Config.getPref().putInt(PREFIX + "circumference-color", color.getRGB() & 0xFFFFFF);
        update(null, color, null, null, null, null, null, null);
    }

    static void setFillAmount(int amount) {
        int value = Math.max(0, Math.min(100, amount));
        Config.getPref().putInt(PREFIX + "fill-amount", value);
        update(null, null, value, null, null, null, null, null);
    }

    static void setStrokeWidth(float width) {
        float value = Float.isFinite(width)
                ? Math.max(1.0f, Math.min(5.0f, width))
                : (float) DEFAULT_STROKE_WIDTH;
        Config.getPref().putDouble(PREFIX + "stroke-width", value);
        update(null, null, null, value, null, null, null, null);
    }

    static void setSegments(int segments) {
        int value = Math.max(6, Math.min(96, segments));
        Config.getPref().putInt(PREFIX + "segments", value);
        update(null, null, null, null, value, null, null, null);
    }

    static void setPrecision(int precision) {
        int value = Math.max(0, Math.min(2, precision));
        Config.getPref().putInt(PREFIX + "precision", value);
        update(null, null, null, null, null, value, null, null);
    }

    static void setMinimumZoomLevel(int zoomLevel) {
        int value = Math.max(MIN_ZOOM_LEVEL, Math.min(MAX_ZOOM_LEVEL, zoomLevel));
        Config.getPref().putInt(PREFIX + "minimum-zoom-level", value);
        update(null, null, null, null, null, null, value, null);
    }

    static void setShowLabels(boolean showLabels) {
        Config.getPref().putBoolean(PREFIX + "show-labels", showLabels);
        update(null, null, null, null, null, null, null, showLabels);
    }

    static void reset() {
        Config.getPref().putInt(PREFIX + "crown-color", DEFAULT_CROWN_COLOR.getRGB() & 0xFFFFFF);
        Config.getPref().putInt(
                PREFIX + "circumference-color", DEFAULT_CIRCUMFERENCE_COLOR.getRGB() & 0xFFFFFF);
        Config.getPref().putInt(PREFIX + "fill-amount", DEFAULT_FILL_AMOUNT);
        Config.getPref().putDouble(PREFIX + "stroke-width", DEFAULT_STROKE_WIDTH);
        Config.getPref().putInt(PREFIX + "segments", DEFAULT_SEGMENTS);
        Config.getPref().putInt(PREFIX + "precision", DEFAULT_PRECISION);
        Config.getPref().putInt(PREFIX + "minimum-zoom-level", DEFAULT_MIN_ZOOM_LEVEL);
        Config.getPref().putBoolean(PREFIX + "show-labels", true);
        style = defaults();
        repaintMap();
    }

    private static Style load() {
        Color crownColor = color("crown-color", DEFAULT_CROWN_COLOR);
        Color circumferenceColor = color("circumference-color", DEFAULT_CIRCUMFERENCE_COLOR);
        int fillAmount = loadFillAmount();
        double width = Config.getPref().getDouble(PREFIX + "stroke-width", DEFAULT_STROKE_WIDTH);
        int segments = Config.getPref().getInt(PREFIX + "segments", DEFAULT_SEGMENTS);
        if (segments < 6 || segments > 96) {
            Logging.warn("Ignoring invalid tree measurement circle detail preference.");
            segments = DEFAULT_SEGMENTS;
        }
        int precision = Config.getPref().getInt(PREFIX + "precision", DEFAULT_PRECISION);
        if (precision < 0 || precision > 2) {
            Logging.warn("Ignoring invalid tree measurement precision preference.");
            precision = DEFAULT_PRECISION;
        }
        int minimumZoomLevel = Config.getPref().getInt(
                PREFIX + "minimum-zoom-level", DEFAULT_MIN_ZOOM_LEVEL);
        if (minimumZoomLevel < MIN_ZOOM_LEVEL || minimumZoomLevel > MAX_ZOOM_LEVEL) {
            Logging.warn("Ignoring invalid tree measurement minimum zoom level preference.");
            minimumZoomLevel = DEFAULT_MIN_ZOOM_LEVEL;
        }
        return new Style(
                crownColor,
                circumferenceColor,
                fillAmount,
                (float) Math.max(1.0, Math.min(5.0, Double.isFinite(width)
                        ? width : DEFAULT_STROKE_WIDTH)),
                segments,
                precision,
                minimumZoomLevel,
                Config.getPref().getBoolean(PREFIX + "show-labels", true));
    }

    private static int loadFillAmount() {
        String stored = Config.getPref().get(PREFIX + "fill-amount", null);
        if (stored != null) {
            try {
                return Math.max(0, Math.min(100, Integer.parseInt(stored)));
            } catch (NumberFormatException ex) {
                Logging.warn("Ignoring invalid tree measurement fill amount preference.");
                return DEFAULT_FILL_AMOUNT;
            }
        }

        String oldMode = Config.getPref().get(PREFIX + "fill-mode", "OUTLINE");
        return switch (oldMode) {
            case "OUTLINE" -> 0;
            case "PARTIAL" -> Math.max(0, Math.min(90,
                    Config.getPref().getInt(PREFIX + "fill-opacity", 35)));
            case "FULL" -> 100;
            default -> {
                Logging.warn("Ignoring invalid tree measurement fill mode preference.");
                yield DEFAULT_FILL_AMOUNT;
            }
        };
    }

    private static Color color(String key, Color fallback) {
        return new Color(Config.getPref().getInt(PREFIX + key, fallback.getRGB() & 0xFFFFFF));
    }

    private static synchronized void update(
            Color crownColor,
            Color circumferenceColor,
            Integer fillAmount,
            Float strokeWidth,
            Integer segments,
            Integer precision,
            Integer minimumZoomLevel,
            Boolean showLabels) {
        Style current = style;
        style = new Style(
                crownColor == null ? current.crownColor() : crownColor,
                circumferenceColor == null
                        ? current.circumferenceColor() : circumferenceColor,
                fillAmount == null ? current.fillAmount() : fillAmount,
                strokeWidth == null ? current.strokeWidth() : strokeWidth,
                segments == null ? current.segments() : segments,
                precision == null ? current.precision() : precision,
                minimumZoomLevel == null
                        ? current.minimumZoomLevel() : minimumZoomLevel,
                showLabels == null ? current.showLabels() : showLabels);
        repaintMap();
    }

    private static void repaintMap() {
        if (org.openstreetmap.josm.gui.MainApplication.getMap() != null) {
            org.openstreetmap.josm.gui.MainApplication.getMap().mapView.repaint();
        }
    }

    private static Style defaults() {
        return new Style(
                DEFAULT_CROWN_COLOR,
                DEFAULT_CIRCUMFERENCE_COLOR,
                DEFAULT_FILL_AMOUNT,
                (float) DEFAULT_STROKE_WIDTH,
                DEFAULT_SEGMENTS,
                DEFAULT_PRECISION,
                DEFAULT_MIN_ZOOM_LEVEL,
                true);
    }
}
