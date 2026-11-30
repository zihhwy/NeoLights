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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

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
        float dimRatio = on ? Mth.clamp(be.getBrightness() / 15.0F, 0.28F, 1.0F) : 0.0F;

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
            case SPOTLIGHT -> drawEmissiveFace(solidGlow, pose, -0.18F, 0.18F, -0.18F, 0.18F, 0.19F, r, g, b, 255);
        }

        if (kind == FixtureKind.SPOTLIGHT && be.isShowVolumetricBeam()) {
            Vec3 axisAim = new Vec3(mountFacing.getStepX(), mountFacing.getStepY(), mountFacing.getStepZ());
            float beamLen = measureBeamDistanceVec(be.getLevel(), be.getBlockPos(), axisAim, Math.min(be.getRange(), 38));
            if (beamLen > 0.6F) {
                VertexConsumer beamVc = bufferSource.getBuffer(RenderType.entityTranslucent(GLOW_TEX));
                float r0 = 0.16F;
                float r1 = Math.min(3.6F, 0.22F + beamLen * 0.11F);
                int alphaNear = Math.round(66 * dimRatio);
                renderVolumetricCone(beamVc, pose, 0.19F, beamLen, r0, r1, r, g, b, alphaNear);
            }
        }

        poseStack.popPose();
    }

    private void renderGimbalAssembly(LightFixtureBlockEntity be, FixtureKind kind, Direction mountFacing,
                                      boolean on, int r, int g, int b, float dimRatio, float partialTick,
                                      PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        Vec3 aim = be.getClientRenderAimVector(partialTick);
        Quaternionf aimRot = new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F,
                (float) aim.x, (float) aim.y, (float) aim.z);

        poseStack.pushPose();
        // Pivot inside the U-shaped gimbal bracket slightly offset from the mounting wall
        float pivotX = 0.5F + mountFacing.getStepX() * -0.06F;
        float pivotY = 0.5F + mountFacing.getStepY() * -0.06F;
        float pivotZ = 0.5F + mountFacing.getStepZ() * -0.06F;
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
            drawEmissiveFace(glowVc, pose, -lensHalf, lensHalf, -lensHalf, lensHalf, yFront + 0.024F, r, g, b, 255);

            if (kind == FixtureKind.SPOTLIGHT && be.isShowVolumetricBeam()) {
                float beamLen = measureBeamDistanceVec(be.getLevel(), be.getBlockPos(), aim, Math.min(be.getRange(), 42));
                if (beamLen > 0.55F) {
                    VertexConsumer beamVc = bufferSource.getBuffer(RenderType.entityTranslucent(GLOW_TEX));
                    float r0 = 0.15F;
                    float r1 = Math.min(3.8F, 0.20F + beamLen * 0.105F);
                    int alphaNear = Math.round(68 * dimRatio);
                    renderVolumetricCone(beamVc, pose, yFront + 0.025F, beamLen, r0, r1, r, g, b, alphaNear);
                }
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

    private static float measureBeamDistanceVec(Level level, BlockPos origin, Vec3 unitAim, int maxDist) {
        if (level == null) {
            return maxDist;
        }
        Vec3 start = Vec3.atCenterOf(origin);
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int steps = maxDist * 2;
        for (int i = 1; i <= steps; i++) {
            float d = i * 0.5F;
            mp.set(Mth.floor(start.x + unitAim.x * d),
                    Mth.floor(start.y + unitAim.y * d),
                    Mth.floor(start.z + unitAim.z * d));
            if (mp.equals(origin)) {
                continue;
            }
            if (!level.isLoaded(mp)) {
                return Math.max(0.4F, d - 0.3F);
            }
            BlockState bs = level.getBlockState(mp);
            if (!bs.isAir() && (bs.canOcclude() || !bs.getCollisionShape(level, mp).isEmpty())) {
                return Math.max(0.4F, d - 0.35F);
            }
        }
        return maxDist;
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

    private static void renderVolumetricCone(VertexConsumer vc, Matrix4f pose,
                                             float yStart, float yEnd, float r0, float r1,
                                             int r, int g, int b, int alphaNear) {
        int segments = 10;
        int light = LightTexture.FULL_BRIGHT;
        for (int i = 0; i < segments; i++) {
            double a0 = (i * Math.PI * 2.0D) / segments;
            double a1 = ((i + 1) * Math.PI * 2.0D) / segments;
            float cos0 = (float) Math.cos(a0), sin0 = (float) Math.sin(a0);
            float cos1 = (float) Math.cos(a1), sin1 = (float) Math.sin(a1);

            putBeamQuad(vc, pose,
                    cos0 * r0, yStart, sin0 * r0, alphaNear,
                    cos1 * r0, yStart, sin1 * r0, alphaNear,
                    cos1 * r1, yEnd, sin1 * r1, 0,
                    cos0 * r1, yEnd, sin0 * r1, 0,
                    r, g, b, light);
            putBeamQuad(vc, pose,
                    cos1 * r0, yStart, sin1 * r0, alphaNear / 2,
                    cos0 * r0, yStart, sin0 * r0, alphaNear / 2,
                    cos0 * r1, yEnd, sin0 * r1, 0,
                    cos1 * r1, yEnd, sin1 * r1, 0,
                    r, g, b, light);
        }
    }

    private static void putBeamQuad(VertexConsumer vc, Matrix4f pose,
                                    float ax, float ay, float az, int aa,
                                    float bx, float by, float bz, int ba,
                                    float cx, float cy, float cz, int ca,
                                    float dx, float dy, float dz, int da,
                                    int r, int g, int b, int light) {
        vc.addVertex(pose, ax, ay, az).setColor(r, g, b, aa).setUv(0, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(pose, bx, by, bz).setColor(r, g, b, ba).setUv(1, 0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(pose, cx, cy, cz).setColor(r, g, b, ca).setUv(1, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(pose, dx, dy, dz).setColor(r, g, b, da).setUv(0, 1)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
    }

    @Override
    public AABB getRenderBoundingBox(LightFixtureBlockEntity be) {
        BlockPos p = be.getBlockPos();
        if (be.hasFixture() && be.getKind() == FixtureKind.SPOTLIGHT && be.isEnabled() && be.isShowVolumetricBeam()) {
            double rad = Math.min(44.0D, be.getRange() + 3.0D);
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
