package com.neolights.shortcut;

/**
 * Event trigger that starts a LightingShortcut automatically or manually.
 */
public enum ShortcutTrigger {
    MANUAL("手动点击运行"),
    REDSTONE_RISING("红石激活时"),
    REDSTONE_HIGH("红石持续通电"),
    NIGHT_FALL("夜晚降临时"),
    DAWN_BREAK("清晨天亮时"),
    ALWAYS_LOOP("通电持续循环");

    private final String label;

    ShortcutTrigger(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public ShortcutTrigger next() {
        ShortcutTrigger[] v = values();
        return v[(this.ordinal() + 1) % v.length];
    }

    public static ShortcutTrigger fromName(String name) {
        if (name != null) {
            for (ShortcutTrigger t : values()) {
                if (t.name().equalsIgnoreCase(name)) return t;
            }
        }
        return MANUAL;
    }
}
