package com.neolights.block;

import com.neolights.data.BeamColor;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.FixtureCategory;
import com.neolights.data.ScenePreset;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * BlockEntity for the Wall-Mounted Master Lighting Controller.
 * Manages 3 independent circuits (Main, Spotlight, Ambient Aisle), scene presets,
 * area scanning, and wireless binding to architectural fixtures.
 */
public class WallControllerBlockEntity extends BlockEntity {
    private ControllerStateSnapshot state = ControllerStateSnapshot.createDefault();
    private final Set<BlockPos> boundFixtures = new LinkedHashSet<>();
    private boolean lastRedstonePowered = false;

    public WallControllerBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModRegistries.WALL_CONTROLLER_BE.get(), pos, blockState);
    }

    public ControllerStateSnapshot getRawState() {
        return state;
    }

    public Set<BlockPos> getBoundFixtures() {
        return Collections.unmodifiableSet(boundFixtures);
    }

    public boolean isMasterOn() {
        return state.masterOn();
    }

    public boolean wasRedstonePowered() {
        return lastRedstonePowered;
    }

    public void setRedstonePowered(boolean powered) {
        this.lastRedstonePowered = powered;
        this.setChanged();
    }

    /**
     * Binds a fixture to this controller and immediately pushes the matching circuit settings to it.
     */
    public void registerAndSyncFixture(LightFixtureBlockEntity fixtureBe) {
        BlockPos fPos = fixtureBe.getBlockPos().immutable();
        BlockPos oldCtrlPos = fixtureBe.getControllerPos();
        if (oldCtrlPos != null && !oldCtrlPos.equals(this.worldPosition)
                && this.level != null && this.level.isLoaded(oldCtrlPos)
                && this.level.getBlockEntity(oldCtrlPos) instanceof WallControllerBlockEntity otherCtrl) {
            otherCtrl.unregisterFixture(fPos);
        }

        boundFixtures.add(fPos);
        fixtureBe.setControllerPos(this.worldPosition);
        syncSingleFixture(fixtureBe);
        markDirtyAndSync();
    }

    public void unregisterFixture(BlockPos fixturePos) {
        if (boundFixtures.remove(fixturePos)) {
            markDirtyAndSync();
        }
    }

    /**
     * Scans loaded chunks within radius (blocks) and binds any unowned (or already-owned) NeoLights fixtures.
     */
    public int scanAndBindNearby(ServerLevel serverLevel, int radius) {
        pruneInvalidFixtures(serverLevel);
        int cx0 = this.worldPosition.getX() >> 4;
        int cz0 = this.worldPosition.getZ() >> 4;
        int cr = (radius + 15) >> 4;
        double maxDistSq = (double) radius * (double) radius;
        int newlyBound = 0;

        List<LightFixtureBlockEntity> discovered = new ArrayList<>();
        for (int dx = -cr; dx <= cr; dx++) {
            for (int dz = -cr; dz <= cr; dz++) {
                if (!serverLevel.hasChunk(cx0 + dx, cz0 + dz)) {
                    continue;
                }
                LevelChunk chunk = serverLevel.getChunk(cx0 + dx, cz0 + dz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof LightFixtureBlockEntity fixtureBe) {
                        if (be.getBlockPos().distSqr(this.worldPosition) <= maxDistSq) {
                            BlockPos existingCtrl = fixtureBe.getControllerPos();
                            boolean otherControllerAlive = existingCtrl != null
                                    && !existingCtrl.equals(this.worldPosition)
                                    && serverLevel.isLoaded(existingCtrl)
                                    && serverLevel.getBlockEntity(existingCtrl) instanceof WallControllerBlockEntity;
                            if (!otherControllerAlive) {
                                discovered.add(fixtureBe);
                            }
                        }
                    }
                }
            }
        }

        for (LightFixtureBlockEntity fbe : discovered) {
            boolean wasBound = boundFixtures.contains(fbe.getBlockPos());
            boundFixtures.add(fbe.getBlockPos().immutable());
            fbe.setControllerPos(this.worldPosition);
            syncSingleFixture(fbe);
            if (!wasBound) {
                newlyBound++;
            }
        }
        markDirtyAndSync();
        return newlyBound;
    }

    public void toggleMasterPower(ServerLevel serverLevel) {
        ControllerStateSnapshot s = this.state;
        applyUpdatedSnapshot(serverLevel, new ControllerStateSnapshot(
                !s.masterOn(),
                s.mainOn(), s.mainBrightness(), s.mainRange(),
                s.spotOn(), s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                s.aisleOn(), s.aisleBrightness(), s.aisleRange(),
                0, 0, 0
        ));
    }

    public void applyScenePreset(ServerLevel serverLevel, ScenePreset preset) {
        ControllerStateSnapshot s = this.state;
        ControllerStateSnapshot next = switch (preset) {
            case ALL_BRIGHT -> new ControllerStateSnapshot(
                    true,
                    true, 15, Math.max(s.mainRange(), 28),
                    true, 15, Math.max(s.spotRange(), 36), s.spotBeamVisible(), s.spotColor(),
                    true, Math.max(s.aisleBrightness(), 6), s.aisleRange(),
                    0, 0, 0
            );
            case CINEMA_DIM -> new ControllerStateSnapshot(
                    true,
                    false, s.mainBrightness(), s.mainRange(),
                    false, s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                    true, 4, 2,
                    0, 0, 0
            );
            case STAGE_SPOT -> new ControllerStateSnapshot(
                    true,
                    false, s.mainBrightness(), s.mainRange(),
                    true, 15, s.spotRange(), true, s.spotColor(),
                    true, 4, 2,
                    0, 0, 0
            );
            case ALL_OFF -> new ControllerStateSnapshot(
                    false,
                    s.mainOn(), s.mainBrightness(), s.mainRange(),
                    s.spotOn(), s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                    s.aisleOn(), s.aisleBrightness(), s.aisleRange(),
                    0, 0, 0
            );
        };
        applyUpdatedSnapshot(serverLevel, next);
    }

    public void applyUpdatedSnapshot(ServerLevel serverLevel, ControllerStateSnapshot updated) {
        this.state = updated.clamped();
        updatePanelBlockLitState(serverLevel);
        pushStateToBoundFixtures(serverLevel);
        markDirtyAndSync();
    }

    public ControllerStateSnapshot createSnapshot(@Nullable Level level) {
        int mainCnt = 0;
        int spotCnt = 0;
        int aisleCnt = 0;
        if (level != null) {
            for (BlockPos fp : boundFixtures) {
                if (level.isLoaded(fp) && level.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe) {
                    FixtureCategory cat = fbe.getKind().category();
                    switch (cat) {
                        case MAIN_LIGHT -> mainCnt++;
                        case SPOTLIGHT -> spotCnt++;
                        case AMBIENT_AISLE -> aisleCnt++;
                    }
                }
            }
        }
        return new ControllerStateSnapshot(
                state.masterOn(),
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                mainCnt, spotCnt, aisleCnt
        );
    }

    public void onControllerBroken(ServerLevel serverLevel) {
        for (BlockPos fp : new ArrayList<>(boundFixtures)) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe) {
                if (this.worldPosition.equals(fbe.getControllerPos())) {
                    fbe.setControllerPos(null);
                }
            }
        }
        boundFixtures.clear();
    }

    private void pushStateToBoundFixtures(ServerLevel serverLevel) {
        pruneInvalidFixtures(serverLevel);
        for (BlockPos fp : new ArrayList<>(boundFixtures)) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe) {
                syncSingleFixture(fbe);
            }
        }
    }

    private void syncSingleFixture(LightFixtureBlockEntity fbe) {
        FixtureCategory cat = fbe.getKind().category();
        boolean master = state.masterOn();
        switch (cat) {
            case MAIN_LIGHT -> fbe.applyCircuitState(
                    master && state.mainOn(),
                    state.mainBrightness(),
                    state.mainRange(),
                    false,
                    null
            );
            case SPOTLIGHT -> fbe.applyCircuitState(
                    master && state.spotOn(),
                    state.spotBrightness(),
                    state.spotRange(),
                    state.spotBeamVisible(),
                    state.spotColor()
            );
            case AMBIENT_AISLE -> fbe.applyCircuitState(
                    master && state.aisleOn(),
                    state.aisleBrightness(),
                    state.aisleRange(),
                    false,
                    BeamColor.WARM_GOLD
            );
        }
    }

    private void pruneInvalidFixtures(ServerLevel serverLevel) {
        Iterator<BlockPos> it = boundFixtures.iterator();
        while (it.hasNext()) {
            BlockPos fp = it.next();
            if (serverLevel.isLoaded(fp)) {
                if (!(serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity)) {
                    it.remove();
                }
            }
        }
    }

    private void updatePanelBlockLitState(ServerLevel serverLevel) {
        BlockState bs = getBlockState();
        boolean panelActive = state.masterOn() && (state.mainOn() || state.spotOn() || state.aisleOn());
        if (bs.hasProperty(WallControllerBlock.LIT) && bs.getValue(WallControllerBlock.LIT) != panelActive) {
            serverLevel.setBlock(this.worldPosition, bs.setValue(WallControllerBlock.LIT, panelActive), Block.UPDATE_ALL);
        }
    }

    private void markDirtyAndSync() {
        this.setChanged();
        if (this.level instanceof ServerLevel sl) {
            BlockState bs = getBlockState();
            sl.sendBlockUpdated(this.worldPosition, bs, bs, Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        state.saveNbt(tag);
        tag.putBoolean("LastRedstone", lastRedstonePowered);
        writeFixturesList(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.state = ControllerStateSnapshot.loadNbt(tag);
        this.lastRedstonePowered = tag.getBoolean("LastRedstone");
        readFixturesList(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        state.saveNbt(tag);
        writeFixturesList(tag);
        return tag;
    }

    private void writeFixturesList(CompoundTag tag) {
        ListTag list = new ListTag();
        for (BlockPos p : boundFixtures) {
            CompoundTag pt = new CompoundTag();
            pt.putInt("X", p.getX());
            pt.putInt("Y", p.getY());
            pt.putInt("Z", p.getZ());
            list.add(pt);
        }
        tag.put("BoundFixtures", list);
    }

    private void readFixturesList(CompoundTag tag) {
        boundFixtures.clear();
        if (tag.contains("BoundFixtures", Tag.TAG_LIST)) {
            ListTag list = tag.getList("BoundFixtures", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag pt = list.getCompound(i);
                boundFixtures.add(new BlockPos(pt.getInt("X"), pt.getInt("Y"), pt.getInt("Z")));
            }
        }
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
