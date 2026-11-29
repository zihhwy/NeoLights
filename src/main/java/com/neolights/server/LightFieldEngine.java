package com.neolights.server;

import com.neolights.block.AirLightNodeBlock;
import com.neolights.data.FixtureKind;
import com.neolights.registry.ModRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Projects sparse, wall-occluded invisible AirLightNodeBlocks along a luminaire's optical distribution cone.
 * - Stops cleanly at walls/floors/ceilings so indoor floodlights never leak light outside the building!
 * - Uses sparse 5-block lattice spacing so even a 40x40x24 hall only needs ~24-36 light nodes for full 15 brightness.
 */
public final class LightFieldEngine {
    private LightFieldEngine() {
    }

    public static void clearNodes(ServerLevel level, List<BlockPos> previousNodes) {
        if (previousNodes == null || previousNodes.isEmpty()) {
            return;
        }
        Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();
        for (BlockPos p : previousNodes) {
            if (level.isLoaded(p) && level.getBlockState(p).is(nodeBlock)) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    public static List<BlockPos> projectLightField(ServerLevel level, BlockPos fixturePos, Direction beamDir,
                                                   FixtureKind kind, boolean enabled, int brightness, int rangeBlocks) {
        if (!enabled || brightness <= 0 || rangeBlocks <= 1) {
            return List.of();
        }
        int clampedLight = Mth.clamp(brightness, 1, 15);
        int clampedRange = Mth.clamp(rangeBlocks, 1, kind.maxRange());

        if (kind == FixtureKind.AISLE_STEP_LIGHT && clampedRange <= 3) {
            // Local step light relies on the fixture block's own lightLevel when range <= 3
            return List.of();
        }

        Set<BlockPos> targetNodes = computeCandidatePositions(level, fixturePos, beamDir, kind, clampedRange);
        if (targetNodes.isEmpty()) {
            return List.of();
        }

        Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();
        BlockState desiredNodeState = nodeBlock.defaultBlockState().setValue(AirLightNodeBlock.LEVEL, clampedLight);
        List<BlockPos> placed = new ArrayList<>(targetNodes.size());

        for (BlockPos candidate : targetNodes) {
            if (candidate.equals(fixturePos) || !level.isLoaded(candidate)) {
                continue;
            }
            BlockState existing = level.getBlockState(candidate);
            if (existing.isAir()) {
                level.setBlock(candidate, desiredNodeState, Block.UPDATE_ALL);
                placed.add(candidate.immutable());
            } else if (existing.is(nodeBlock)) {
                int curLvl = existing.getValue(AirLightNodeBlock.LEVEL);
                if (curLvl < clampedLight) {
                    level.setBlock(candidate, desiredNodeState, Block.UPDATE_ALL);
                }
                placed.add(candidate.immutable());
            }
        }
        return placed;
    }

    private static Set<BlockPos> computeCandidatePositions(ServerLevel level, BlockPos origin,
                                                           Direction beamDir, FixtureKind kind, int range) {
        Set<BlockPos> result = new LinkedHashSet<>();
        Vec3 start = Vec3.atCenterOf(origin).add(
                beamDir.getStepX() * 0.45D,
                beamDir.getStepY() * 0.45D,
                beamDir.getStepZ() * 0.45D
        );

        // Build two orthogonal axes (uAxis, vAxis) perpendicular to beamDir
        Direction uDir;
        Direction vDir;
        if (beamDir.getAxis() == Direction.Axis.Y) {
            uDir = Direction.EAST;
            vDir = Direction.SOUTH;
        } else {
            uDir = beamDir.getClockWise();
            vDir = Direction.UP;
        }

        switch (kind) {
            case SPOTLIGHT -> {
                // Focused long-range beam + terminal impact pool where the beam hits floor/wall!
                for (int d = 4; d <= range; d += 5) {
                    addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, 0, 0, result);
                    if (d >= 14) {
                        int spread = Math.min(6, d / 6);
                        addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, spread, 0, result);
                        addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, -spread, 0, result);
                        addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, 0, spread, result);
                        addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, 0, -spread, result);
                    }
                }
                // Also place 1 node right in front of the surface where the center ray hits (up to range)
                BlockPos hitAir = traceLastAirBeforeWall(level, origin, start,
                        new Vec3(beamDir.getStepX(), beamDir.getStepY(), beamDir.getStepZ()), range);
                if (hitAir != null) {
                    result.add(hitAir);
                }
            }
            case PANEL_LIGHT -> {
                // Wide 120-degree architectural ceiling/wall floodlight covering large rooms evenly
                int step = 6;
                for (int d = 4; d <= range; d += step) {
                    int maxLateral = Math.min(20, (int) Math.round(d * 0.72D));
                    for (int u = -maxLateral; u <= maxLateral; u += step) {
                        for (int v = -maxLateral; v <= maxLateral; v += step) {
                            if (u * u + v * v <= maxLateral * maxLateral + 4) {
                                addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, u, v, result);
                            }
                        }
                    }
                }
                // Floor surface landing grid directly along rays so tall 25-block ceilings light the floor to 15!
                for (int u = -12; u <= 12; u += 6) {
                    for (int v = -12; v <= 12; v += 6) {
                        Vec3 dirVec = new Vec3(
                                beamDir.getStepX() * 14 + uDir.getStepX() * u + vDir.getStepX() * v,
                                beamDir.getStepY() * 14 + uDir.getStepY() * u + vDir.getStepY() * v,
                                beamDir.getStepZ() * 14 + uDir.getStepZ() * u + vDir.getStepZ() * v
                        ).normalize();
                        BlockPos floorAir = traceLastAirBeforeWall(level, origin, start, dirVec, range);
                        if (floorAir != null) {
                            result.add(floorAir);
                        }
                    }
                }
            }
            case HIGHBAY_LIGHT -> {
                // Deep high-bay industrial reflector: narrow-medium 75-degree cone punching deep down 36-48 blocks
                int step = 6;
                for (int d = 5; d <= range; d += step) {
                    int maxLateral = Math.min(14, (int) Math.round(d * 0.45D));
                    for (int u = -maxLateral; u <= maxLateral; u += step) {
                        for (int v = -maxLateral; v <= maxLateral; v += step) {
                            addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, u, v, result);
                        }
                    }
                }
                BlockPos floorCenter = traceLastAirBeforeWall(level, origin, start,
                        new Vec3(beamDir.getStepX(), beamDir.getStepY(), beamDir.getStepZ()), range);
                if (floorCenter != null) {
                    result.add(floorCenter);
                }
            }
            case LINEAR_TUBE, AISLE_STEP_LIGHT -> {
                int step = 5;
                for (int d = 4; d <= range; d += step) {
                    int spread = Math.min(8, d / 2);
                    addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, 0, 0, result);
                    if (spread >= 4) {
                        addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, spread, 0, result);
                        addRayCheckedNode(level, origin, start, beamDir, uDir, vDir, d, -spread, 0, result);
                    }
                }
            }
        }
        return result;
    }

    private static void addRayCheckedNode(ServerLevel level, BlockPos fixtureOrigin, Vec3 start,
                                          Direction beamDir, Direction uDir, Direction vDir,
                                          int d, int u, int v, Set<BlockPos> out) {
        if (out.size() >= 64) {
            return;
        }
        BlockPos target = fixtureOrigin.offset(
                beamDir.getStepX() * d + uDir.getStepX() * u + vDir.getStepX() * v,
                beamDir.getStepY() * d + uDir.getStepY() * u + vDir.getStepY() * v,
                beamDir.getStepZ() * d + uDir.getStepZ() * u + vDir.getStepZ() * v
        );
        if (hasClearLineOfSight(level, fixtureOrigin, start, Vec3.atCenterOf(target))) {
            out.add(target);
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
            // Stop at any solid opaque wall/floor/ceiling so light never leaks outside!
            if (bs.canOcclude() || bs.isSolidRender(level, mp) || !bs.getCollisionShape(level, mp).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static BlockPos traceLastAirBeforeWall(ServerLevel level, BlockPos fixtureOrigin,
                                                   Vec3 from, Vec3 unitDir, int maxRange) {
        BlockPos lastAir = null;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();
        int maxSteps = maxRange * 2;
        for (int i = 2; i <= maxSteps; i++) {
            Vec3 p = from.add(unitDir.scale(i * 0.5D));
            mp.set(Mth.floor(p.x), Mth.floor(p.y), Mth.floor(p.z));
            if (mp.equals(fixtureOrigin)) continue;
            if (!level.isLoaded(mp)) break;
            BlockState bs = level.getBlockState(mp);
            if (bs.isAir() || bs.is(nodeBlock)) {
                lastAir = mp.immutable();
            } else if (bs.canOcclude() || bs.isSolidRender(level, mp) || !bs.getCollisionShape(level, mp).isEmpty()) {
                return lastAir;
            }
        }
        return lastAir;
    }
}
