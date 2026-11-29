package com.neolights.data;

/**
 * Color temperature / stage tint presets for volumetric spotlight beams & emissive lenses.
 */
public enum BeamColor {
    COOL_WHITE("冷白日光", 0xFFEAF6FF),
    WARM_GOLD("暖金剧场", 0xFFFFDDA0),
    ICE_CYAN("极光冰蓝", 0xFF6CE4FF),
    STAGE_AMBER("琥珀追光", 0xFFFFAA48),
    NEON_VIOLET("幻彩星紫", 0xFFD488FF);

    private final String label;
    private final int argb;

    BeamColor(String label, int argb) {
        this.label = label;
        this.argb = argb;
    }

    public String label() {
        return label;
    }

    public int argb() {
        return argb;
    }

    public BeamColor next() {
        BeamColor[] vals = values();
        return vals[(this.ordinal() + 1) % vals.length];
    }

    public static BeamColor fromName(String name) {
        if (name != null) {
            for (BeamColor c : values()) {
                if (c.name().equalsIgnoreCase(name)) {
                    return c;
                }
            }
        }
        return COOL_WHITE;
    }
}
