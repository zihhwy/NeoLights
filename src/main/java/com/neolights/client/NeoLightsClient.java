package com.neolights.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.neolights.NeoLightsMod;
import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.block.MotionSensorBlockEntity;
import com.neolights.block.WallControllerBlockEntity;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.FixtureCategory;
import com.neolights.item.LightLinkerItem;
import com.neolights.network.ClientPacketHandler;
import com.neolights.network.ModNetwork;
import com.neolights.registry.ModRegistries;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

@Mod(value = NeoLightsMod.MOD_ID, dist = Dist.CLIENT)
public final class NeoLightsClient {
    public NeoLightsClient(IEventBus modEventBus) {
        modEventBus.addListener(NeoLightsClient::onClientSetup);
        modEventBus.addListener(NeoLightsClient::onRegisterRenderers);
        NeoForge.EVENT_BUS.addListener(NeoLightsClient::onRenderLevelStage);
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        ModNetwork.setClientHandler(new ClientPacketHandler() {
            @Override
            public void onOpenControllerGui(BlockPos pos, ControllerStateSnapshot state) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen instanceof WallControllerScreen existing && existing.getControllerPos().equals(pos)) {
                    existing.updateFromServer(state);
                } else {
                    mc.setScreen(new WallControllerScreen(pos, state));
                }
            }

            @Override
            public void onOpenGimbalGui(ModNetwork.OpenGimbalGuiPayload payload) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen instanceof SwivelMountScreen existing && existing.getMountPos().equals(payload.pos())) {
                    existing.updateFromServer(payload);
                } else {
                    mc.setScreen(new SwivelMountScreen(payload));
                }
            }

            @Override
            public void onOpenShortcutGui(ModNetwork.OpenShortcutGuiPayload payload) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen instanceof ShortcutEditorScreen existing && existing.getControllerPos().equals(payload.pos())) {
                    existing.updateFromServer(payload);
                } else {
                    mc.setScreen(new ShortcutEditorScreen(payload));
                }
            }

            @Override
            public void onOpenSensorGui(ModNetwork.OpenSensorGuiPayload payload) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen instanceof MotionSensorScreen existing && existing.getSensorPos().equals(payload.pos())) {
                    existing.updateFromServer(payload);
                } else {
                    mc.setScreen(new MotionSensorScreen(payload));
                }
            }
        });
    }

    private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModRegistries.LIGHT_FIXTURE_BE.get(), LightFixtureRenderer::new);
    }

    private static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) {
            return;
        }

        ItemStack held = findHeldLinker(player);
        if (held.isEmpty()) {
            return;
        }

        Vec3 cam = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer lineVc = bufferSource.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f mat = poseStack.last().pose();
        PoseStack.Pose poseEntry = poseStack.last();

        // Laser gimbal aiming line if locked onto a SwivelMountBlock
        BlockPos gimbalPos = LightLinkerItem.getSelectedGimbalPos(held, level);
        if (gimbalPos != null && level.isLoaded(gimbalPos)
                && level.getBlockEntity(gimbalPos) instanceof LightFixtureBlockEntity gbe && gbe.hasFixture()) {
            Vec3 aim = gbe.getClientRenderAimVector(event.getPartialTick().getGameTimeDeltaPartialTick(false));
            float gx = gimbalPos.getX() + 0.5F;
            float gy = gimbalPos.getY() + 0.5F;
            float gz = gimbalPos.getZ() + 0.5F;
            drawLine(lineVc, mat, poseEntry, gx, gy, gz,
                    (float) (gx + aim.x * 16.0D), (float) (gy + aim.y * 16.0D), (float) (gz + aim.z * 16.0D),
                    0xFFE879F9);
        }

        // Direct Motion Sensor -> Fixtures emerald lines
        BlockPos selectedSensorPos = LightLinkerItem.getSelectedSensorPos(held, level);
        if (selectedSensorPos != null && level.isLoaded(selectedSensorPos)
                && level.getBlockEntity(selectedSensorPos) instanceof MotionSensorBlockEntity sensorBe) {
            float sx = selectedSensorPos.getX() + 0.5F;
            float sy = selectedSensorPos.getY() + 0.5F;
            float sz = selectedSensorPos.getZ() + 0.5F;
            for (BlockPos fp : sensorBe.getDirectFixtures()) {
                if (!level.isLoaded(fp)) continue;
                drawLine(lineVc, mat, poseEntry, sx, sy, sz,
                        fp.getX() + 0.5F, fp.getY() + 0.5F, fp.getZ() + 0.5F, 0xFF22C55E);
            }
        }

        // Controller topology lines (fixtures + bound sensors)
        BlockPos selectedCtrlPos = LightLinkerItem.getSelectedControllerPos(held, level);
        if (selectedCtrlPos != null && level.isLoaded(selectedCtrlPos)
                && level.getBlockEntity(selectedCtrlPos) instanceof WallControllerBlockEntity ctrlBe) {
            float cx = selectedCtrlPos.getX() + 0.5F;
            float cy = selectedCtrlPos.getY() + 0.5F;
            float cz = selectedCtrlPos.getZ() + 0.5F;

            for (BlockPos sp : ctrlBe.getBoundSensors()) {
                if (!level.isLoaded(sp)) continue;
                drawLine(lineVc, mat, poseEntry, cx, cy, cz,
                        sp.getX() + 0.5F, sp.getY() + 0.5F, sp.getZ() + 0.5F, 0xFFC084FC);
            }

            for (BlockPos fp : ctrlBe.getBoundFixtures()) {
                if (!level.isLoaded(fp)) continue;
                int color = 0xFF38BDF8;
                if (level.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe) {
                    FixtureCategory cat = fbe.getKind().category();
                    color = switch (cat) {
                        case MAIN_LIGHT -> 0xFF38BDF8;
                        case SPOTLIGHT -> 0xFFFBBF24;
                        case AMBIENT_AISLE -> 0xFF34D399;
                    };
                }
                drawLine(lineVc, mat, poseEntry, cx, cy, cz,
                        fp.getX() + 0.5F, fp.getY() + 0.5F, fp.getZ() + 0.5F, color);
            }
        }

        poseStack.popPose();
        bufferSource.endBatch(RenderType.lines());
    }

    private static ItemStack findHeldLinker(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof LightLinkerItem) return main;
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof LightLinkerItem) return off;
        return ItemStack.EMPTY;
    }

    private static void drawLine(VertexConsumer vc, Matrix4f mat, PoseStack.Pose poseEntry,
                                 float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0e-4F) return;
        float nx = dx / len, ny = dy / len, nz = dz / len;
        int r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
        vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, 230).setNormal(poseEntry, nx, ny, nz);
        vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, 230).setNormal(poseEntry, nx, ny, nz);
    }
}
