package com.neolights.data;

/**
 * Defines how the 4 fixture groups (G1..G4) coordinate during a multi-step lighting program.
 */
public enum LinkageMode {
    SYNC_ALL("同步齐变"),
    WAVE_CHASE("四组流光"),
    ODD_EVEN_ALT("奇偶交替"),
    MIRROR_SYMMETRY("镜像开合");

    private final String label;

    LinkageMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public LinkageMode next() {
        LinkageMode[] vals = values();
        return vals[(this.ordinal() + 1) % vals.length];
    }

    public static LinkageMode fromName(String name) {
        if (name != null) {
            for (LinkageMode m : values()) {
                if (m.name().equalsIgnoreCase(name)) {
                    return m;
                }
            }
        }
        return WAVE_CHASE;
    }
}
