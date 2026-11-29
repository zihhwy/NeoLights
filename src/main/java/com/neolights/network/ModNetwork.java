package com.neolights.network;

import com.neolights.NeoLightsMod;
import com.neolights.block.WallControllerBlockEntity;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.ScenePreset;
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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = NeoLightsMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class ModNetwork {
    public static final int ACTION_UPDATE_STATE = 0;
    public static final int ACTION_APPLY_PRESET = 1;
    public static final int ACTION_SCAN_NEARBY = 2;

    private static volatile ClientPacketHandler clientHandler;

    private ModNetwork() {
    }

    public static void setClientHandler(ClientPacketHandler handler) {
        clientHandler = handler;
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(OpenControllerGuiPayload.TYPE, OpenControllerGuiPayload.STREAM_CODEC, OpenControllerGuiPayload::handle);
        registrar.playToServer(ControllerActionPayload.TYPE, ControllerActionPayload.STREAM_CODEC, ControllerActionPayload::handle);
    }

    /**
     * Server -> Client: Opens or live-refreshes the Wall Lighting Controller Screen.
     */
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
            BlockPos pos = buf.readBlockPos();
            ControllerStateSnapshot state = ControllerStateSnapshot.readBuf(buf);
            return new OpenControllerGuiPayload(pos, state);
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

    /**
     * Client -> Server: Updates circuit parameters, triggers a scene preset, or scans nearby fixtures.
     */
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
                if (!(context.player() instanceof ServerPlayer player)) {
                    return;
                }
                if (!(player.level() instanceof ServerLevel serverLevel)) {
                    return;
                }
                if (!serverLevel.isLoaded(payload.pos)
                        || player.distanceToSqr(payload.pos.getCenter()) > 128.0D * 128.0D) {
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
                    default -> {
                    }
                }

                PacketDistributor.sendToPlayer(player, new OpenControllerGuiPayload(payload.pos, ctrl.createSnapshot(serverLevel)));
            });
        }
    }
}
