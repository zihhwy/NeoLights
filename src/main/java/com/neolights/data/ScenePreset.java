package com.neolights.data;

/**
 * One-click lighting scene presets on the Wall Master Controller.
 */
public enum ScenePreset {
    ALL_BRIGHT("全场全亮"),
    CINEMA_DIM("观影暗场"),
    STAGE_SPOT("舞台射灯"),
    ALL_OFF("全场总关");

    private final String label;

    ScenePreset(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static ScenePreset fromOrdinal(int idx) {
        ScenePreset[] vals = values();
        if (idx >= 0 && idx < vals.length) {
            return vals[idx];
        }
        return ALL_BRIGHT;
    }
}
