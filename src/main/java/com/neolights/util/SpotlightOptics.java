package com.neolights.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Common full beam angle used by the renderer and the world light projection. */
public final class SpotlightOptics {
    public static final int MIN_ANGLE = 6;
    public static final int MAX_ANGLE = 50;
    public static final int DEFAULT_ANGLE = 13;
    public static final float MOUNT_PIVOT_INSET = 0.06F;
    public static final float STANDALONE_LENS_Y = 0.19F;
    public static final float GIMBAL_LENS_Y = 0.265F;
    public static final float STANDALONE_LENS_RADIUS = 0.16F;
    public static final float GIMBAL_LENS_RADIUS = 0.15F;

    private SpotlightOptics() {
    }

    public static int clampAngle(int degrees) {
        return Math.clamp(degrees, MIN_ANGLE, MAX_ANGLE);
    }

    public static Vec3 lensPosition(BlockPos fixture, Direction facing, Vec3 aim, boolean gimbal) {
        Vec3 pivot = Vec3.atCenterOf(fixture);
        if (gimbal) {
            pivot = pivot.relative(facing, -MOUNT_PIVOT_INSET);
        }
        return pivot.add(aim.scale(gimbal ? GIMBAL_LENS_Y : STANDALONE_LENS_Y));
    }

    public static double slope(int degrees) {
        return Math.tan(Math.toRadians(clampAngle(degrees) * 0.5D));
    }
}
