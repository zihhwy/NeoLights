package com.neolights.data;

/**
 * Defines the 5 architectural luminaire styles and their optical spread / range characteristics.
 */
public enum FixtureKind {
    PANEL_LIGHT("平板吸顶主灯", FixtureCategory.MAIN_LIGHT, 15, 28, 44, true),
    HIGHBAY_LIGHT("工业高天棚吊灯", FixtureCategory.MAIN_LIGHT, 15, 34, 48, true),
    SPOTLIGHT("远距聚光射灯", FixtureCategory.SPOTLIGHT, 15, 40, 56, true),
    LINEAR_TUBE("线性洗墙长条灯", FixtureCategory.MAIN_LIGHT, 15, 18, 32, true),
    AISLE_STEP_LIGHT("过道地脚氛围灯", FixtureCategory.AMBIENT_AISLE, 5, 2, 12, false);

    private final String displayName;
    private final FixtureCategory category;
    private final int defaultBrightness;
    private final int defaultRange;
    private final int maxRange;
    private final boolean ceilingDefault;

    FixtureKind(String displayName, FixtureCategory category,
                int defaultBrightness, int defaultRange, int maxRange, boolean ceilingDefault) {
        this.displayName = displayName;
        this.category = category;
        this.defaultBrightness = defaultBrightness;
        this.defaultRange = defaultRange;
        this.maxRange = maxRange;
        this.ceilingDefault = ceilingDefault;
    }

    public String displayName() {
        return displayName;
    }

    public FixtureCategory category() {
        return category;
    }

    public int defaultBrightness() {
        return defaultBrightness;
    }

    public int defaultRange() {
        return defaultRange;
    }

    public int maxRange() {
        return maxRange;
    }

    public boolean ceilingDefault() {
        return ceilingDefault;
    }
}
