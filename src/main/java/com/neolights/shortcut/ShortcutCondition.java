package com.neolights.shortcut;

/**
 * Boolean world & controller conditions for IF_START action cards.
 */
public enum ShortcutCondition {
    REDSTONE_POWERED("总控有红石信号"),
    IS_NIGHT("当前为夜晚"),
    IS_RAINING("当前为雨雪天气"),
    MAIN_LIGHT_ON("主照明已开启"),
    SPOT_LIGHT_ON("聚光射灯已开启"),
    PLAYER_NEARBY("16格内有玩家");

    private final String label;

    ShortcutCondition(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public ShortcutCondition next() {
        ShortcutCondition[] v = values();
        return v[(this.ordinal() + 1) % v.length];
    }

    public static ShortcutCondition fromName(String name) {
        if (name != null) {
            for (ShortcutCondition c : values()) {
                if (c.name().equalsIgnoreCase(name)) return c;
            }
        }
        return IS_NIGHT;
    }
}
