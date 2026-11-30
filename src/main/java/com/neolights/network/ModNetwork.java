package com.neolights.network;

import com.neolights.NeoLightsMod;
import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.block.MotionSensorBlockEntity;
import com.neolights.block.WallControllerBlockEntity;
import com.neolights.data.BeamColor;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.FixtureKind;
import com.neolights.data.ScenePreset;
import com.neolights.shortcut.LightingShortcut;
import com.neolights.shortcut.ShortcutExecutor;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = NeoLightsMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class ModNetwork {
    // Wall Controller actions
    public static final int ACTION_UPDATE_STATE = 0;
    public static final int ACTION_APPLY_PRESET = 1;
    public static final int ACTION_SCAN_NEARBY = 2;
    public static final int ACTION_LOAD_TEMPLATE = 3;
    public static final int ACTION_AUTO_GROUP = 4;
    public static final int ACTION_CLEAR_BINDINGS = 5;

    // Fixture controls
    public static final int FIXTURE_SET_ANGLES = 0;
    public static final int FIXTURE_SET_POWER = 1;
    public static final int FIXTURE_CYCLE_COLOR = 2;
    public static final int FIXTURE_SET_GROUP = 3;
    public static final int FIXTURE_DETACH = 4;
    public static final int FIXTURE_SET_BRIGHTNESS = 5;
    public static final int FIXTURE_SET_BEAM_ANGLE = 6;

    // Shortcut Studio actions
    public static final int SHORTCUT_OPEN_STUDIO = 0;
    public static final int SHORTCUT_SAVE_SLOT = 1;
    public static final int SHORTCUT_RUN_SLOT = 2;
    public static final int SHORTCUT_STOP = 3;
    public static final int SHORTCUT_RESET_SLOT = 4;
    public static final int SHORTCUT_RETURN_MAIN = 5;
    public static final int SHORTCUT_POLL_STATUS = 6;

    private static volatile ClientPacketHandler clientHandler;

    private ModNetwork() {
    }

    public static void setClientHandler(ClientPacketHandler handler) {
        clientHandler = handler;
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("5");
        registrar.playToClient(OpenControllerGuiPayload.TYPE, OpenControllerGuiPayload.STREAM_CODEC, OpenControllerGuiPayload::handle);
        registrar.playToServer(ControllerActionPayload.TYPE, ControllerActionPayload.STREAM_CODEC, ControllerActionPayload::handle);
        registrar.playToClient(OpenFixtureGuiPayload.TYPE, OpenFixtureGuiPayload.STREAM_CODEC, OpenFixtureGuiPayload::handle);
        registrar.playToServer(FixtureActionPayload.TYPE, FixtureActionPayload.STREAM_CODEC, FixtureActionPayload::handle);
        registrar.playToClient(OpenShortcutGuiPayload.TYPE, OpenShortcutGuiPayload.STREAM_CODEC, OpenShortcutGuiPayload::handle);
        registrar.playToServer(ShortcutActionPayload.TYPE, ShortcutActionPayload.STREAM_CODEC, ShortcutActionPayload::handle);
        registrar.playToClient(OpenSensorGuiPayload.TYPE, OpenSensorGuiPayload.STREAM_CODEC, OpenSensorGuiPayload::handle);
        registrar.playToServer(SensorActionPayload.TYPE, SensorActionPayload.STREAM_CODEC, SensorActionPayload::handle);
    }

    public record OpenControllerGuiPayload(BlockPos pos, ControllerStateSnapshot state) implements CustomPacketPayload {
        public static final Type<OpenControllerGuiPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "open_controller_gui"));
        public static final StreamCodec<ByteBuf, OpenControllerGuiPayload> STREAM_CODEC = StreamCodec.of(
                OpenControllerGuiPayload::encode,
                OpenControllerGuiPayload::decode
        );

        private static void encode(ByteBuf raw, OpenControllerGuiPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            p.state.writeBuf(buf);
        }

        private static OpenControllerGuiPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new OpenControllerGuiPayload(buf.readBlockPos(), ControllerStateSnapshot.readBuf(buf));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenControllerGuiPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                ClientPacketHandler h = clientHandler;
                if (h != null) {
                    h.onOpenControllerGui(payload.pos(), payload.state());
                }
            });
        }
    }

    public record ControllerActionPayload(
            BlockPos pos,
            int actionType,
            int intArg,
            ControllerStateSnapshot updatedState
    ) implements CustomPacketPayload {
        public static final Type<ControllerActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "controller_action"));
        public static final StreamCodec<ByteBuf, ControllerActionPayload> STREAM_CODEC = StreamCodec.of(
                ControllerActionPayload::encode,
                ControllerActionPayload::decode
        );

        public static ControllerActionPayload updateState(BlockPos pos, ControllerStateSnapshot state) {
            return new ControllerActionPayload(pos, ACTION_UPDATE_STATE, 0, state);
        }

        public static ControllerActionPayload applyPreset(BlockPos pos, ScenePreset preset) {
            return new ControllerActionPayload(pos, ACTION_APPLY_PRESET, preset.ordinal(), ControllerStateSnapshot.createDefault());
        }

        public static ControllerActionPayload scanNearby(BlockPos pos, int radius) {
            return new ControllerActionPayload(pos, ACTION_SCAN_NEARBY, radius, ControllerStateSnapshot.createDefault());
        }

        public static ControllerActionPayload loadTemplate(BlockPos pos, int templateId, boolean runNow) {
            int packed = (templateId & 0xFF) | (runNow ? 0x100 : 0);
            return new ControllerActionPayload(pos, ACTION_LOAD_TEMPLATE, packed, ControllerStateSnapshot.createDefault());
        }

        public static ControllerActionPayload autoAssignGroups(BlockPos pos) {
            return new ControllerActionPayload(pos, ACTION_AUTO_GROUP, 0, ControllerStateSnapshot.createDefault());
        }

        public static ControllerActionPayload clearBindings(BlockPos pos) {
            return new ControllerActionPayload(pos, ACTION_CLEAR_BINDINGS, 0, ControllerStateSnapshot.createDefault());
        }

        private static void encode(ByteBuf raw, ControllerActionPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            buf.writeVarInt(p.actionType);
            buf.writeVarInt(p.intArg);
            p.updatedState.writeBuf(buf);
        }

        private static ControllerActionPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new ControllerActionPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    ControllerStateSnapshot.readBuf(buf)
            );
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(ControllerActionPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel serverLevel)) {
                    return;
                }
                if (!serverLevel.isLoaded(payload.pos) || player.distanceToSqr(payload.pos.getCenter()) > 128.0D * 128.0D) {
                    return;
                }
                if (!(serverLevel.getBlockEntity(payload.pos) instanceof WallControllerBlockEntity ctrl)) {
                    return;
                }

                switch (payload.actionType) {
                    case ACTION_UPDATE_STATE -> ctrl.applyUpdatedSnapshot(serverLevel, payload.updatedState);
                    case ACTION_APPLY_PRESET -> {
                        ScenePreset preset = ScenePreset.fromOrdinal(payload.intArg);
                        ctrl.applyScenePreset(serverLevel, preset);
                        serverLevel.playSound(null, payload.pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.55F, 1.2F);
                    }
                    case ACTION_SCAN_NEARBY -> {
                        int radius = Math.clamp(payload.intArg, 8, 96);
                        int newly = ctrl.scanAndBindNearby(serverLevel, radius);
                        ControllerStateSnapshot snapAfter = ctrl.createSnapshot(serverLevel);
                        serverLevel.playSound(null, payload.pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.5F, 1.4F);
                        player.displayClientMessage(Component.literal(
                                "§a📡 扫描完成 (" + radius + "格): 新增 §e" + newly + " §a盏，共管控 §b" + snapAfter.totalCount() + " §a盏灯具"),
                                true);
                    }
                    case ACTION_LOAD_TEMPLATE -> {
                        int tid = payload.intArg & 0xFF;
                        boolean runNow = (payload.intArg & 0x100) != 0;
                        ctrl.applyProgramTemplate(serverLevel, tid, runNow);
                        serverLevel.playSound(null, payload.pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.5F, 1.35F);
                    }
                    case ACTION_AUTO_GROUP -> {
                        int count = ctrl.autoAssignGroupsByPosition(serverLevel);
                        serverLevel.playSound(null, payload.pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, 1.3F);
                        player.displayClientMessage(Component.literal(
                                "§a✔ 已按空间顺序为 §e" + count + " §a盏灯具自动分配 1~4 联动编组"), true);
                    }
                    case ACTION_CLEAR_BINDINGS -> {
                        int cleared = ctrl.clearAllBindings(serverLevel);
                        serverLevel.playSound(null, payload.pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.6F, 0.75F);
                        player.displayClientMessage(Component.literal(
                                "§e🗑 已清空该总控的 §f" + cleared + " §e盏绑定灯具，现可用【灯光配对控具】手动分组绑定"), true);
                    }
                    default -> {
                    }
                }

                PacketDistributor.sendToPlayer(player, new OpenControllerGuiPayload(payload.pos, ctrl.createSnapshot(serverLevel)));
            });
        }
    }

    /** Server -> client: opens the local controls for a mounted or standalone fixture. */
    public record OpenFixtureGuiPayload(
            BlockPos pos, FixtureKind kind, boolean gimbal, boolean enabled,
            int brightness, int beamAngle, float yawDeg, float pitchDeg, int groupId, BeamColor color
    ) implements CustomPacketPayload {
        public static final Type<OpenFixtureGuiPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "open_fixture_gui"));
        public static final StreamCodec<ByteBuf, OpenFixtureGuiPayload> STREAM_CODEC = StreamCodec.of(
                OpenFixtureGuiPayload::encode, OpenFixtureGuiPayload::decode
        );

        public static OpenFixtureGuiPayload fromEntity(LightFixtureBlockEntity be) {
            return new OpenFixtureGuiPayload(be.getBlockPos(), be.getKind(), be.isGimbalMount(), be.isEnabled(),
                    be.getBrightness(), be.getBeamAngle(), be.getBaseYaw(), be.getBasePitch(),
                    be.getGroupId(), be.getBeamColor());
        }

        private static void encode(ByteBuf raw, OpenFixtureGuiPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            buf.writeEnum(p.kind);
            buf.writeBoolean(p.gimbal);
            buf.writeBoolean(p.enabled);
            buf.writeVarInt(p.brightness);
            buf.writeVarInt(p.beamAngle);
            buf.writeFloat(p.yawDeg);
            buf.writeFloat(p.pitchDeg);
            buf.writeVarInt(p.groupId);
            buf.writeEnum(p.color);
        }

        private static OpenFixtureGuiPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new OpenFixtureGuiPayload(buf.readBlockPos(), buf.readEnum(FixtureKind.class),
                    buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(),
                    buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readEnum(BeamColor.class));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenFixtureGuiPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                ClientPacketHandler h = clientHandler;
                if (h != null) {
                    h.onOpenFixtureGui(payload);
                }
            });
        }
    }

    /** Client -> server: changes one setting on a nearby fixture. */
    public record FixtureActionPayload(BlockPos pos, int action, float yawDeg, float pitchDeg, int intArg)
            implements CustomPacketPayload {
        public static final Type<FixtureActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "fixture_action"));
        public static final StreamCodec<ByteBuf, FixtureActionPayload> STREAM_CODEC = StreamCodec.of(
                FixtureActionPayload::encode, FixtureActionPayload::decode
        );

        public static FixtureActionPayload setAngles(BlockPos pos, float yaw, float pitch) {
            return new FixtureActionPayload(pos, FIXTURE_SET_ANGLES, yaw, pitch, 0);
        }

        public static FixtureActionPayload simple(BlockPos pos, int action, int intArg) {
            return new FixtureActionPayload(pos, action, 0.0F, 0.0F, intArg);
        }

        private static void encode(ByteBuf raw, FixtureActionPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            buf.writeVarInt(p.action);
            buf.writeFloat(p.yawDeg);
            buf.writeFloat(p.pitchDeg);
            buf.writeVarInt(p.intArg);
        }

        private static FixtureActionPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new FixtureActionPayload(buf.readBlockPos(), buf.readVarInt(),
                    buf.readFloat(), buf.readFloat(), buf.readVarInt());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(FixtureActionPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || player.isSpectator()
                        || !(player.level() instanceof ServerLevel level)
                        || !level.isLoaded(payload.pos) || !player.canInteractWithBlock(payload.pos, 1.0D)
                        || !(level.getBlockEntity(payload.pos) instanceof LightFixtureBlockEntity be)
                        || !be.hasFixture()) {
                    return;
                }

                switch (payload.action) {
                    case FIXTURE_SET_POWER -> be.setLocalPower(level, payload.intArg != 0);
                    case FIXTURE_SET_BRIGHTNESS -> be.setLocalBrightness(payload.intArg);
                    case FIXTURE_SET_BEAM_ANGLE -> be.setBeamAngle(payload.intArg);
                    case FIXTURE_CYCLE_COLOR -> {
                        if (be.getKind() == FixtureKind.SPOTLIGHT) {
                            be.cycleBeamColor();
                        }
                    }
                    case FIXTURE_SET_ANGLES -> {
                        if (be.isGimbalMount() && Float.isFinite(payload.yawDeg) && Float.isFinite(payload.pitchDeg)) {
                            be.setGimbalAngles(level, payload.yawDeg, payload.pitchDeg);
                        }
                    }
                    case FIXTURE_SET_GROUP -> {
                        if (be.isGimbalMount()) {
                            be.setGroupId(payload.intArg);
                        }
                    }
                    case FIXTURE_DETACH -> {
                        if (be.isGimbalMount()) {
                            detach(level, player, be);
                        }
                    }
                    default -> {
                    }
                }
            });
        }

        private static void detach(ServerLevel level, ServerPlayer player, LightFixtureBlockEntity be) {
            BlockPos pos = be.getBlockPos();
            ItemStack removed = be.removeGimbalFixture(level);
            if (!removed.isEmpty() && !player.getAbilities().instabuild && !player.getInventory().add(removed)) {
                Containers.dropItemStack(level, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, removed);
            }
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.65F, 1.2F);
        }
    }

    /**
     * Server -> Client: Opens or live-refreshes the Apple Shortcuts-style Lighting Programming Studio.
     */
    public record OpenShortcutGuiPayload(
            BlockPos pos,
            java.util.List<LightingShortcut> slots,
            int activeSlot,
            boolean running,
            int activeCardIndex,
            int waitRemaining,
            int waitTotal,
            int boundCount
    ) implements CustomPacketPayload {
        public static final Type<OpenShortcutGuiPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "open_shortcut_gui"));
        public static final StreamCodec<ByteBuf, OpenShortcutGuiPayload> STREAM_CODEC = StreamCodec.of(
                OpenShortcutGuiPayload::encode,
                OpenShortcutGuiPayload::decode
        );

        public static OpenShortcutGuiPayload fromController(WallControllerBlockEntity ctrl, ServerLevel level) {
            ShortcutExecutor exec = ctrl.getShortcutExecutor();
            return new OpenShortcutGuiPayload(
                    ctrl.getBlockPos(),
                    ctrl.getShortcuts(),
                    exec.getActiveSlot(),
                    exec.isRunning(),
                    exec.getActiveCardIndex(),
                    exec.getWaitRemaining(),
                    exec.getWaitTotal(),
                    ctrl.createSnapshot(level).totalCount()
            );
        }

        private static void encode(ByteBuf raw, OpenShortcutGuiPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            int n = Math.min(p.slots.size(), LightingShortcut.SLOT_COUNT);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                p.slots.get(i).writeBuf(buf);
            }
            buf.writeVarInt(p.activeSlot);
            buf.writeBoolean(p.running);
            buf.writeVarInt(p.activeCardIndex);
            buf.writeVarInt(p.waitRemaining);
            buf.writeVarInt(p.waitTotal);
            buf.writeVarInt(p.boundCount);
        }

        private static OpenShortcutGuiPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            BlockPos pos = buf.readBlockPos();
            int n = Math.min(buf.readVarInt(), LightingShortcut.SLOT_COUNT);
            java.util.List<LightingShortcut> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(LightingShortcut.readBuf(buf));
            }
            while (list.size() < LightingShortcut.SLOT_COUNT) {
                list.add(LightingShortcut.fromSlotTemplate(list.size()));
            }
            return new OpenShortcutGuiPayload(
                    pos, list,
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt()
            );
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenShortcutGuiPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                ClientPacketHandler h = clientHandler;
                if (h != null) {
                    h.onOpenShortcutGui(payload);
                }
            });
        }
    }

    /**
     * Client -> Server: Saves, runs, stops, resets, or opens the Apple Shortcuts studio.
     */
    public record ShortcutActionPayload(
            BlockPos pos,
            int action,
            int slotIndex,
            LightingShortcut shortcutData
    ) implements CustomPacketPayload {
        public static final Type<ShortcutActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "shortcut_action"));
        public static final StreamCodec<ByteBuf, ShortcutActionPayload> STREAM_CODEC = StreamCodec.of(
                ShortcutActionPayload::encode,
                ShortcutActionPayload::decode
        );

        public static ShortcutActionPayload simple(BlockPos pos, int action, int slotIndex) {
            return new ShortcutActionPayload(pos, action, slotIndex, LightingShortcut.presetRainbowWave());
        }

        public static ShortcutActionPayload saveSlot(BlockPos pos, int slotIndex, LightingShortcut sc) {
            return new ShortcutActionPayload(pos, SHORTCUT_SAVE_SLOT, slotIndex, sc);
        }

        private static void encode(ByteBuf raw, ShortcutActionPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            buf.writeVarInt(p.action);
            buf.writeVarInt(p.slotIndex);
            p.shortcutData.writeBuf(buf);
        }

        private static ShortcutActionPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new ShortcutActionPayload(
                    buf.readBlockPos(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    LightingShortcut.readBuf(buf)
            );
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(ShortcutActionPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel serverLevel)) {
                    return;
                }
                if (!serverLevel.isLoaded(payload.pos) || player.distanceToSqr(payload.pos.getCenter()) > 128.0D * 128.0D) {
                    return;
                }
                if (!(serverLevel.getBlockEntity(payload.pos) instanceof WallControllerBlockEntity ctrl)) {
                    return;
                }

                switch (payload.action) {
                    case SHORTCUT_SAVE_SLOT -> ctrl.saveShortcutSlot(serverLevel, payload.slotIndex, payload.shortcutData);
                    case SHORTCUT_RUN_SLOT -> {
                        ctrl.startShortcutSlot(serverLevel, payload.slotIndex);
                        serverLevel.playSound(null, payload.pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.5F, 1.4F);
                    }
                    case SHORTCUT_STOP -> {
                        ctrl.stopShortcut(serverLevel);
                        serverLevel.playSound(null, payload.pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, 0.85F);
                    }
                    case SHORTCUT_RESET_SLOT -> {
                        ctrl.resetShortcutTemplate(serverLevel, payload.slotIndex);
                        serverLevel.playSound(null, payload.pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, 1.2F);
                    }
                    case SHORTCUT_RETURN_MAIN -> {
                        PacketDistributor.sendToPlayer(player, new OpenControllerGuiPayload(payload.pos, ctrl.createSnapshot(serverLevel)));
                        return;
                    }
                    default -> {
                    }
                }
                PacketDistributor.sendToPlayer(player, OpenShortcutGuiPayload.fromController(ctrl, serverLevel));
            });
        }
    }

    /**
     * Server -> Client: Opens or refreshes MotionSensorScreen.
     */
    public record OpenSensorGuiPayload(
            BlockPos pos,
            boolean directControlEnabled,
            int detectRadius,
            int holdSeconds,
            boolean triggered,
            int directFixtureCount,
            boolean hasController,
            BlockPos controllerPos
    ) implements CustomPacketPayload {
        public static final Type<OpenSensorGuiPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "open_sensor_gui"));
        public static final StreamCodec<ByteBuf, OpenSensorGuiPayload> STREAM_CODEC = StreamCodec.of(
                OpenSensorGuiPayload::encode,
                OpenSensorGuiPayload::decode
        );

        public static OpenSensorGuiPayload fromEntity(MotionSensorBlockEntity be) {
            BlockPos ctrl = be.getControllerPos();
            return new OpenSensorGuiPayload(
                    be.getBlockPos(),
                    be.isDirectControlEnabled(),
                    be.getDetectRadius(),
                    be.getHoldSeconds(),
                    be.isTriggered(),
                    be.getDirectFixtures().size(),
                    ctrl != null,
                    ctrl == null ? BlockPos.ZERO : ctrl
            );
        }

        private static void encode(ByteBuf raw, OpenSensorGuiPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            buf.writeBoolean(p.directControlEnabled);
            buf.writeVarInt(p.detectRadius);
            buf.writeVarInt(p.holdSeconds);
            buf.writeBoolean(p.triggered);
            buf.writeVarInt(p.directFixtureCount);
            buf.writeBoolean(p.hasController);
            buf.writeBlockPos(p.controllerPos);
        }

        private static OpenSensorGuiPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new OpenSensorGuiPayload(
                    buf.readBlockPos(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBlockPos()
            );
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(OpenSensorGuiPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                ClientPacketHandler h = clientHandler;
                if (h != null) {
                    h.onOpenSensorGui(payload);
                }
            });
        }
    }

    /**
     * Client -> Server: Updates MotionSensor settings or clears direct fixture bindings.
     */
    public record SensorActionPayload(
            BlockPos pos,
            boolean clearDirect,
            boolean directControlEnabled,
            int detectRadius,
            int holdSeconds
    ) implements CustomPacketPayload {
        public static final Type<SensorActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(NeoLightsMod.MOD_ID, "sensor_action"));
        public static final StreamCodec<ByteBuf, SensorActionPayload> STREAM_CODEC = StreamCodec.of(
                SensorActionPayload::encode,
                SensorActionPayload::decode
        );

        private static void encode(ByteBuf raw, SensorActionPayload p) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeBlockPos(p.pos);
            buf.writeBoolean(p.clearDirect);
            buf.writeBoolean(p.directControlEnabled);
            buf.writeVarInt(p.detectRadius);
            buf.writeVarInt(p.holdSeconds);
        }

        private static SensorActionPayload decode(ByteBuf raw) {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            return new SensorActionPayload(
                    buf.readBlockPos(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt()
            );
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(SensorActionPayload payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel serverLevel)) {
                    return;
                }
                if (!serverLevel.isLoaded(payload.pos) || player.distanceToSqr(payload.pos.getCenter()) > 96.0D * 96.0D) {
                    return;
                }
                if (!(serverLevel.getBlockEntity(payload.pos) instanceof MotionSensorBlockEntity sensor)) {
                    return;
                }
                if (payload.clearDirect) {
                    sensor.clearDirectFixtures();
                } else {
                    sensor.updateSettings(serverLevel, payload.directControlEnabled, payload.detectRadius, payload.holdSeconds);
                }
                PacketDistributor.sendToPlayer(player, OpenSensorGuiPayload.fromEntity(sensor));
            });
        }
    }
}
