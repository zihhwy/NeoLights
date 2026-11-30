package com.neolights.server;

import com.neolights.data.FixtureKind;
import com.neolights.registry.ModRegistries;
import com.neolights.util.SpotlightOptics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Forward-Only Surface-Impact & Cut-Off Light Projection Engine.
 * - Zero mounting-surface glow ("灯下黑 / 见光不见灯"): luminaires emit NO light onto their own mounting wall/ceiling.
 * - Supports arbitrary 3D gimbal aim vectors (yaw + pitch) as well as 6-way surface mounts.
 * - Raycasts strictly along the forward cone and illuminates ONLY target surfaces struck by the light beam
 *   (plus deep hall air fill strictly >= 16 blocks away from the mounting plane so 0 light bounces back to the ceiling).
 */
public final class LightFieldEngine {
    private LightFieldEngine() {
    }

    public static Map<BlockPos, Integer> computeLightField(ServerLevel level, BlockPos fixturePos,
                                                            Direction mountFace, Vec3 aimDir, FixtureKind kind,
                                                            int brightness, int rangeBlocks, int beamAngle,
                                                            boolean gimbal) {
        int clampedLight = Mth.clamp(brightness, 1, 15);
        int clampedRange = Mth.clamp(rangeBlocks, 1, kind.maxRange());

        Vec3 unitAim = aimDir.lengthSqr() < 1.0e-4D
                ? new Vec3(mountFace.getStepX(), mountFace.getStepY(), mountFace.getStepZ())
                : aimDir.normalize();

        Map<BlockPos, Double> candidates = computeCandidatePositions(
                level, fixturePos, mountFace, unitAim, kind, clampedRange, beamAngle, gimbal);
        Map<BlockPos, Integer> levels = new LinkedHashMap<>();
        Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();
        candidates.forEach((candidate, weight) -> {
            if (!candidate.equals(fixturePos) && level.isLoaded(candidate)) {
                BlockState existing = level.getBlockState(candidate);
                if (existing.isAir() || existing.is(nodeBlock)) {
                    levels.put(candidate, Math.max(1, (int) Math.round(clampedLight * weight)));
                }
            }
        });
        return levels;
    }

