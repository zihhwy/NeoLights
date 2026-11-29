package com.neolights.data;

/**
 * Logical circuit group controlled independently on the Wall Master Lighting Controller.
 */
public enum FixtureCategory {
    MAIN_LIGHT("主照明回路"),
    SPOTLIGHT("聚光射灯回路"),
    AMBIENT_AISLE("氛围地脚回路");

    private final String label;

    FixtureCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
