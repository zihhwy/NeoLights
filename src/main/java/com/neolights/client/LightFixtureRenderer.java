package com.neolights.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.neolights.NeoLightsMod;
import com.neolights.block.AisleStepLightBlock;
import com.neolights.block.LightFixtureBlock;
import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.data.FixtureKind;
import com.neolights.data.StepMount;
import com.neolights.util.SpotlightOptics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Renders:
 * 1. Articulated 3D gimbal luminaire heads rotated smoothly by (yaw, pitch) on SwivelMountBlocks.
 * 2. Full-bright self-emissive lenses/diffusers (interpolating DMX program colors at full monitor FPS).
 * 3. Wall/floor-occluded 3D volumetric spotlight cones along any arbitrary 3D aim vector!
 */
public class LightFixtureRenderer implements BlockEntityRenderer<LightFixtureBlockEntity> {
    private static final ResourceLocation GLOW_TEX =
            ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "textures/entity/beam_glow.png");
    private static final ResourceLocation HOUSING_TEX =
            ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "textures/block/housing_dark.png");

    private static final int BEAM_SEGMENTS = 24;
    private static final float[] SHELL_RADII = {0.48F, 0.76F, 1.0F};
    private static final float[] SHELL_OPACITY = {1.0F, 0.63F, 0.26F};
    private static final float[] DEPTHS = {0.0F, 0.08F, 0.25F, 0.53F, 0.78F, 1.0F};
    private static final float[] DEPTH_OPACITY = {0.76F, 1.0F, 0.78F, 0.49F, 0.22F, 0.0F};
    private static final Vec3[] RADIAL_DIRECTIONS = new Vec3[BEAM_SEGMENTS];

    static {
        for (int segment = 0; segment < BEAM_SEGMENTS; segment++) {
            double angle = segment * (2.0D * Math.PI / BEAM_SEGMENTS);
            RADIAL_DIRECTIONS[segment] = new Vec3(Math.cos(angle), 0, Math.sin(angle));
        }
    }

    private final Map<LightFixtureBlockEntity, BeamClip> beamClips = new WeakHashMap<>();

    public LightFixtureRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(LightFixtureBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (!be.hasFixture()) {
            return;
        }

        boolean isGimbal = be.isGimbalMount();
        boolean on = be.isEnabled();
        if (!isGimbal && !on) {
            return;
        }

        FixtureKind kind = be.getKind();
        Direction mountFacing = be.getFacing();
        int argb = be.getClientRenderArgb(partialTick);
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        float dimRatio = on ? be.getBrightness() / 15.0F : 0.0F;

        if (isGimbal) {
            renderGimbalAssembly(be, kind, mountFacing, on, r, g, b, dimRatio, partialTick,
                    poseStack, bufferSource, packedLight);
            return;
        }

        // Standard surface-mounted luminaire emissive lens + axis-aligned volumetric beam
        BlockState bs = be.getBlockState();
        boolean rotated = bs.hasProperty(LightFixtureBlock.ROTATED) && bs.getValue(LightFixtureBlock.ROTATED);
        StepMount stepMount = bs.hasProperty(AisleStepLightBlock.STEP_MOUNT)
                ? bs.getValue(AisleStepLightBlock.STEP_MOUNT) : StepMount.NORMAL;

        poseStack.pushPose();
        if (kind == FixtureKind.AISLE_STEP_LIGHT && stepMount != StepMount.NORMAL) {
            // World-aligned stair nosing & slab-drop emissive strips
            float yShift = (stepMount == StepMount.SLAB_DROP) ? 0.0F : 0.5F;
            poseStack.translate(0.5F, yShift, 0.5F);
            Matrix4f pose = poseStack.last().pose();
            VertexConsumer solidGlow = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(GLOW_TEX));
            int alpha = (int) (225 * dimRatio);
            switch (stepMount) {
                case SLAB_DROP -> {
                    if (rotated) {
                        drawEmissiveFace(solidGlow, pose, -0.095F, 0.095F, -0.49F, 0.49F, -0.382F, r, g, b, alpha);
                    } else {
                        drawEmissiveFace(solidGlow, pose, -0.49F, 0.49F, -0.095F, 0.095F, -0.382F, r, g, b, alpha);
                    }
                }
                case STAIR_NORTH -> drawEmissiveFace(solidGlow, pose, -0.49F, 0.49F, -0.28F, -0.095F, -0.382F, r, g, b, alpha);
                case STAIR_SOUTH -> drawEmissiveFace(solidGlow, pose, -0.49F, 0.49F, 0.095F, 0.28F, -0.382F, r, g, b, alpha);
                case STAIR_EAST -> drawEmissiveFace(solidGlow, pose, 0.095F, 0.28F, -0.49F, 0.49F, -0.382F, r, g, b, alpha);
                case STAIR_WEST -> drawEmissiveFace(solidGlow, pose, -0.28F, -0.095F, -0.49F, 0.49F, -0.382F, r, g, b, alpha);
                default -> {
                }
            }
            poseStack.popPose();
            return;
        }

        poseStack.translate(0.5F, 0.5F, 0.5F);
        rotateLikeBlockstate(poseStack, mountFacing);

        Matrix4f pose = poseStack.last().pose();
        VertexConsumer solidGlow = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(GLOW_TEX));

        switch (kind) {
            case PANEL_LIGHT -> drawEmissiveFace(solidGlow, pose, -0.40F, 0.40F, -0.40F, 0.40F, -0.372F, r, g, b, (int) (245 * dimRatio));
            case LINEAR_TUBE -> {
                if (rotated) {
                    drawEmissiveFace(solidGlow, pose, -0.145F, 0.145F, -0.495F, 0.495F, -0.308F, r, g, b, (int) (245 * dimRatio));
                } else {
                    drawEmissiveFace(solidGlow, pose, -0.495F, 0.495F, -0.145F, 0.145F, -0.308F, r, g, b, (int) (245 * dimRatio));
                }
            }
            case AISLE_STEP_LIGHT -> {
                if (rotated) {
                    drawEmissiveFace(solidGlow, pose, -0.095F, 0.095F, -0.49F, 0.49F, -0.382F, r, g, b, (int) (225 * dimRatio));
                } else {
                    drawEmissiveFace(solidGlow, pose, -0.49F, 0.49F, -0.095F, 0.095F, -0.382F, r, g, b, (int) (225 * dimRatio));
                }
            }
            case HIGHBAY_LIGHT -> drawEmissiveFace(solidGlow, pose, -0.26F, 0.26F, -0.26F, 0.26F, -0.30F, r, g, b, (int) (250 * dimRatio));
            case SPOTLIGHT -> drawEmissiveFace(solidGlow, pose, -0.18F, 0.18F, -0.18F, 0.18F, 0.19F,
                    r, g, b, Math.round(255 * dimRatio));
        }
        poseStack.popPose();

        if (kind == FixtureKind.SPOTLIGHT && be.isShowVolumetricBeam()) {
            Vec3 aim = be.getClientRenderAimVector(partialTick);
            Quaternionf rotation = beamRotation(aim);
            poseStack.pushPose();
            poseStack.translate(0.5F, 0.5F, 0.5F);
            poseStack.mulPose(rotation);
            renderSpotlight(be, poseStack.last().pose(), bufferSource, Vec3.atCenterOf(be.getBlockPos()),
                    aim, rotation, SpotlightOptics.STANDALONE_LENS_Y, SpotlightOptics.STANDALONE_LENS_RADIUS,
                    r, g, b, dimRatio);
            poseStack.popPose();
        }
    }

    private void renderGimbalAssembly(LightFixtureBlockEntity be, FixtureKind kind, Direction mountFacing,
                                      boolean on, int r, int g, int b, float dimRatio, float partialTick,
                                      PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        Vec3 aim = be.getClientRenderAimVector(partialTick);
        Quaternionf aimRot = beamRotation(aim);

        poseStack.pushPose();
        // Pivot inside the U-shaped gimbal bracket slightly offset from the mounting wall
        float pivotX = 0.5F - mountFacing.getStepX() * SpotlightOptics.MOUNT_PIVOT_INSET;
        float pivotY = 0.5F - mountFacing.getStepY() * SpotlightOptics.MOUNT_PIVOT_INSET;
        float pivotZ = 0.5F - mountFacing.getStepZ() * SpotlightOptics.MOUNT_PIVOT_INSET;
        poseStack.translate(pivotX, pivotY, pivotZ);
        poseStack.mulPose(aimRot);

        Matrix4f pose = poseStack.last().pose();
        VertexConsumer housingVc = bufferSource.getBuffer(RenderType.entitySolid(HOUSING_TEX));

        // Draw tilted luminaire housing barrel along local +Y
        float halfW = (kind == FixtureKind.PANEL_LIGHT || kind == FixtureKind.HIGHBAY_LIGHT) ? 0.26F : 0.19F;
        float yBack = -0.16F;
        float yFront = (kind == FixtureKind.PANEL_LIGHT) ? 0.06F : 0.24F;
        drawBox(housingVc, pose, -halfW, yBack, -halfW, halfW, yFront, halfW, 210, 220, 232, packedLight);
        // Front bezel hood
        drawBox(housingVc, pose, -(halfW + 0.025F), yFront - 0.06F, -(halfW + 0.025F),
                halfW + 0.025F, yFront + 0.02F, halfW + 0.025F, 150, 162, 180, packedLight);

        if (on) {
            VertexConsumer glowVc = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(GLOW_TEX));
            float lensHalf = halfW - 0.02F;
            drawEmissiveFace(glowVc, pose, -lensHalf, lensHalf, -lensHalf, lensHalf, yFront + 0.024F,
                    r, g, b, Math.round(255 * dimRatio));

            if (kind == FixtureKind.SPOTLIGHT && be.isShowVolumetricBeam()) {
                Vec3 pivot = Vec3.atLowerCornerOf(be.getBlockPos()).add(pivotX, pivotY, pivotZ);
                renderSpotlight(be, pose, bufferSource, pivot, aim, aimRot,
                        SpotlightOptics.GIMBAL_LENS_Y, SpotlightOptics.GIMBAL_LENS_RADIUS, r, g, b, dimRatio);
            }
        } else {
            // Matte dark off-state lens
            drawBox(housingVc, pose, -(halfW - 0.02F), yFront, -(halfW - 0.02F),
                    halfW - 0.02F, yFront + 0.015F, halfW - 0.02F, 95, 108, 125, packedLight);
        }

        poseStack.popPose();
    }

    /**
     * Exact mathematical match for Minecraft blockstate rotations:
     * UP={}, DOWN={x:180}, NORTH={x:90}, SOUTH={x:90,y:180}, EAST={x:90,y:90}, WEST={x:90,y:270}.
     * Guarantees local +X is ALWAYS horizontal on all 4 walls and local +Z is ALWAYS vertical on all 4 walls!
     */
    private static void rotateLikeBlockstate(PoseStack poseStack, Direction dir) {
        switch (dir) {
            case UP -> {
            }
            case DOWN -> poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
            case NORTH -> poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            case SOUTH -> {
                poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            }
            case EAST -> {
                poseStack.mulPose(Axis.YP.rotationDegrees(-90.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            }
            case WEST -> {
                poseStack.mulPose(Axis.YP.rotationDegrees(90.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            }
        }
    }

    private static Quaternionf beamRotation(Vec3 aim) {
        return new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, (float) aim.x, (float) aim.y, (float) aim.z);
    }

    private void renderSpotlight(LightFixtureBlockEntity be, Matrix4f pose, MultiBufferSource buffers,
                                 Vec3 pivot, Vec3 aim, Quaternionf rotation, float lensY, float lensRadius,
                                 int r, int g, int b, float dimRatio) {
        Level level = be.getLevel();
        if (level == null) {
            return;
        }
        int angle = be.getBeamAngle();
        int range = be.getRange();
        float slope = (float) SpotlightOptics.slope(angle);
        long tick = level.getGameTime();
        BeamClip clip = beamClips.get(be);
        // Retrace occasionally for block edits and whenever the moving head changes direction.
        if (clip == null || clip.angle() != angle || clip.range() != range
                || tick - clip.tick() >= 5 || clip.aim().dot(aim) < 0.99997D) {
            clip = new BeamClip(aim, angle, range, tick,
                    clipShells(be, level, pivot, aim, rotation, lensY, lensRadius, slope));
            beamClips.put(be, clip);
        }

        VertexConsumer buffer = buffers.getBuffer(RenderType.entityTranslucentEmissive(GLOW_TEX, false));
        float opacity = 76.0F * (float) Math.pow(dimRatio, 0.82D);
        for (int shell = 0; shell < SHELL_RADII.length; shell++) {
            float radius = SHELL_RADII[shell];
            float[] lengths = clip.lengths()[shell];
            float tint = shell == 0 ? 0.22F : 0.0F;
            int red = Math.round(Mth.lerp(tint, r, 255));
            int green = Math.round(Mth.lerp(tint, g, 255));
            int blue = Math.round(Mth.lerp(tint, b, 255));
            for (int segment = 0; segment < BEAM_SEGMENTS; segment++) {
                int next = (segment + 1) % BEAM_SEGMENTS;
                float lengthA = lengths[segment];
                float lengthB = lengths[next];
                if (lengthA <= 0.05F && lengthB <= 0.05F) {
                    continue;
                }
                Vec3 a = RADIAL_DIRECTIONS[segment];
                Vec3 c = RADIAL_DIRECTIONS[next];
                float alpha = opacity * SHELL_OPACITY[shell];
                for (int ring = 0; ring < DEPTHS.length - 1; ring++) {
                    putBeamVertex(buffer, pose, a, lensY, lensRadius, slope, radius, lengthA, ring, red, green, blue, alpha);
                    putBeamVertex(buffer, pose, c, lensY, lensRadius, slope, radius, lengthB, ring, red, green, blue, alpha);
                    putBeamVertex(buffer, pose, c, lensY, lensRadius, slope, radius, lengthB, ring + 1, red, green, blue, alpha);
                    putBeamVertex(buffer, pose, a, lensY, lensRadius, slope, radius, lengthA, ring + 1, red, green, blue, alpha);
                }
            }
        }
    }

    private static float[][] clipShells(LightFixtureBlockEntity be, Level level, Vec3 pivot, Vec3 aim,
                                        Quaternionf rotation, float lensY, float lensRadius, float slope) {
        float[][] lengths = new float[SHELL_RADII.length][BEAM_SEGMENTS];
        Direction facing = be.getFacing();
        Vec3 mountNormal = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        Vec3 lens = pivot.add(aim.scale(lensY));
        for (int shell = 0; shell < SHELL_RADII.length; shell++) {
            float radius = SHELL_RADII[shell];
            for (int segment = 0; segment < BEAM_SEGMENTS; segment++) {
                Vec3 local = RADIAL_DIRECTIONS[segment];
                Vector3f rotated = rotation.transform(new Vector3f((float) local.x, 0, (float) local.z));
                Vec3 radial = new Vec3(rotated.x, rotated.y, rotated.z);
                Vec3 ray = aim.add(radial.scale(radius * slope));
                if (ray.dot(mountNormal) < 0.08D) {
                    continue;
                }
                Vec3 from = lens.add(radial.scale(radius * lensRadius));
                Vec3 to = from.add(ray.normalize().scale(be.getRange()));
                lengths[shell][segment] = (float) (traceBeam(level, be.getBlockPos(), from, to) / ray.length());
            }
        }
        return lengths;
    }

    private static double traceBeam(Level level, BlockPos fixturePos, Vec3 from, Vec3 to) {
        double fullLength = from.distanceTo(to);
        return BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
            if (pos.equals(fixturePos)) {
                return null;
            }
            if (!world.hasChunkAt(pos)) {
                return Math.clamp(from.distanceTo(Vec3.atCenterOf(pos)) - 1.0D, 0.0D, fullLength);
            }
            BlockState block = world.getBlockState(pos);
            if (block.isAir()) {
                return null;
            }
            BlockHitResult hit = block.getCollisionShape(world, pos).clip(from, to, pos);
            return hit == null ? null : Math.max(0.0D, from.distanceTo(hit.getLocation()) - 0.02D);
        }, world -> fullLength);
    }

    private record BeamClip(Vec3 aim, int angle, int range, long tick, float[][] lengths) {
    }

    private static void drawBox(VertexConsumer vc, Matrix4f pose,
                                float x0, float y0, float z0, float x1, float y1, float z1,
                                int r, int g, int b, int light) {
        // Top (+Y)
        putLitQuad(vc, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, r, g, b, light);
        // Bottom (-Y)
        putLitQuad(vc, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, r, g, b, light);
        // North (-Z)
        putLitQuad(vc, pose, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0, 0, -1, r, g, b, light);
        // South (+Z)
        putLitQuad(vc, pose, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0, 0, 1, r, g, b, light);
        // West (-X)
        putLitQuad(vc, pose, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1, 0, 0, r, g, b, light);
        // East (+X)
        putLitQuad(vc, pose, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1, 0, 0, r, g, b, light);
    }

    private static void putLitQuad(VertexConsumer vc, Matrix4f pose,
                                   float ax, float ay, float az,
                                   float bx, float by, float bz,
                                   float cx, float cy, float cz,
                                   float dx, float dy, float dz,
                                   float nx, float ny, float nz,
                                   int r, int g, int b, int light) {
        vc.addVertex(pose, ax, ay, az).setColor(r, g, b, 255).setUv(0, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(pose, bx, by, bz).setColor(r, g, b, 255).setUv(0, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(pose, cx, cy, cz).setColor(r, g, b, 255).setUv(1, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(pose, dx, dy, dz).setColor(r, g, b, 255).setUv(1, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }

    private static void drawEmissiveFace(VertexConsumer vc, Matrix4f pose,
                                          float x0, float x1, float z0, float z1, float y,
                                          int r, int g, int b, int a) {
        int light = LightTexture.FULL_BRIGHT;
        vc.addVertex(pose, x0, y, z0).setColor(r, g, b, a).setUv(0, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(pose, x0, y, z1).setColor(r, g, b, a).setUv(0, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(pose, x1, y, z1).setColor(r, g, b, a).setUv(1, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(pose, x1, y, z0).setColor(r, g, b, a).setUv(1, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
    }

    private static void putBeamVertex(VertexConsumer buffer, Matrix4f pose, Vec3 radial, float lensY,
                                      float lensRadius, float slope, float shellRadius, float length,
                                      int ring, int r, int g, int b, float opacity) {
        float depth = length * DEPTHS[ring];
        float radius = shellRadius * (lensRadius + depth * slope);
        int alpha = Math.round(opacity * DEPTH_OPACITY[ring] * Math.min(1.0F, length));
        buffer.addVertex(pose, (float) radial.x * radius, lensY + depth, (float) radial.z * radius)
                .setColor(r, g, b, alpha).setUv(0.5F, 0.5F).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0);
    }

    @Override
    public AABB getRenderBoundingBox(LightFixtureBlockEntity be) {
        BlockPos p = be.getBlockPos();
        if (be.hasFixture() && be.getKind() == FixtureKind.SPOTLIGHT && be.isEnabled() && be.isShowVolumetricBeam()) {
            double rad = be.getRange() + 1.0D;
            return new AABB(p.getX() - rad, p.getY() - rad, p.getZ() - rad,
                    p.getX() + 1 + rad, p.getY() + 1 + rad, p.getZ() + 1 + rad);
        }
        return new AABB(p.getX() - 1, p.getY() - 1, p.getZ() - 1, p.getX() + 2, p.getY() + 2, p.getZ() + 2);
    }

    @Override
    public int getViewDistance() {
        return 160;
    }
}
