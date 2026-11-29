package com.neolights.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.neolights.NeoLightsMod;
import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.data.FixtureKind;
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
import org.joml.Matrix4f;

/**
 * Renders full-bright self-emissive glowing lenses on active NeoLights fixtures
 * AND smooth 3D volumetric spotlight cones (occluded cleanly at walls/floors!).
 */
public class LightFixtureRenderer implements BlockEntityRenderer<LightFixtureBlockEntity> {
    private static final ResourceLocation GLOW_TEX =
            ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "textures/entity/beam_glow.png");

    public LightFixtureRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(LightFixtureBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (!be.isEnabled()) {
            return;
        }

        FixtureKind kind = be.getKind();
        Direction facing = be.getFacing();
        int argb = kind == FixtureKind.SPOTLIGHT ? be.getBeamColor().argb()
                : (kind == FixtureKind.AISLE_STEP_LIGHT ? 0xFFFFD88A : 0xFFF5FAFF);

        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        float dimRatio = Mth.clamp(be.getBrightness() / 15.0F, 0.25F, 1.0F);

        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        rotateToDirection(poseStack, facing);
        // After rotateToDirection, local +Y points in the light emission direction (FACING),
        // and y = -0.5F is the mounting wall/ceiling face!

        Matrix4f pose = poseStack.last().pose();
        VertexConsumer solidGlow = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(GLOW_TEX));

        // 1. Render crisp self-emissive glowing diffuser face so active lights look genuinely bright in dark halls
        switch (kind) {
            case PANEL_LIGHT -> drawEmissiveFace(solidGlow, pose, -0.40F, 0.40F, -0.40F, 0.40F, -0.372F, r, g, b, (int) (245 * dimRatio));
            case LINEAR_TUBE -> drawEmissiveFace(solidGlow, pose, -0.14F, 0.14F, -0.49F, 0.49F, -0.31F, r, g, b, (int) (245 * dimRatio));
            case AISLE_STEP_LIGHT -> drawEmissiveFace(solidGlow, pose, -0.46F, 0.46F, -0.08F, 0.08F, -0.37F, r, g, b, (int) (220 * dimRatio));
            case HIGHBAY_LIGHT -> drawEmissiveFace(solidGlow, pose, -0.26F, 0.26F, -0.26F, 0.26F, -0.30F, r, g, b, (int) (250 * dimRatio));
            case SPOTLIGHT -> drawEmissiveFace(solidGlow, pose, -0.18F, 0.18F, -0.18F, 0.18F, 0.19F, r, g, b, 255);
        }

        // 2. Render 3D Volumetric Spotlight Cone when enabled on SPOTLIGHT
        if (kind == FixtureKind.SPOTLIGHT && be.isShowVolumetricBeam()) {
            float beamLen = measureBeamDistance(be.getLevel(), be.getBlockPos(), facing, Math.min(be.getRange(), 36));
            if (beamLen > 0.6F) {
                VertexConsumer beamVc = bufferSource.getBuffer(RenderType.entityTranslucent(GLOW_TEX));
                float r0 = 0.16F;
                float r1 = Math.min(3.6F, 0.22F + beamLen * 0.11F);
                int alphaNear = Math.round(64 * dimRatio);
                renderVolumetricCone(beamVc, pose, 0.19F, beamLen, r0, r1, r, g, b, alphaNear);
            }
        }

        poseStack.popPose();
    }

    private static void rotateToDirection(PoseStack poseStack, Direction dir) {
        switch (dir) {
            case UP -> {
            }
            case DOWN -> poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
            case NORTH -> poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            case SOUTH -> poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
            case WEST -> poseStack.mulPose(Axis.ZP.rotationDegrees(90.0F));
            case EAST -> poseStack.mulPose(Axis.ZP.rotationDegrees(-90.0F));
        }
    }

    private static float measureBeamDistance(Level level, BlockPos origin, Direction dir, int maxDist) {
        if (level == null) {
            return maxDist;
        }
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int i = 1; i <= maxDist; i++) {
            mp.set(origin.getX() + dir.getStepX() * i,
                    origin.getY() + dir.getStepY() * i,
                    origin.getZ() + dir.getStepZ() * i);
            if (!level.isLoaded(mp)) {
                return i - 0.5F;
            }
            BlockState bs = level.getBlockState(mp);
            if (!bs.isAir() && (bs.canOcclude() || !bs.getCollisionShape(level, mp).isEmpty())) {
                return i - 0.45F;
            }
        }
        return maxDist;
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
        int segments = 8;
        int light = LightTexture.FULL_BRIGHT;
        for (int i = 0; i < segments; i++) {
            double a0 = (i * Math.PI * 2.0D) / segments;
            double a1 = ((i + 1) * Math.PI * 2.0D) / segments;
            float cos0 = (float) Math.cos(a0), sin0 = (float) Math.sin(a0);
            float cos1 = (float) Math.cos(a1), sin1 = (float) Math.sin(a1);

            // Outer side quad
            putBeamQuad(vc, pose,
                    cos0 * r0, yStart, sin0 * r0, alphaNear,
                    cos1 * r0, yStart, sin1 * r0, alphaNear,
                    cos1 * r1, yEnd, sin1 * r1, 0,
                    cos0 * r1, yEnd, sin0 * r1, 0,
                    r, g, b, light);
            // Inner face (so beam is visible from inside the cone too!)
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
        if (be.getKind() == FixtureKind.SPOTLIGHT && be.isEnabled() && be.isShowVolumetricBeam()) {
            double rad = Math.min(38.0D, be.getRange() + 2.0D);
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
