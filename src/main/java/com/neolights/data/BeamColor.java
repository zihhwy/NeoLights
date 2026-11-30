package com.neolights.data;

import net.minecraft.util.Mth;

/**
 * 8 Stage & Architectural Color Presets for spotlights, emissive lenses, and lighting programs.
 */
public enum BeamColor {
    COOL_WHITE("冷白日光", 0xFFEAF6FF),
    WARM_GOLD("暖金剧场", 0xFFFFDDA0),
    ICE_CYAN("极光冰蓝", 0xFF5CE1FF),
    STAGE_AMBER("琥珀追光", 0xFFFF9F38),
    NEON_VIOLET("幻彩星紫", 0xFFCE7BFF),
    CRIMSON_RED("烈焰绯红", 0xFFFF5268),
    EMERALD_MINT("翡翠流光", 0xFF42F59B),
    SAKURA_PINK("霓虹樱粉", 0xFFFF7AD9);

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

    public static int lerpArgb(BeamColor from, BeamColor to, float t) {
        int c0 = (from == null ? COOL_WHITE : from).argb;
        int c1 = (to == null ? COOL_WHITE : to).argb;
        float k = Mth.clamp(t, 0.0F, 1.0F);
        int r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int r = Math.round(Mth.lerp(k, r0, r1));
        int g = Math.round(Mth.lerp(k, g0, g1));
        int b = Math.round(Mth.lerp(k, b0, b1));
        return (0xFF << 24) | (r << 16) | (g << 8) | b;
    }
}