    private static Map<BlockPos, Double> computeCandidatePositions(ServerLevel level, BlockPos origin,
                                                                   Direction mountFace, Vec3 aimDir,
                                                                   FixtureKind kind, int range, int beamAngle,
                                                                   boolean gimbal) {
        Map<BlockPos, Double> result = new LinkedHashMap<>();
        Vec3 mountNormal = new Vec3(mountFace.getStepX(), mountFace.getStepY(), mountFace.getStepZ());
        Vec3 start = Vec3.atCenterOf(origin).add(mountNormal.scale(0.38D));

        // Build orthonormal basis (uAxis, vAxis) perpendicular to aimDir
        Vec3 ref = Math.abs(aimDir.y) < 0.92D ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 uAxis = aimDir.cross(ref).normalize();
        Vec3 vAxis = uAxis.cross(aimDir).normalize();

        switch (kind) {
            case SPOTLIGHT -> {
                Vec3 lens = SpotlightOptics.lensPosition(origin, mountFace, aimDir, gimbal);
                double lensRadius = gimbal ? SpotlightOptics.GIMBAL_LENS_RADIUS : SpotlightOptics.STANDALONE_LENS_RADIUS;
                addImpactRay(level, origin, lens, mountNormal, aimDir, range, result);
                double slope = SpotlightOptics.slope(beamAngle);
                int[] rayCounts = {6, 12, 18, 24};
                for (int ring = 0; ring < rayCounts.length; ring++) {
                    double radius = (ring + 1.0D) / rayCounts.length;
                    double weight = 1.0D - 0.62D * radius * radius;
                    int rays = rayCounts[ring];
                    for (int ray = 0; ray < rays; ray++) {
                        double azimuth = (ray + (ring % 2) * 0.5D) * (2.0D * Math.PI / rays);
                        Vec3 radial = uAxis.scale(Math.cos(azimuth)).add(vAxis.scale(Math.sin(azimuth)));
                        Vec3 direction = aimDir.add(radial.scale(slope * radius)).normalize();
                        Vec3 rayStart = lens.add(radial.scale(lensRadius * radius));
                        addImpactRay(level, origin, rayStart, mountNormal, direction, range, weight, result);
                    }
                }
            }
            case PANEL_LIGHT -> {
                // Wide 5x5 cone landing on opposite floors/walls while keeping mounting ceiling/wall unlit
                double[] offsets = {-0.64D, -0.32D, 0.0D, 0.32D, 0.64D};
                for (double u : offsets) {
                    for (double v : offsets) {
                        Vec3 ray = aimDir.add(uAxis.scale(u)).add(vAxis.scale(v)).normalize();
                        addImpactRay(level, origin, start, mountNormal, ray, range, result);
                    }
                }
                // Deep hall air fill strictly >= 16 blocks away from mounting plane (15 - 16 < 0 -> zero ceiling glow!)
                addDeepAirFill(level, origin, start, mountNormal, aimDir, uAxis, vAxis, range, 0.55D, result);
            }
            case HIGHBAY_LIGHT -> {
                // Focused 5x5 deep-throw cone for tall venues
                double[] offsets = {-0.44D, -0.22D, 0.0D, 0.22D, 0.44D};
                for (double u : offsets) {
                    for (double v : offsets) {
                        Vec3 ray = aimDir.add(uAxis.scale(u)).add(vAxis.scale(v)).normalize();
                        addImpactRay(level, origin, start, mountNormal, ray, range, result);
                    }
                }
                addDeepAirFill(level, origin, start, mountNormal, aimDir, uAxis, vAxis, range, 0.36D, result);
            }
            case LINEAR_TUBE -> {
                double[] uOffsets = {-0.60D, -0.30D, 0.0D, 0.30D, 0.60D};
                double[] vOffsets = {-0.22D, 0.0D, 0.22D};
                for (double u : uOffsets) {
                    for (double v : vOffsets) {
                        Vec3 ray = aimDir.add(uAxis.scale(u)).add(vAxis.scale(v)).normalize();
                        addImpactRay(level, origin, start, mountNormal, ray, range, result);
                    }
                }
                addDeepAirFill(level, origin, start, mountNormal, aimDir, uAxis, vAxis, range, 0.30D, result);
            }
            case AISLE_STEP_LIGHT -> {
                // Short forward walkway throw; if floor-mounted pointing UP into open hall, place 1 soft tread node ahead
                addImpactRay(level, origin, start, mountNormal, aimDir, range, result);
                addImpactRay(level, origin, start, mountNormal, aimDir.add(uAxis.scale(0.35D)).normalize(), range, result);
                addImpactRay(level, origin, start, mountNormal, aimDir.add(uAxis.scale(-0.35D)).normalize(), range, result);
                if (result.isEmpty() && mountFace == Direction.UP) {
                    BlockPos stepAir = origin.above();
                    if (level.isLoaded(stepAir) && level.getBlockState(stepAir).isAir()) {
                        result.put(stepAir, 1.0D);
                    }
                }
            }
        }
        return result;
    }

    private static void addImpactRay(ServerLevel level, BlockPos fixtureOrigin, Vec3 start,
                                     Vec3 mountNormal, Vec3 unitRay, int maxRange, Map<BlockPos, Double> out) {
        addImpactRay(level, fixtureOrigin, start, mountNormal, unitRay, maxRange, 1.0D, out);
    }

    private static void addImpactRay(ServerLevel level, BlockPos fixtureOrigin, Vec3 start,
                                     Vec3 mountNormal, Vec3 unitRay, int maxRange, double weight,
                                     Map<BlockPos, Double> out) {
        if (out.size() >= 64 || unitRay.dot(mountNormal) < 0.08D) {
            return;
        }
        BlockPos hitAir = traceSurfaceImpactAir(level, fixtureOrigin, start, mountNormal, unitRay, maxRange);
        if (hitAir != null) {
            out.merge(hitAir, weight, Math::max);
        }
    }

