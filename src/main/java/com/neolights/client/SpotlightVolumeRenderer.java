package com.neolights.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.neolights.NeoLightsMod;
import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.util.SpotlightOptics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

final class SpotlightVolumeRenderer {
    // The angular shadow grid is shared with spotlight_volume.fsh.
    private static final int SHADOW_RINGS = 3;
    private static final int SHADOW_SECTORS = 16;
    private static final int[][] BOUNDS_EDGES = {
            {0, 1}, {0, 2}, {2, 3}, {1, 3},
            {4, 5}, {4, 6}, {6, 7}, {5, 7},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private static final List<Beam> visibleBeams = new ArrayList<>();
    private static final Map<LightFixtureBlockEntity, ShadowGrid> shadows = new WeakHashMap<>();
    private static ShaderInstance shader;
    private static RenderTarget sceneDepth;

    private SpotlightVolumeRenderer() {
    }

    static void registerShader(RegisterShadersEvent event) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "spotlight_volume");
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), location, DefaultVertexFormat.POSITION),
                    loaded -> shader = loaded);
        } catch (IOException e) {
            shader = null;
            NeoLightsMod.LOGGER.error("Could not load the spotlight volume shader", e);
        }
    }

    static void submit(LightFixtureBlockEntity fixture, Vec3 aim, int color, float brightness) {
        visibleBeams.add(new Beam(fixture, aim, color, brightness));
    }

    static void render(RenderLevelStageEvent event) {
        if (visibleBeams.isEmpty()) {
            return;
        }

        try {
            Minecraft minecraft = Minecraft.getInstance();
            Level level = minecraft.level;
            if (shader == null || level == null) {
                return;
            }
            List<BeamDraw> draws = new ArrayList<>();
            Vec3 camera = event.getCamera().getPosition();
            Matrix4f view = event.getModelViewMatrix();
            Matrix4f projection = event.getProjectionMatrix();
            for (Beam beam : visibleBeams) {
                if (beam.fixture().getLevel() == level) {
                    BeamDraw draw = prepareDraw(beam, level, camera, view, projection);
                    if (draw != null) {
                        draws.add(draw);
                    }
                }
            }
            if (draws.isEmpty()) {
                return;
            }

            draws.sort(Comparator.comparingDouble(BeamDraw::distanceSquared).reversed());
            RenderTarget main = minecraft.getMainRenderTarget();
            copyDepth(main);
            shader.setSampler("SceneDepth", sceneDepth.getDepthTextureId());
            shader.safeGetUniform("Viewport").set((float) main.viewWidth, (float) main.viewHeight);
            shader.safeGetUniform("InvProjection").set(new Matrix4f(projection).invert());

            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            try {
                for (BeamDraw draw : draws) {
                    drawVolume(draw);
                }
            } finally {
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
                RenderSystem.depthMask(true);
                RenderSystem.enableDepthTest();
            }
        } finally {
            visibleBeams.clear();
        }
    }

    private static void copyDepth(RenderTarget main) {
        if (sceneDepth == null || sceneDepth.isStencilEnabled() != main.isStencilEnabled()) {
            if (sceneDepth != null) {
                sceneDepth.destroyBuffers();
            }
            sceneDepth = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) {
                sceneDepth.enableStencil();
            }
        } else if (sceneDepth.width != main.width || sceneDepth.height != main.height) {
            sceneDepth.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        // Read a separate texture so the shader never samples its active framebuffer attachment.
        sceneDepth.copyDepthFrom(main);
        main.bindWrite(true);
    }

    private static BeamDraw prepareDraw(Beam beam, Level level, Vec3 camera, Matrix4f view, Matrix4f projection) {
        LightFixtureBlockEntity fixture = beam.fixture();
        Vec3 axisY = beam.aim();
        Vec3 reference = Math.abs(axisY.y) < 0.92D ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 axisX = axisY.cross(reference).normalize();
        Vec3 axisZ = axisX.cross(axisY);
        Direction facing = fixture.getFacing();
        Vec3 lens = SpotlightOptics.lensPosition(fixture.getBlockPos(), facing, axisY, fixture.isGimbalMount());
        float aperture = fixture.isGimbalMount() ? SpotlightOptics.GIMBAL_LENS_RADIUS : SpotlightOptics.STANDALONE_LENS_RADIUS;
        int angle = fixture.getBeamAngle();
        float slope = (float) SpotlightOptics.slope(angle);
        int range = fixture.getRange();
        Vec3 relativeLens = lens.subtract(camera);
        Vector3f viewLens = view.transformPosition(asFloat(relativeLens));
        Vector3f viewX = view.transformDirection(asFloat(axisX));
        Vector3f viewY = view.transformDirection(asFloat(axisY));
        Vector3f viewZ = view.transformDirection(asFloat(axisZ));
        ScreenBounds bounds = screenBounds(projection, viewLens, viewX, viewY, viewZ, aperture, slope, range);
        if (bounds == null) {
            return null;
        }

        long tick = level.getGameTime();
        ShadowGrid grid = shadows.get(fixture);
        if (grid == null || grid.angle() != angle || grid.range() != range || grid.facing() != facing
                || tick < grid.tick() || tick - grid.tick() >= 5
                || grid.aim().dot(axisY) < 0.99997D || grid.axisX().dot(axisX) < 0.99997D) {
            grid = sampleShadows(level, fixture.getBlockPos(), facing, lens, axisX, axisY, axisZ,
                    aperture, slope, range, angle, tick);
            shadows.put(fixture, grid);
        }
        if (grid.maxDepth() <= 0.05F) {
            return null;
        }

        Vector3f cameraInBeam = new Vector3f(-viewLens.dot(viewX), -viewLens.dot(viewY), -viewLens.dot(viewZ));
        double distanceSquared = relativeLens.add(axisY.scale(grid.maxDepth() * 0.5D)).lengthSqr();
        return new BeamDraw(beam.color(), beam.brightness(), aperture, slope, range, grid.maxDepth(), grid.depths(),
                cameraInBeam, viewX, viewY, viewZ, bounds, distanceSquared);
    }

    private static Vector3f asFloat(Vec3 vector) {
        return new Vector3f((float) vector.x, (float) vector.y, (float) vector.z);
    }

    private static ScreenBounds screenBounds(Matrix4f projection, Vector3f lens, Vector3f x, Vector3f y,
                                             Vector3f z, float aperture, float slope, int range) {
        Vector4f[] corners = new Vector4f[8];
        ScreenBounds bounds = new ScreenBounds();
        for (int i = 0; i < corners.length; i++) {
            float distance = (i & 4) == 0 ? 0.0F : range;
            float radius = aperture + slope * distance;
            Vector3f point = new Vector3f(lens).fma(distance, y)
                    .fma((i & 1) == 0 ? -radius : radius, x)
                    .fma((i & 2) == 0 ? -radius : radius, z);
            Vector4f clip = projection.transform(new Vector4f(point, 1.0F));
            corners[i] = clip;
            if (clip.z + clip.w >= 0.0F) {
                bounds.include(clip);
            }
        }
        // Clip edges to the near plane before perspective division when the camera is in the beam.
        for (int[] edge : BOUNDS_EDGES) {
            Vector4f a = corners[edge[0]];
            Vector4f b = corners[edge[1]];
            float aSide = a.z + a.w;
            float bSide = b.z + b.w;
            if ((aSide >= 0.0F) != (bSide >= 0.0F)) {
                bounds.include(new Vector4f(a).lerp(b, aSide / (aSide - bSide)));
            }
        }
        bounds.left = Math.max(-1.0F, bounds.left);
        bounds.right = Math.min(1.0F, bounds.right);
        bounds.bottom = Math.max(-1.0F, bounds.bottom);
        bounds.top = Math.min(1.0F, bounds.top);
        return bounds.left < bounds.right && bounds.bottom < bounds.top ? bounds : null;
    }

    private static ShadowGrid sampleShadows(Level level, BlockPos fixture, Direction facing, Vec3 lens,
                                            Vec3 x, Vec3 aim, Vec3 z, float aperture, float slope,
                                            int range, int angle, long tick) {
        Vec3 mountNormal = Vec3.atLowerCornerOf(facing.getNormal());
        float[] depths = new float[1 + SHADOW_RINGS * SHADOW_SECTORS];
        depths[0] = clippedDepth(level, fixture, lens, aim, mountNormal, range);
        float maxDepth = depths[0];
        for (int ring = 1; ring <= SHADOW_RINGS; ring++) {
            double radius = (double) ring / SHADOW_RINGS;
            for (int sector = 0; sector < SHADOW_SECTORS; sector++) {
                double azimuth = sector * (2.0D * Math.PI / SHADOW_SECTORS);
                Vec3 radial = x.scale(radius * Math.cos(azimuth)).add(z.scale(radius * Math.sin(azimuth)));
                Vec3 ray = aim.add(radial.scale(slope));
                Vec3 origin = lens.add(radial.scale(aperture));
                float depth = clippedDepth(level, fixture, origin, ray, mountNormal, range);
                depths[1 + (ring - 1) * SHADOW_SECTORS + sector] = depth;
                maxDepth = Math.max(maxDepth, depth);
            }
        }
        return new ShadowGrid(aim, x, facing, angle, range, tick, maxDepth, depths);
    }

    private static float clippedDepth(Level level, BlockPos fixture, Vec3 from, Vec3 ray, Vec3 mountNormal, int range) {
        if (ray.dot(mountNormal) < 0.08D) {
            return 0.0F;
        }
        double length = ray.length();
        Vec3 to = from.add(ray.scale(range / length));
        double hitDistance = BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
            if (pos.equals(fixture)) {
                return null;
            }
            if (!world.hasChunkAt(pos)) {
                return Math.clamp(from.distanceTo(Vec3.atCenterOf(pos)) - 1.0D, 0.0D, range);
            }
            BlockState block = world.getBlockState(pos);
            if (block.isAir()) {
                return null;
            }
            BlockHitResult hit = block.getCollisionShape(world, pos).clip(from, to, pos);
            return hit == null ? null : Math.max(0.0D, from.distanceTo(hit.getLocation()) - 0.02D);
        }, world -> (double) range);
        return (float) (hitDistance / length);
    }

    private static void drawVolume(BeamDraw draw) {
        shader.safeGetUniform("CameraInBeam").set(draw.cameraInBeam());
        shader.safeGetUniform("AxisX").set(draw.axisX());
        shader.safeGetUniform("AxisY").set(draw.axisY());
        shader.safeGetUniform("AxisZ").set(draw.axisZ());
        shader.safeGetUniform("BeamGeometry").set(draw.aperture(), draw.slope(), (float) draw.range(), draw.maxDepth());
        shader.safeGetUniform("LightTint").set(((draw.color() >>> 16) & 255) / 255.0F,
                ((draw.color() >>> 8) & 255) / 255.0F, (draw.color() & 255) / 255.0F, draw.brightness());
        shader.safeGetUniform("ShadowDepths").set(draw.depths());

        ScreenBounds bounds = draw.bounds();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        buffer.addVertex(bounds.left, bounds.bottom, 0);
        buffer.addVertex(bounds.right, bounds.bottom, 0);
        buffer.addVertex(bounds.right, bounds.top, 0);
        buffer.addVertex(bounds.left, bounds.top, 0);
        shader.apply();
        try {
            BufferUploader.draw(buffer.buildOrThrow());
        } finally {
            shader.clear();
        }
    }

    private record Beam(LightFixtureBlockEntity fixture, Vec3 aim, int color, float brightness) {
    }

    private record ShadowGrid(Vec3 aim, Vec3 axisX, Direction facing, int angle, int range,
                              long tick, float maxDepth, float[] depths) {
    }

    private record BeamDraw(int color, float brightness, float aperture, float slope, int range,
                            float maxDepth, float[] depths, Vector3f cameraInBeam,
                            Vector3f axisX, Vector3f axisY, Vector3f axisZ, ScreenBounds bounds, double distanceSquared) {
    }

    private static final class ScreenBounds {
        private float left = Float.POSITIVE_INFINITY;
        private float right = Float.NEGATIVE_INFINITY;
        private float bottom = Float.POSITIVE_INFINITY;
        private float top = Float.NEGATIVE_INFINITY;

        void include(Vector4f clip) {
            if (clip.w <= 0.0F) {
                return;
            }
            float x = clip.x / clip.w;
            float y = clip.y / clip.w;
            left = Math.min(left, x);
            right = Math.max(right, x);
            bottom = Math.min(bottom, y);
            top = Math.max(top, y);
        }
    }
}
