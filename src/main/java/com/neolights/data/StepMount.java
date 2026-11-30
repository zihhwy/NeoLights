package com.neolights.data;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;

/**
 * Mounting surface adaptation for Aisle Step Lights placed over bottom slabs or stair treads.
 */
public enum StepMount implements StringRepresentable {
    NORMAL("normal"),
    SLAB_DROP("slab_drop"),
    STAIR_NORTH("stair_north"),
    STAIR_SOUTH("stair_south"),
    STAIR_EAST("stair_east"),
    STAIR_WEST("stair_west");

    private final String serialized;

    StepMount(String serialized) {
        this.serialized = serialized;
    }

    @Override
    public String getSerializedName() {
        return serialized;
    }

    public static StepMount fromStairFacing(Direction stairFacing) {
        return switch (stairFacing) {
            case NORTH -> STAIR_NORTH;
            case SOUTH -> STAIR_SOUTH;
            case EAST -> STAIR_EAST;
            case WEST -> STAIR_WEST;
            default -> NORMAL;
        };
    }
}
