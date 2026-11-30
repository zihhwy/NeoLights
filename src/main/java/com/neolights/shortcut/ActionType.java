package com.neolights.shortcut;

/**
 * Action card types modeled after Apple Shortcuts categories & accent colors.
 */
public enum ActionType {
    SET_POWER("开关灯具", "💡", 0xFF0EA5E9),
    SET_BRIGHTNESS("调节亮度", "☀", 0xFFF59E0B),
    SET_COLOR("变换光色", "🎨", 0xFFA855F7),
    SET_GIMBAL("旋转云台", "🎯", 0xFF10B981),
    APPLY_SCENE("应用场景", "🏛", 0xFF3B82F6),
    WAIT("等待延时", "⏱", 0xFF64748B),
    REPEAT_START("重复循环", "🔁", 0xFF6366F1),
    REPEAT_END("结束重复", "🔚", 0xFF6366F1),
    IF_START("如果条件", "🔀", 0xFFEC4899),
    IF_ELSE("否则", "↪", 0xFFEC4899),
    IF_END("结束如果", "🔚", 0xFFEC4899);

    private final String label;
    private final String icon;
    private final int badgeColor;

    ActionType(String label, String icon, int badgeColor) {
        this.label = label;
        this.icon = icon;
        this.badgeColor = badgeColor;
    }

    public String label() {
        return label;
    }

    public String icon() {
        return icon;
    }

    public int badgeColor() {
        return badgeColor;
    }

    public boolean isBlockOpener() {
        return this == REPEAT_START || this == IF_START;
    }

    public boolean isBlockCloser() {
        return this == REPEAT_END || this == IF_END;
    }

    public static ActionType fromName(String name) {
        if (name != null) {
            for (ActionType t : values()) {
                if (t.name().equalsIgnoreCase(name)) return t;
            }
        }
        return WAIT;
    }
}
