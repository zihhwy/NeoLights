package com.neolights.block;

import com.neolights.data.BeamColor;
import com.neolights.data.FixtureKind;
import com.neolights.registry.ModRegistries;
import com.neolights.server.LightFieldEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * BlockEntity for all 5 NeoLights architectural luminaires.
 * Maintains projected invisible AirLightNodeBlock positions, brightness, range, volumetric beam toggle & color,
 * and optional binding to a WallMasterControllerBlockEntity.
 */
public class LightFixtureBlockEntity extends BlockEntity {
    private boolean enabled = true;
    private int brightness = 15;
    private int range = 28;
    private boolean showVolumetricBeam = true;
    private BeamColor beamColor = BeamColor.COOL_WHITE;
    @Nullable
    private BlockPos controllerPos = null;

    private final List<BlockPos> projectedNodes = new ArrayList<>();
    private boolean needsInitialProjection = true;
    private int healTicker = 0;

    public LightFixtureBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistries.LIGHT_FIXTURE_BE.get(), pos, state);
        if (state.getBlock() instanceof LightFixtureBlock fb) {
            FixtureKind k = fb.getKind();
            this.brightness = k.defaultBrightness();
            this.range = k.defaultRange();
        }
    }

    public FixtureKind getKind() {
        if (getBlockState().getBlock() instanceof LightFixtureBlock fb) {
            return fb.getKind();
        }
        return FixtureKind.PANEL_LIGHT;
    }

    public Direction getFacing() {
        BlockState bs = getBlockState();
        return bs.hasProperty(LightFixtureBlock.FACING) ? bs.getValue(LightFixtureBlock.FACING) : Direction.DOWN;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getBrightness() {
        return brightness;
    }

    public int getRange() {
        return range;
    }

    public boolean isShowVolumetricBeam() {
        return showVolumetricBeam;
    }

    public BeamColor getBeamColor() {
        return beamColor;
    }

    @Nullable
    public BlockPos getControllerPos() {
        return controllerPos;
    }

    public void setControllerPos(@Nullable BlockPos pos) {
        this.controllerPos = pos == null ? null : pos.immutable();
        this.setChanged();
        if (this.level instanceof ServerLevel sl) {
            sl.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    public void applyCircuitState(boolean on, int newBrightness, int newRange,
                                  boolean volumetricBeam, @Nullable BeamColor overrideColor) {
        FixtureKind k = getKind();
        int clampedB = Mth.clamp(newBrightness, 1, 15);
        int clampedR = Mth.clamp(newRange, 1, k.maxRange());
        BeamColor nextCol = overrideColor == null ? this.beamColor : overrideColor;

        boolean changed = (this.enabled != on)
                || (this.brightness != clampedB)
                || (this.range != clampedR)
                || (this.showVolumetricBeam != volumetricBeam)
                || (this.beamColor != nextCol);

        this.enabled = on;
        this.brightness = clampedB;
        this.range = clampedR;
        this.showVolumetricBeam = volumetricBeam;
        this.beamColor = nextCol;

        if (changed && this.level instanceof ServerLevel serverLevel) {
            refreshLightField(serverLevel);
        } else {
            this.setChanged();
        }
    }

    public void togglePower() {
        applyCircuitState(!this.enabled, this.brightness, this.range, this.showVolumetricBeam, this.beamColor);
    }

    public BeamColor cycleBeamColor() {
        BeamColor next = this.beamColor.next();
        this.beamColor = next;
        this.setChanged();
        if (this.level instanceof ServerLevel sl) {
            sl.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
        return next;
    }

    public void refreshLightField(ServerLevel serverLevel) {
        LightFieldEngine.clearNodes(serverLevel, this.projectedNodes);
        this.projectedNodes.clear();

        BlockState bs = getBlockState();
        if (bs.hasProperty(LightFixtureBlock.LIT) && bs.getValue(LightFixtureBlock.LIT) != this.enabled) {
            bs = bs.setValue(LightFixtureBlock.LIT, this.enabled);
            serverLevel.setBlock(this.worldPosition, bs, Block.UPDATE_ALL);
        }

        if (this.enabled) {
            List<BlockPos> placed = LightFieldEngine.projectLightField(
                    serverLevel, this.worldPosition, getFacing(), getKind(), true, this.brightness, this.range
            );
            this.projectedNodes.addAll(placed);
        }

        this.setChanged();
        serverLevel.sendBlockUpdated(this.worldPosition, bs, bs, Block.UPDATE_ALL);
    }

    public void onBroken(ServerLevel serverLevel) {
        LightFieldEngine.clearNodes(serverLevel, this.projectedNodes);
        this.projectedNodes.clear();
        if (this.controllerPos != null && serverLevel.isLoaded(this.controllerPos)
                && serverLevel.getBlockEntity(this.controllerPos) instanceof WallControllerBlockEntity ctrl) {
            ctrl.unregisterFixture(this.worldPosition);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LightFixtureBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (be.needsInitialProjection) {
            be.needsInitialProjection = false;
            be.refreshLightField(serverLevel);
            return;
        }
        // Calm self-healing check every 60 ticks (3s) so overlapping lights restore shared air nodes if a neighbor turns off
        if (be.enabled && !be.projectedNodes.isEmpty()) {
            be.healTicker++;
            if (be.healTicker >= 60) {
                be.healTicker = 0;
                Block nodeBlock = ModRegistries.LIGHT_NODE_BLOCK.get();
                for (BlockPos np : be.projectedNodes) {
                    if (serverLevel.isLoaded(np) && serverLevel.getBlockState(np).isAir()) {
                        serverLevel.setBlock(np,
                                nodeBlock.defaultBlockState().setValue(AirLightNodeBlock.LEVEL, Mth.clamp(be.brightness, 1, 15)),
                                Block.UPDATE_ALL);
                    }
                }
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Enabled", enabled);
        tag.putInt("Brightness", brightness);
        tag.putInt("Range", range);
        tag.putBoolean("VolumetricBeam", showVolumetricBeam);
        tag.putString("BeamColor", beamColor.name());
        if (controllerPos != null) {
            tag.putBoolean("HasCtrl", true);
            tag.putInt("CtrlX", controllerPos.getX());
            tag.putInt("CtrlY", controllerPos.getY());
            tag.putInt("CtrlZ", controllerPos.getZ());
        } else {
            tag.putBoolean("HasCtrl", false);
        }
        ListTag list = new ListTag();
        for (BlockPos p : projectedNodes) {
            CompoundTag pt = new CompoundTag();
            pt.putInt("X", p.getX());
            pt.putInt("Y", p.getY());
            pt.putInt("Z", p.getZ());
            list.add(pt);
        }
        tag.put("Nodes", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
        this.brightness = tag.contains("Brightness") ? Mth.clamp(tag.getInt("Brightness"), 1, 15) : 15;
        this.range = tag.contains("Range") ? Mth.clamp(tag.getInt("Range"), 1, 56) : 28;
        this.showVolumetricBeam = !tag.contains("VolumetricBeam") || tag.getBoolean("VolumetricBeam");
        this.beamColor = BeamColor.fromName(tag.getString("BeamColor"));
        if (tag.getBoolean("HasCtrl")) {
            this.controllerPos = new BlockPos(tag.getInt("CtrlX"), tag.getInt("CtrlY"), tag.getInt("CtrlZ"));
        } else {
            this.controllerPos = null;
        }
        this.projectedNodes.clear();
        if (tag.contains("Nodes", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Nodes", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag pt = list.getCompound(i);
                this.projectedNodes.add(new BlockPos(pt.getInt("X"), pt.getInt("Y"), pt.getInt("Z")));
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putBoolean("Enabled", enabled);
        tag.putInt("Brightness", brightness);
        tag.putInt("Range", range);
        tag.putBoolean("VolumetricBeam", showVolumetricBeam);
        tag.putString("BeamColor", beamColor.name());
        if (controllerPos != null) {
            tag.putBoolean("HasCtrl", true);
            tag.putInt("CtrlX", controllerPos.getX());
            tag.putInt("CtrlY", controllerPos.getY());
            tag.putInt("CtrlZ", controllerPos.getZ());
        }
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
