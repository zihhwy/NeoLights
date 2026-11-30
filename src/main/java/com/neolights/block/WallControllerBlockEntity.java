package com.neolights.block;

import com.neolights.data.BeamColor;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.FixtureCategory;
import com.neolights.data.LightProgram;
import com.neolights.data.LinkageMode;
import com.neolights.data.ProgramStep;
import com.neolights.data.ScenePreset;
import com.neolights.registry.ModRegistries;
import com.neolights.shortcut.LightingShortcut;
import com.neolights.shortcut.ShortcutExecutor;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * BlockEntity for the Wall-Mounted Master Lighting Controller.
 * Drives both manual 3-circuit scene control AND the 4-group DMX step sequencer program engine.
 */
public class WallControllerBlockEntity extends BlockEntity {
    private ControllerStateSnapshot state = ControllerStateSnapshot.createDefault();
    private final Set<BlockPos> boundFixtures = new LinkedHashSet<>();
    private final Set<BlockPos> boundSensors = new LinkedHashSet<>();
    private boolean lastRedstonePowered = false;

    // Runtime DMX program clock (legacy) & Apple Shortcuts VM
    private int stepTickCounter = 0;
    private int currentStepIndex = 0;
    private final Map<BlockPos, BeamColor> prevCueColors = new HashMap<>();
    private final Map<BlockPos, float[]> prevCueAngles = new HashMap<>();

    private final List<LightingShortcut> shortcuts = new ArrayList<>(LightingShortcut.createDefaultSlots());
    private final ShortcutExecutor shortcutExecutor = new ShortcutExecutor();