    /**
     * Adds sparse mid-air light nodes ONLY where forward distance from the mounting plane is >= 16 blocks,
     * guaranteeing mathematically zero block light bounce back onto the mounting surface.
     */
    private static void addDeepAirFill(ServerLevel level, BlockPos fixtureOrigin, Vec3 start,
                                       Vec3 mountNormal, Vec3 aimDir, Vec3 uAxis, Vec3 vAxis,
                                       int range, double spreadRatio, Map<BlockPos, Double> out) {
        if (range < 18) {
            return;
        }
        Vec3 originCenter = Vec3.atCenterOf(fixtureOrigin);
        for (int d = 17; d <= range; d += 7) {
            double lat = Math.min(12.0D, d * spreadRatio);
            double[] steps = {-lat, 0.0D, lat};
            for (double u : steps) {
                for (double v : steps) {
                    if (out.size() >= 64) return;
                    Vec3 candidateVec = originCenter.add(aimDir.scale(d)).add(uAxis.scale(u)).add(vAxis.scale(v));
                    double forwardDepth = candidateVec.subtract(originCenter).dot(mountNormal);
                    if (forwardDepth < 16.0D) {
                        continue;
                    }
                    BlockPos target = BlockPos.containing(candidateVec);
                    if (hasClearLineOfSight(level, fixtureOrigin, start, Vec3.atCenterOf(target))) {
                        out.put(target, 1.0D);
                    }
                }
            }
        }
    }

    private static boolean hasClearLineOfSight(ServerLevel level, BlockPos fixtureOrigin, Vec3 from, Vec3 to) {
        double dist = from.distanceTo(to);
        if (dist < 0.6D) {
            return true;
        }
        int steps = Math.min(140, Math.max(2, (int) Math.ceil(dist / 0.48D)));
        Vec3 delta = to.subtract(from).scale(1.0D / steps);
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        Vec3 cur = from;
        Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();

        for (int i = 1; i <= steps; i++) {
            cur = cur.add(delta);
            mp.set(Mth.floor(cur.x), Mth.floor(cur.y), Mth.floor(cur.z));
            if (mp.equals(fixtureOrigin)) {
                continue;
            }
            if (!level.isLoaded(mp)) {
                return false;
            }
            BlockState bs = level.getBlockState(mp);
            if (bs.isAir() || bs.is(nodeBlock)) {
                continue;
            }
            if (bs.canOcclude() || bs.isSolidRender(level, mp) || !bs.getCollisionShape(level, mp).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Traces along unitDir and returns the air cell immediately before a solid impact surface.
     * Returns null if the ray reaches maxRange in open air without hitting anything!
     */
    private static BlockPos traceSurfaceImpactAir(ServerLevel level, BlockPos fixtureOrigin,
                                                  Vec3 from, Vec3 mountNormal, Vec3 unitDir, int maxRange) {
        BlockPos lastAir = null;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();
        Vec3 originCenter = Vec3.atCenterOf(fixtureOrigin);
        int maxSteps = maxRange * 2;

        for (int i = 2; i <= maxSteps; i++) {
            Vec3 p = from.add(unitDir.scale(i * 0.5D));
            mp.set(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z));
            if (mp.equals(fixtureOrigin)) {
                continue;
            }
            if (!level.isLoaded(mp)) {
                return null;
            }
            BlockState bs = level.getBlockState(mp);
            if (bs.isAir() || bs.is(nodeBlock)) {
                lastAir = mp.immutable();
            } else if (bs.canOcclude() || bs.isSolidRender(level, mp) || !bs.getCollisionShape(level, mp).isEmpty()) {
                if (lastAir == null) {
                    return null;
                }
                // Reject side-grazing hits right on the mounting plane (< 1.2 blocks forward)
                double forwardDepth = Vec3.atCenterOf(lastAir).subtract(originCenter).dot(mountNormal);
                return forwardDepth >= 1.15D ? lastAir : null;
            }
        }
        return null;
    }
}
