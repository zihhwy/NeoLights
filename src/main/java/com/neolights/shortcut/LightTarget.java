package com.neolights.shortcut;

import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.data.FixtureCategory;

/**
 * Target selector for lighting action cards (circuits, individual groups 1-4, odd/even, or all fixtures).
 */
public enum LightTarget {
    ALL("全部灯具"),
    MAIN_CIRCUIT("主照明回路"),
    SPOT_CIRCUIT("聚光射灯回路"),
    AISLE_CIRCUIT("过道地脚回路"),
    GROUP_1("第 1 编组"),
    GROUP_2("第 2 编组"),
    GROUP_3("第 3 编组"),
    GROUP_4("第 4 编组"),
    ODD_GROUPS("奇数编组 1/3"),
    EVEN_GROUPS("偶数编组 2/4");

    private final String label;

    LightTarget(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public LightTarget next() {
        LightTarget[] v = values();
        return v[(this.ordinal() + 1) % v.length];
    }

    public boolean matches(LightFixtureBlockEntity fbe) {
        if (fbe == null || !fbe.hasFixture()) return false;
        FixtureCategory cat = fbe.getKind().category();
        int g = Math.floorMod(fbe.getGroupId(), 4);
        return switch (this) {
            case ALL -> true;
            case MAIN_CIRCUIT -> cat == FixtureCategory.MAIN_LIGHT;
            case SPOT_CIRCUIT -> cat == FixtureCategory.SPOTLIGHT;
            case AISLE_CIRCUIT -> cat == FixtureCategory.AMBIENT_AISLE;
            case GROUP_1 -> g == 0;
            case GROUP_2 -> g == 1;
            case GROUP_3 -> g == 2;
            case GROUP_4 -> g == 3;
            case ODD_GROUPS -> (g == 0 || g == 2);
            case EVEN_GROUPS -> (g == 1 || g == 3);
        };
    }

    public static LightTarget fromName(String name) {
        if (name != null) {
            for (LightTarget t : values()) {
                if (t.name().equalsIgnoreCase(name)) return t;
            }
        }
        return ALL;
    }
}