    public WallControllerBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModRegistries.WALL_CONTROLLER_BE.get(), pos, blockState);
    }

    public Set<BlockPos> getBoundFixtures() {
        return Collections.unmodifiableSet(boundFixtures);
    }

    public Set<BlockPos> getBoundSensors() {
        return Collections.unmodifiableSet(boundSensors);
    }

    public boolean hasBoundSensors() {
        return !boundSensors.isEmpty();
    }

    public boolean registerSensor(MotionSensorBlockEntity sensorBe) {
        BlockPos sPos = sensorBe.getBlockPos().immutable();
        BlockPos oldCtrlPos = sensorBe.getControllerPos();
        if (this.worldPosition.equals(oldCtrlPos) && boundSensors.contains(sPos)) {
            boundSensors.remove(sPos);
            sensorBe.setControllerPos(null);
            markDirtyAndSync();
            return false;
        }
        if (oldCtrlPos != null && !oldCtrlPos.equals(this.worldPosition)
                && this.level != null && this.level.isLoaded(oldCtrlPos)
                && this.level.getBlockEntity(oldCtrlPos) instanceof WallControllerBlockEntity otherCtrl) {
            otherCtrl.unregisterSensor(sPos);
        }
        boundSensors.add(sPos);
        sensorBe.setControllerPos(this.worldPosition);
        markDirtyAndSync();
        return true;
    }

    public void unregisterSensor(BlockPos sensorPos) {
        if (boundSensors.remove(sensorPos)) {
            markDirtyAndSync();
        }
    }

    public boolean hasBoundSensorTriggered(ServerLevel serverLevel) {
        Iterator<BlockPos> it = boundSensors.iterator();
        boolean pruned = false;
        boolean anyTriggered = false;
        while (it.hasNext()) {
            BlockPos sp = it.next();
            if (!serverLevel.isLoaded(sp)) continue;
            if (serverLevel.getBlockEntity(sp) instanceof MotionSensorBlockEntity sensor) {
                if (sensor.isTriggered()) {
                    anyTriggered = true;
                }
            } else {
                it.remove();
                pruned = true;
            }
        }
        if (pruned) markDirtyAndSync();
        return anyTriggered;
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

    public static void serverTick(Level level, BlockPos pos, BlockState blockState, WallControllerBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        // Tick the Apple Shortcuts VM first
        be.shortcutExecutor.tick(serverLevel, be, be.shortcuts);
        if (be.shortcutExecutor.isRunning()) {
            return;
        }

        LightProgram prog = be.state.program();
        if (!be.state.masterOn() || prog == null || !prog.running() || prog.steps().isEmpty()) {
            return;
        }

        be.stepTickCounter++;
        if (be.stepTickCounter >= Math.max(5, prog.stepDurationTicks())) {
            be.stepTickCounter = 0;
            int stepCount = prog.steps().size();
            int nextIdx = be.currentStepIndex + 1;
            if (nextIdx >= stepCount) {
                if (prog.loop()) {
                    be.currentStepIndex = 0;
                } else {
                    be.currentStepIndex = stepCount - 1;
                    // Stop program cleanly on final hold frame
                    be.state = be.state.withProgram(prog.withRunning(false));
                    be.markDirtyAndSync();
                    return;
                }
            } else {
                be.currentStepIndex = nextIdx;
            }
            be.pushProgramCueStep(serverLevel);
        }
    }

    public void registerAndSyncFixture(LightFixtureBlockEntity fixtureBe) {
        if (!fixtureBe.hasFixture()) {
            return;
        }
        BlockPos fPos = fixtureBe.getBlockPos().immutable();
        BlockPos oldCtrlPos = fixtureBe.getControllerPos();
        if (oldCtrlPos != null && !oldCtrlPos.equals(this.worldPosition)
                && this.level != null && this.level.isLoaded(oldCtrlPos)
                && this.level.getBlockEntity(oldCtrlPos) instanceof WallControllerBlockEntity otherCtrl) {
            otherCtrl.unregisterFixture(fPos);
        }

        boundFixtures.add(fPos);
        fixtureBe.setControllerPos(this.worldPosition);
        if (this.level instanceof ServerLevel sl && state.masterOn() && state.program().running()) {
            pushProgramCueToSingle(sl, fixtureBe);
        } else {
            syncSingleFixtureStatic(fixtureBe);
        }
        markDirtyAndSync();
    }

    public void unregisterFixture(BlockPos fixturePos) {
        prevCueColors.remove(fixturePos);
        prevCueAngles.remove(fixturePos);
        if (boundFixtures.remove(fixturePos)) {
            markDirtyAndSync();
        }
    }

    /**
     * Unbinds all currently bound fixtures from this controller so the player can manually re-group them.
     */
    public int clearAllBindings(ServerLevel serverLevel) {
        int cleared = 0;
        for (BlockPos fp : new ArrayList<>(boundFixtures)) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe) {
                if (this.worldPosition.equals(fbe.getControllerPos())) {
                    fbe.setControllerPos(null);
                }
            }
            cleared++;
        }
        boundFixtures.clear();
        prevCueColors.clear();
        prevCueAngles.clear();
        markDirtyAndSync();
        return cleared;
    }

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
                    if (be instanceof LightFixtureBlockEntity fixtureBe && fixtureBe.hasFixture()) {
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

        // Sort spatially so newly scanned fixtures naturally get sequential Group 1..4 order!
        discovered.sort(Comparator.<LightFixtureBlockEntity>comparingInt(f -> f.getBlockPos().getX() + f.getBlockPos().getZ())
                .thenComparingInt(f -> f.getBlockPos().getY()));

        int seq = 0;
        for (LightFixtureBlockEntity fbe : discovered) {
            boolean wasBound = boundFixtures.contains(fbe.getBlockPos());
            boundFixtures.add(fbe.getBlockPos().immutable());
            fbe.setControllerPos(this.worldPosition);
            if (!wasBound) {
                fbe.setGroupId(seq % 4);
                newlyBound++;
            }
            seq++;
            if (state.masterOn() && state.program().running()) {
                pushProgramCueToSingle(serverLevel, fbe);
            } else {
                syncSingleFixtureStatic(fbe);
            }
        }
        markDirtyAndSync();
        return newlyBound;
    }

    /**
     * Re-orders all bound fixtures spatially along the hall and assigns Group 1 -> 2 -> 3 -> 4 cleanly.
     */
    public int autoAssignGroupsByPosition(ServerLevel serverLevel) {
        pruneInvalidFixtures(serverLevel);
        List<LightFixtureBlockEntity> loaded = new ArrayList<>();
        for (BlockPos fp : boundFixtures) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
                loaded.add(fbe);
            }
        }
        loaded.sort(Comparator.<LightFixtureBlockEntity>comparingInt(f -> f.getBlockPos().getX())
                .thenComparingInt(f -> f.getBlockPos().getZ())
                .thenComparingInt(f -> f.getBlockPos().getY()));
        for (int i = 0; i < loaded.size(); i++) {
            loaded.get(i).setGroupId(i % 4);
        }
        if (state.masterOn() && state.program().running()) {
            pushProgramCueStep(serverLevel);
        }
        return loaded.size();
    }

    public List<LightingShortcut> getShortcuts() {
        return Collections.unmodifiableList(shortcuts);
    }

    public ShortcutExecutor getShortcutExecutor() {
        return shortcutExecutor;
    }

    public boolean onRedstoneRising(ServerLevel serverLevel) {
        if (shortcutExecutor.onRedstoneRising(shortcuts)) {
            this.state = new ControllerStateSnapshot(
                    true,
                    state.mainOn(), state.mainBrightness(), state.mainRange(),
                    state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                    state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                    state.program().withRunning(false), 0, 0, 0, 0
            );
            updatePanelBlockLitState(serverLevel);
            markDirtyAndSync();
            return true;
        }
        return false;
    }

    public void saveShortcutSlot(ServerLevel serverLevel, int slotIdx, LightingShortcut updated) {
        int idx = Math.floorMod(slotIdx, LightingShortcut.SLOT_COUNT);
        ensureShortcutSlots();
        shortcuts.set(idx, updated.sanitized());
        if (shortcutExecutor.isRunning() && shortcutExecutor.getActiveSlot() == idx) {
            shortcutExecutor.startSlot(idx);
        }
        markDirtyAndSync();
    }

    public void startShortcutSlot(ServerLevel serverLevel, int slotIdx) {
        int idx = Math.floorMod(slotIdx, LightingShortcut.SLOT_COUNT);
        ensureShortcutSlots();
        this.state = new ControllerStateSnapshot(
                true,
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.program().withRunning(false), 0, 0, 0, 0
        );
        shortcutExecutor.startSlot(idx);
        updatePanelBlockLitState(serverLevel);
        markDirtyAndSync();
    }

    public void stopShortcut(ServerLevel serverLevel) {
        shortcutExecutor.stop();
        updatePanelBlockLitState(serverLevel);
        markDirtyAndSync();
    }

    public void resetShortcutTemplate(ServerLevel serverLevel, int slotIdx) {
        int idx = Math.floorMod(slotIdx, LightingShortcut.SLOT_COUNT);
        ensureShortcutSlots();
        shortcuts.set(idx, LightingShortcut.fromSlotTemplate(idx));
        if (shortcutExecutor.isRunning() && shortcutExecutor.getActiveSlot() == idx) {
            shortcutExecutor.stop();
        }
        markDirtyAndSync();
    }

    public List<LightFixtureBlockEntity> getLoadedBoundFixtures(ServerLevel serverLevel) {
        pruneInvalidFixtures(serverLevel);
        List<LightFixtureBlockEntity> list = new ArrayList<>();
        for (BlockPos fp : boundFixtures) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
                list.add(fbe);
            }
        }
        return list;
    }

    /**
     * Applies a ScenePreset from an APPLY_SCENE shortcut card WITHOUT stopping the running shortcut!
     */
    public void applySceneFromShortcut(ServerLevel serverLevel, ScenePreset preset) {
        for (LightFixtureBlockEntity fbe : getLoadedBoundFixtures(serverLevel)) {
            FixtureCategory cat = fbe.getKind().category();
            switch (preset) {
                case ALL_BRIGHT -> {
                    int b = (cat == FixtureCategory.AMBIENT_AISLE) ? Math.max(state.aisleBrightness(), 6) : 15;
                    fbe.applyShortcutBrightness(serverLevel, b, 0);
                }
                case CINEMA_DIM -> {
                    if (cat == FixtureCategory.AMBIENT_AISLE) {
                        fbe.applyShortcutBrightness(serverLevel, 4, 2);
                    } else {
                        fbe.applyShortcutPower(serverLevel, 0);
                    }
                }
                case STAGE_SPOT -> {
                    if (cat == FixtureCategory.MAIN_LIGHT) {
                        fbe.applyShortcutPower(serverLevel, 0);
                    } else if (cat == FixtureCategory.SPOTLIGHT) {
                        fbe.applyShortcutBrightness(serverLevel, 15, 0);
                    } else {
                        fbe.applyShortcutBrightness(serverLevel, 4, 2);
                    }
                }
                case ALL_OFF -> fbe.applyShortcutPower(serverLevel, 0);
            }
        }
    }

    private void ensureShortcutSlots() {
        while (shortcuts.size() < LightingShortcut.SLOT_COUNT) {
            shortcuts.add(LightingShortcut.fromSlotTemplate(shortcuts.size()));
        }
    }

    public void toggleMasterPower(ServerLevel serverLevel) {
        ControllerStateSnapshot s = this.state;
        applyUpdatedSnapshot(serverLevel, new ControllerStateSnapshot(
                !s.masterOn(),
                s.mainOn(), s.mainBrightness(), s.mainRange(),
                s.spotOn(), s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                s.aisleOn(), s.aisleBrightness(), s.aisleRange(),
                s.program(), currentStepIndex,
                0, 0, 0
        ));
    }

    public void applyScenePreset(ServerLevel serverLevel, ScenePreset preset) {
        shortcutExecutor.stop();
        ControllerStateSnapshot s = this.state;
        // Selecting a manual preset pauses any active DMX program so manual scene takes effect cleanly
        LightProgram pausedProg = s.program().withRunning(false);
        ControllerStateSnapshot next = switch (preset) {
            case ALL_BRIGHT -> new ControllerStateSnapshot(
                    true,
                    true, 15, Math.max(s.mainRange(), 28),
                    true, 15, Math.max(s.spotRange(), 36), s.spotBeamVisible(), s.spotColor(),
                    true, Math.max(s.aisleBrightness(), 6), s.aisleRange(),
                    pausedProg, 0, 0, 0, 0
            );
            case CINEMA_DIM -> new ControllerStateSnapshot(
                    true,
                    false, s.mainBrightness(), s.mainRange(),
                    false, s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                    true, 4, 2,
                    pausedProg, 0, 0, 0, 0
            );
            case STAGE_SPOT -> new ControllerStateSnapshot(
                    true,
                    false, s.mainBrightness(), s.mainRange(),
                    true, 15, s.spotRange(), true, s.spotColor(),
                    true, 4, 2,
                    pausedProg, 0, 0, 0, 0
            );
            case ALL_OFF -> new ControllerStateSnapshot(
                    false,
                    s.mainOn(), s.mainBrightness(), s.mainRange(),
                    s.spotOn(), s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                    s.aisleOn(), s.aisleBrightness(), s.aisleRange(),
                    pausedProg, 0, 0, 0, 0
            );
        };
        applyUpdatedSnapshot(serverLevel, next);
    }

    public void applyProgramTemplate(ServerLevel serverLevel, int templateId, boolean startImmediately) {
        LightProgram template = LightProgram.fromTemplateId(templateId, startImmediately);
        ControllerStateSnapshot s = this.state;
        this.currentStepIndex = 0;
        this.stepTickCounter = 0;
        this.prevCueColors.clear();
        this.prevCueAngles.clear();
        applyUpdatedSnapshot(serverLevel, new ControllerStateSnapshot(
                startImmediately || s.masterOn(),
                s.mainOn(), s.mainBrightness(), s.mainRange(),
                s.spotOn(), s.spotBrightness(), s.spotRange(), s.spotBeamVisible(), s.spotColor(),
                s.aisleOn(), s.aisleBrightness(), s.aisleRange(),
                template, 0, 0, 0, 0
        ));
    }

    public void applyUpdatedSnapshot(ServerLevel serverLevel, ControllerStateSnapshot updated) {
        shortcutExecutor.stop();
        boolean wasRunning = this.state.program().running();
        this.state = updated.clamped();
        boolean nowRunning = this.state.program().running();

        if (nowRunning && !wasRunning) {
            this.currentStepIndex = 0;
            this.stepTickCounter = 0;
            this.prevCueColors.clear();
            this.prevCueAngles.clear();
        }

        updatePanelBlockLitState(serverLevel);
        if (this.state.masterOn() && nowRunning) {
            pushProgramCueStep(serverLevel);
        } else {
            pushStaticStateToBoundFixtures(serverLevel);
        }
        markDirtyAndSync();
    }

    private void pushProgramCueStep(ServerLevel serverLevel) {
        pruneInvalidFixtures(serverLevel);
        for (BlockPos fp : new ArrayList<>(boundFixtures)) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
                pushProgramCueToSingle(serverLevel, fbe);
            }
        }
        markDirtyAndSync();
    }

    private void pushProgramCueToSingle(ServerLevel serverLevel, LightFixtureBlockEntity fbe) {
        LightProgram prog = state.program();
        List<ProgramStep> steps = prog.steps();
        if (steps.isEmpty()) {
            return;
        }

        int n = steps.size();
        int grp = Math.floorMod(fbe.getGroupId(), 4);
        LinkageMode mode = prog.linkageMode();

        int effectiveIdx = switch (mode) {
            case SYNC_ALL, MIRROR_SYMMETRY -> Math.floorMod(currentStepIndex, n);
            case WAVE_CHASE -> Math.floorMod(currentStepIndex + grp, n);
            case ODD_EVEN_ALT -> Math.floorMod(currentStepIndex + ((grp & 1) == 1 ? Math.max(1, n / 2) : 0), n);
        };

        ProgramStep step = steps.get(effectiveIdx);
        float yawSign = switch (mode) {
            case MIRROR_SYMMETRY -> (grp >= 2 ? -1.0F : 1.0F);
            case ODD_EVEN_ALT -> ((grp & 1) == 1 ? -1.0F : 1.0F);
            default -> 1.0F;
        };

        float targetYawOff = step.yawOffsetDeg() * yawSign;
        float targetPitchOff = step.pitchOffsetDeg();
        BeamColor targetCol = step.color();

        BlockPos pos = fbe.getBlockPos();
        BeamColor fromCol = prevCueColors.getOrDefault(pos, fbe.getBeamColor());
        float[] prevAng = prevCueAngles.get(pos);
        float fromYawOff = prevAng == null ? 0.0F : prevAng[0];
        float fromPitchOff = prevAng == null ? 0.0F : prevAng[1];

        prevCueColors.put(pos, targetCol);
        prevCueAngles.put(pos, new float[]{targetYawOff, targetPitchOff});

        FixtureCategory cat = fbe.getKind().category();
        switch (cat) {
            case SPOTLIGHT -> fbe.applyProgramCue(
                    serverLevel,
                    step.spotBrightness() > 0,
                    Math.max(1, step.spotBrightness()),
                    state.spotRange(),
                    state.spotBeamVisible(),
                    fromCol, targetCol,
                    fromYawOff, targetYawOff,
                    fromPitchOff, targetPitchOff,
                    prog.stepDurationTicks(),
                    prog.smoothFade()
            );
            case MAIN_LIGHT -> fbe.applyProgramCue(
                    serverLevel,
                    step.mainBrightness() > 0,
                    Math.max(1, step.mainBrightness()),
                    state.mainRange(),
                    false,
                    BeamColor.COOL_WHITE, BeamColor.COOL_WHITE,
                    fromYawOff, targetYawOff,
                    fromPitchOff, targetPitchOff,
                    prog.stepDurationTicks(),
                    prog.smoothFade()
            );
            case AMBIENT_AISLE -> fbe.applyProgramCue(
                    serverLevel,
                    step.aisleOn(),
                    state.aisleBrightness(),
                    state.aisleRange(),
                    false,
                    BeamColor.WARM_GOLD, BeamColor.WARM_GOLD,
                    0.0F, 0.0F, 0.0F, 0.0F,
                    prog.stepDurationTicks(),
                    false
            );
        }
    }

    public ControllerStateSnapshot createSnapshot(@Nullable Level level) {
        int mainCnt = 0;
        int spotCnt = 0;
        int aisleCnt = 0;
        if (level != null) {
            for (BlockPos fp : boundFixtures) {
                if (level.isLoaded(fp) && level.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
                    switch (fbe.getKind().category()) {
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
                state.program(), currentStepIndex,
                mainCnt, spotCnt, aisleCnt
        ).clamped();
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

    private void pushStaticStateToBoundFixtures(ServerLevel serverLevel) {
        pruneInvalidFixtures(serverLevel);
        for (BlockPos fp : new ArrayList<>(boundFixtures)) {
            if (serverLevel.isLoaded(fp) && serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe && fbe.hasFixture()) {
                syncSingleFixtureStatic(fbe);
            }
        }
    }

    private void syncSingleFixtureStatic(LightFixtureBlockEntity fbe) {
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
                if (!(serverLevel.getBlockEntity(fp) instanceof LightFixtureBlockEntity fbe) || !fbe.hasFixture()) {
                    it.remove();
                }
            }
        }
    }

    private void updatePanelBlockLitState(ServerLevel serverLevel) {
        BlockState bs = getBlockState();
        boolean panelActive = state.masterOn() && (state.program().running() || state.mainOn() || state.spotOn() || state.aisleOn());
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
        tag.putInt("RuntimeStep", currentStepIndex);
        writeFixturesList(tag);
        ListTag scList = new ListTag();
        ensureShortcutSlots();
        for (int i = 0; i < LightingShortcut.SLOT_COUNT; i++) {
            scList.add(shortcuts.get(i).toNbt());
        }
        tag.put("Shortcuts", scList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.state = ControllerStateSnapshot.loadNbt(tag);
        this.lastRedstonePowered = tag.getBoolean("LastRedstone");
        this.currentStepIndex = tag.getInt("RuntimeStep");
        readFixturesList(tag);
        this.shortcuts.clear();
        if (tag.contains("Shortcuts", Tag.TAG_LIST)) {
            ListTag scList = tag.getList("Shortcuts", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(scList.size(), LightingShortcut.SLOT_COUNT); i++) {
                this.shortcuts.add(LightingShortcut.fromNbt(scList.getCompound(i)));
            }
        }
        ensureShortcutSlots();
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

        ListTag sList = new ListTag();
        for (BlockPos p : boundSensors) {
            CompoundTag pt = new CompoundTag();
            pt.putInt("X", p.getX());
            pt.putInt("Y", p.getY());
            pt.putInt("Z", p.getZ());
            sList.add(pt);
        }
        tag.put("BoundSensors", sList);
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
        boundSensors.clear();
        if (tag.contains("BoundSensors", Tag.TAG_LIST)) {
            ListTag sList = tag.getList("BoundSensors", Tag.TAG_COMPOUND);
            for (int i = 0; i < sList.size(); i++) {
                CompoundTag pt = sList.getCompound(i);
                boundSensors.add(new BlockPos(pt.getInt("X"), pt.getInt("Y"), pt.getInt("Z")));
            }
        }
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
