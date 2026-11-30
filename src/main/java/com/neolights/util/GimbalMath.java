package com.neolights.util;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Shared 3D orthonormal frame math for gimbal-mounted directional luminaires.
 * Supports arbitrary horizontal yaw (-80..+80) and vertical pitch (-80..+80) on walls, ceilings, and floors.
 */
public final class GimbalMath {
    private GimbalMath() {
    }

    public static Vec3 forwardBasis(Direction mountFacing) {
        return new Vec3(mountFacing.getStepX(), mountFacing.getStepY(), mountFacing.getStepZ());
    }

    public static Vec3 upBasis(Direction mountFacing) {
        return switch (mountFacing) {
            case DOWN -> new Vec3(0, 0, -1); // North
            case UP -> new Vec3(0, 0, 1);    // South
            default -> new Vec3(0, 1, 0);    // World Up for all 4 walls
        };
    }

    public static Vec3 rightBasis(Direction mountFacing) {
        return switch (mountFacing) {
            case DOWN, UP -> new Vec3(1, 0, 0); // East
            default -> {
                Vec3 f = forwardBasis(mountFacing);
                Vec3 u = new Vec3(0, 1, 0);
                yield f.cross(u).normalize();
            }
        };
    }

    /**
     * Computes unit 3D emission vector from mount surface normal + (yawDeg, pitchDeg).
     * On walls: pitchDeg < 0 tilts downward toward the floor (matching Figure 3!).
     */
    public static Vec3 computeAimVector(Direction mountFacing, float yawDeg, float pitchDeg) {
        float yRad = Mth.clamp(yawDeg, -82.0F, 82.0F) * Mth.DEG_TO_RAD;
        float pRad = Mth.clamp(pitchDeg, -82.0F, 82.0F) * Mth.DEG_TO_RAD;

        double cosP = Math.cos(pRad);
        double sinP = Math.sin(pRad);
        double cosY = Math.cos(yRad);
        double sinY = Math.sin(yRad);

        Vec3 f = forwardBasis(mountFacing);
        Vec3 r = rightBasis(mountFacing);
        Vec3 u = upBasis(mountFacing);

        Vec3 combined = f.scale(cosP * cosY)
                .add(r.scale(cosP * sinY))
                .add(u.scale(sinP));
        double len = combined.length();
        return len < 1.0e-5D ? f : combined.scale(1.0D / len);
    }

    /**
     * Inverse kinematics: computes [yawDeg, pitchDeg] so the gimbal aims directly from lampOrigin to targetPoint.
     */
    public static float[] computeAnglesToTarget(Direction mountFacing, Vec3 lampOrigin, Vec3 targetPoint) {
        Vec3 diff = targetPoint.subtract(lampOrigin);
        if (diff.lengthSqr() < 0.04D) {
            return new float[]{0.0F, 0.0F};
        }
        Vec3 v = diff.normalize();
        Vec3 f = forwardBasis(mountFacing);
        Vec3 r = rightBasis(mountFacing);
        Vec3 u = upBasis(mountFacing);

        double vf = v.dot(f);
        double vr = v.dot(r);
        double vu = Mth.clamp(v.dot(u), -0.985D, 0.985D);

        float pitchDeg = (float) (Math.asin(vu) * Mth.RAD_TO_DEG);
        float yawDeg = (float) (Math.atan2(vr, Math.max(0.14D, vf)) * Mth.RAD_TO_DEG);
        return new float[]{
                Math.round(Mth.clamp(yawDeg, -80.0F, 80.0F)),
                Math.round(Mth.clamp(pitchDeg, -80.0F, 80.0F))
        };
    }
}
