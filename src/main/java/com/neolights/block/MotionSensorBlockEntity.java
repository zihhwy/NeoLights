package com.neolights.block;

import com.neolights.registry.ModRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * BlockEntity for the Motion Sensor ("人体感应器").
 * Can be linked to a WallControllerBlockEntity (for Shortcut condition/trigger input)
 * AND/OR directly linked to LightFixtures with an independent auto-on/off switch!
 */
public class MotionSensorBlockEntity extends BlockEntity {
    private boolean directControlEnabled = true;
    private int detectRadius = 10;
    private int holdSeconds = 5;
    private boolean triggered = false;
    private int holdTicksRemaining = 0;
    private int scanCooldown = 0;

    @Nullable
    private BlockPos controllerPos = null;
    private final Set<BlockPos> directFixtures = new LinkedHashSet<>();

    public MotionSensorBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistries.MOTION_SENSOR_BE.get(), pos, state);
    }

    public boolean isDirectControlEnabled() {
        return directControlEnabled;
    }

    public int getDetectRadius() {
        return detectRadius;
    }

    public int getHoldSeconds() {
        return holdSeconds;
    }

    public boolean isTriggered() {
        return triggered;
    }

    @Nullable
    public BlockPos getControllerPos() {
        return controllerPos;
    }

    public Set<BlockPos> getDirectFixtures() {
        return Collections.unmodifiableSet(directFixtures);
    }

    public void setControllerPos(@Nullable BlockPos pos) {
        this.controllerPos = pos == null ? null : pos.immutable();
        syncToClients();
    }

    public void updateSettings(ServerLevel serverLevel, boolean directEnabled, int radius, int holdSec) {
        boolean prevDirect = this.directControlEnabled;
        this.directControlEnabled = directEnabled;
        this.detectRadius = Mth.clamp(radius, 2, 32);
        this.holdSeconds = Mth.clamp(holdSec, 0, 60);
        if (this.directControlEnabled && !prevDirect && this.triggered) {
            pushDirectFixturesPower(serverLevel, true);
        }
        syncToClients();
    }

    /**
     * Toggles direct binding of a light fixture to this sensor. Returns true if bound, false if unbound.
     */
    public boolean toggleDirectFixture(ServerLevel serverLevel, BlockPos fixturePos) {
        BlockPos imm = fixturePos.immutable();
        if (directFixtures.remove(imm)) {
            syncToClients();
            return false;
        }
        directFixtures.add(imm);
        if (directControlEnabled && serverLevel.isLoaded(imm)
                && serverLevel.getBlockEntity(imm) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
            fbe.applyShortcutPower(serverLevel, triggered ? 1 : 0);
        }
        syncToClients();
        return true;
    }

    public int clearDirectFixtures() {
        int n = directFixtures.size();
        directFixtures.clear();
        syncToClients();
        return n;
    }

    public void onBroken(ServerLevel serverLevel) {
        if (controllerPos != null && serverLevel.isLoaded(controllerPos)
                && serverLevel.getBlockEntity(controllerPos) instanceof WallControllerBlockEntity ctrl) {
            ctrl.unregisterSensor(this.worldPosition);
        }
        directFixtures.clear();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, MotionSensorBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        be.scanCooldown++;
        if (be.scanCooldown < 5) {
            return;
        }
        be.scanCooldown = 0;

        Player nearby = serverLevel.getNearestPlayer(
                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                be.detectRadius, false
        );
        boolean playerPresent = nearby != null && !nearby.isSpectator();

        boolean nextTriggered;
        if (playerPresent) {
            be.holdTicksRemaining = be.holdSeconds * 20;
            nextTriggered = true;
        } else if (be.holdTicksRemaining > 0) {
            be.holdTicksRemaining = Math.max(0, be.holdTicksRemaining - 5);
            nextTriggered = be.holdTicksRemaining > 0;
        } else {
            nextTriggered = false;
        }

        if (nextTriggered != be.triggered) {
            be.triggered = nextTriggered;
            if (state.hasProperty(MotionSensorBlock.TRIGGERED)
                    && state.getValue(MotionSensorBlock.TRIGGERED) != nextTriggered) {
                serverLevel.setBlock(pos, state.setValue(MotionSensorBlock.TRIGGERED, nextTriggered), Block.UPDATE_ALL);
            }
            if (be.directControlEnabled) {
                be.pushDirectFixturesPower(serverLevel, nextTriggered);
            }
            be.syncToClients();
        }
    }

    private void pushDirectFixturesPower(ServerLevel serverLevel, boolean turnOn) {
        Iterator<BlockPos> it = directFixtures.iterator();
        boolean pruned = false;
        while (it.hasNext()) {
            BlockPos fp = it.next();
            if (!serverLevel.isLoaded(fp)) continue;
            if (serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
                fbe.applyShortcutPower(serverLevel, turnOn ? 1 : 0);
            } else {
                it.remove();
                pruned = true;
            }
        }
        if (pruned) {
            syncToClients();
        }
    }

    public void syncToClients() {
        this.setChanged();
        if (this.level instanceof ServerLevel sl) {
            BlockState bs = getBlockState();
            sl.sendBlockUpdated(this.worldPosition, bs, bs, Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeCommon(tag);
    }

    private void writeCommon(CompoundTag tag) {
        tag.putBoolean("DirectOn", directControlEnabled);
        tag.putInt("Radius", detectRadius);
        tag.putInt("HoldSec", holdSeconds);
        tag.putBoolean("Triggered", triggered);
        if (controllerPos != null) {
            tag.putBoolean("HasCtrl", true);
            tag.putInt("CtrlX", controllerPos.getX());
            tag.putInt("CtrlY", controllerPos.getY());
            tag.putInt("CtrlZ", controllerPos.getZ());
        } else {
            tag.putBoolean("HasCtrl", false);
        }
        ListTag list = new ListTag();
        for (BlockPos p : directFixtures) {
            CompoundTag pt = new CompoundTag();
            pt.putInt("X", p.getX());
            pt.putInt("Y", p.getY());
            pt.putInt("Z", p.getZ());
            list.add(pt);
        }
        tag.put("DirectFixtures", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.directControlEnabled = !tag.contains("DirectOn") || tag.getBoolean("DirectOn");
        this.detectRadius = tag.contains("Radius") ? Mth.clamp(tag.getInt("Radius"), 2, 32) : 10;
        this.holdSeconds = tag.contains("HoldSec") ? Mth.clamp(tag.getInt("HoldSec"), 0, 60) : 5;
        this.triggered = tag.getBoolean("Triggered");
        if (tag.getBoolean("HasCtrl")) {
            this.controllerPos = new BlockPos(tag.getInt("CtrlX"), tag.getInt("CtrlY"), tag.getInt("CtrlZ"));
        } else {
            this.controllerPos = null;
        }
        this.directFixtures.clear();
        if (tag.contains("DirectFixtures", Tag.TAG_LIST)) {
            ListTag list = tag.getList("DirectFixtures", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag pt = list.getCompound(i);
                this.directFixtures.add(new BlockPos(pt.getInt("X"), pt.getInt("Y"), pt.getInt("Z")));
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        writeCommon(tag);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
