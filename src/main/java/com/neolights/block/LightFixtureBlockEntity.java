package com.neolights.block;

import com.neolights.data.BeamColor;
import com.neolights.data.FixtureKind;
import com.neolights.registry.ModRegistries;
import com.neolights.server.FixtureLightNodes;
import com.neolights.server.LightFieldEngine;
import com.neolights.util.GimbalMath;
import com.neolights.util.SpotlightOptics;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Unified BlockEntity for both standalone NeoLights luminaires AND Swivel Gimbal Mounts.
 * Supports arbitrary 3D gimbal aiming (baseYaw + basePitch), 4-channel DMX grouping (groupId 0..3),
 * and 60+ FPS client-interpolated color & moving-head animation transitions.
 */
public class LightFixtureBlockEntity extends BlockEntity {
    private boolean enabled = true;
    private int brightness = 15;
    private int range = 28;
    private int beamAngle = SpotlightOptics.DEFAULT_ANGLE;
    private boolean showVolumetricBeam = true;
    private BeamColor beamColor = BeamColor.COOL_WHITE;
    private int groupId = 0;

    // For SwivelMountBlock: which luminaire is currently mounted on this gimbal (null if empty)
    @Nullable
    private FixtureKind mountedKind = null;
    private float baseYaw = 0.0F;
    private float basePitch = 0.0F;

    // Program animation transition state (interpolated frame-by-frame on the client!)
    private boolean animActive = false;
    private BeamColor animFromColor = BeamColor.COOL_WHITE;
    private BeamColor animToColor = BeamColor.COOL_WHITE;
    private float animFromYawOff = 0.0F;
    private float animToYawOff = 0.0F;
    private float animFromPitchOff = 0.0F;
    private float animToPitchOff = 0.0F;
    private long animStartGameTime = 0L;
    private int animDurationTicks = 20;
    private boolean animSmooth = true;

    @Nullable
    private BlockPos controllerPos = null;

    private final List<BlockPos> projectedNodes = new ArrayList<>();
    private boolean needsInitialProjection = true;
    private boolean lightFieldDirty = false;
    private int healTicker = 0;
    private int dirtyCooldown = 0;

    // Track last projected parameters to avoid redundant world block updates during color-only transitions
    private boolean lastProjectedEnabled = false;
    private int lastProjectedBrightness = -1;
    private int lastProjectedRange = -1;
    private Vec3 lastProjectedAim = Vec3.ZERO;

    public LightFixtureBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistries.LIGHT_FIXTURE_BE.get(), pos, state);
        this.groupId = Math.floorMod((pos.getX() >> 1) + (pos.getZ() >> 1), 4);
        if (state.getBlock() instanceof LightFixtureBlock fb) {
            FixtureKind k = fb.getKind();
            this.brightness = k.defaultBrightness();
            this.range = k.defaultRange();
        }
    }

    public boolean isGimbalMount() {
        return getBlockState().getBlock() instanceof SwivelMountBlock;
    }

    public boolean hasFixture() {
        return !isGimbalMount() || mountedKind != null;
    }

    @Nullable
    public FixtureKind getKindOrNull() {
        if (getBlockState().getBlock() instanceof LightFixtureBlock fb) {
            return fb.getKind();
        }
        return mountedKind;
    }

    public FixtureKind getKind() {
        FixtureKind k = getKindOrNull();
        return k == null ? FixtureKind.SPOTLIGHT : k;
    }

    public Direction getFacing() {
        BlockState bs = getBlockState();
        if (bs.hasProperty(LightFixtureBlock.FACING)) {
            return bs.getValue(LightFixtureBlock.FACING);
        }
        return Direction.DOWN;
    }

    public boolean isEnabled() {
        return hasFixture() && enabled;
    }

    public int getBrightness() {
        return brightness;
    }

    public int getBeamAngle() {
        return beamAngle;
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

    public int getGroupId() {
        return groupId;
    }

    public void setGroupId(int groupId) {
        this.groupId = Math.floorMod(groupId, 4);
        syncToClients();
    }

    public float getBaseYaw() {
        return baseYaw;
    }

    public float getBasePitch() {
        return basePitch;
    }

    @Nullable
    public BlockPos getControllerPos() {
        return controllerPos;
    }

    public void setControllerPos(@Nullable BlockPos pos) {
        this.controllerPos = pos == null ? null : pos.immutable();
        if (pos == null) {
            this.animActive = false;
        }
        syncToClients();
    }

    /**
     * Installs a luminaire onto an empty SwivelMountBlock.
     */
    public void installGimbalFixture(ServerLevel serverLevel, FixtureKind kind) {
        this.mountedKind = kind;
        this.enabled = true;
        this.brightness = kind.defaultBrightness();
        this.range = kind.defaultRange();
        this.beamAngle = SpotlightOptics.DEFAULT_ANGLE;
        this.showVolumetricBeam = true;
        this.beamColor = kind == FixtureKind.AISLE_STEP_LIGHT ? BeamColor.WARM_GOLD : BeamColor.COOL_WHITE;
        this.baseYaw = 0.0F;
        // On vertical walls, default to -30 degrees downward tilt (just like Figure 3!)
        this.basePitch = getFacing().getAxis().isHorizontal() ? -30.0F : 0.0F;
        this.animActive = false;

        BlockState bs = getBlockState();
        if (bs.getBlock() instanceof SwivelMountBlock) {
            bs = bs.setValue(SwivelMountBlock.HAS_FIXTURE, true)
                    .setValue(SwivelMountBlock.LIT, true);
            serverLevel.setBlock(this.worldPosition, bs, Block.UPDATE_ALL);
        }
        refreshLightField(serverLevel);
    }

    /**
     * Removes the mounted luminaire from a SwivelMountBlock and returns its ItemStack.
     */
    public ItemStack removeGimbalFixture(ServerLevel serverLevel) {
        if (this.mountedKind == null) {
            return ItemStack.EMPTY;
        }
        ItemStack drop = stackForKind(this.mountedKind);
        clearLightField(serverLevel);
        if (this.controllerPos != null && serverLevel.isLoaded(this.controllerPos)
                && serverLevel.getBlockEntity(this.controllerPos) instanceof WallControllerBlockEntity ctrl) {
            ctrl.unregisterFixture(this.worldPosition);
        }
        this.controllerPos = null;
        this.mountedKind = null;
        this.animActive = false;
        this.lastProjectedEnabled = false;

        BlockState bs = getBlockState();
        if (bs.getBlock() instanceof SwivelMountBlock) {
            bs = bs.setValue(SwivelMountBlock.HAS_FIXTURE, false)
                    .setValue(SwivelMountBlock.LIT, false);
            serverLevel.setBlock(this.worldPosition, bs, Block.UPDATE_ALL);
        }
        syncToClients();
        return drop;
    }

    public static ItemStack stackForKind(FixtureKind kind) {
        return switch (kind) {
            case PANEL_LIGHT -> new ItemStack(ModRegistries.PANEL_LIGHT_BLOCK.get());
            case HIGHBAY_LIGHT -> new ItemStack(ModRegistries.HIGHBAY_LIGHT_BLOCK.get());
            case SPOTLIGHT -> new ItemStack(ModRegistries.SPOTLIGHT_BLOCK.get());
            case LINEAR_TUBE -> new ItemStack(ModRegistries.LINEAR_TUBE_BLOCK.get());
            case AISLE_STEP_LIGHT -> new ItemStack(ModRegistries.AISLE_STEP_LIGHT_BLOCK.get());
        };
    }

    public void setGimbalAngles(ServerLevel serverLevel, float yawDeg, float pitchDeg) {
        this.baseYaw = Mth.clamp(yawDeg, -80.0F, 80.0F);
        this.basePitch = Mth.clamp(pitchDeg, -80.0F, 80.0F);
        refreshLightField(serverLevel);
    }

    /**
     * Computes current world-space aim vector on the server.
     */
    public Vec3 getCurrentServerAimVector() {
        Direction f = getFacing();
        if (!isGimbalMount()) {
            return new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
        }
        float yaw = Mth.clamp(baseYaw + (animActive ? animToYawOff : 0.0F), -82.0F, 82.0F);
        float pitch = Mth.clamp(basePitch + (animActive ? animToPitchOff : 0.0F), -82.0F, 82.0F);
        return GimbalMath.computeAimVector(f, yaw, pitch);
    }

    /**
     * Computes smooth frame-interpolated client aim vector at partialTick (60-240 FPS!).
     */
    public Vec3 getClientRenderAimVector(float partialTick) {
        Direction f = getFacing();
        if (!isGimbalMount()) {
            return new Vec3(f.getStepX(), f.getStepY(), f.getStepZ());
        }
        float t = computeAnimProgress(partialTick);
        float yawOff = animActive ? (animSmooth ? Mth.lerp(t, animFromYawOff, animToYawOff) : animToYawOff) : 0.0F;
        float pitchOff = animActive ? (animSmooth ? Mth.lerp(t, animFromPitchOff, animToPitchOff) : animToPitchOff) : 0.0F;
        return GimbalMath.computeAimVector(f,
                Mth.clamp(baseYaw + yawOff, -82.0F, 82.0F),
                Mth.clamp(basePitch + pitchOff, -82.0F, 82.0F));
    }

    /**
     * Computes smooth frame-interpolated client ARGB color at partialTick.
     */
    public int getClientRenderArgb(float partialTick) {
        FixtureKind k = getKind();
        if (animActive && k == FixtureKind.SPOTLIGHT) {
            if (animSmooth) {
                return BeamColor.lerpArgb(animFromColor, animToColor, computeAnimProgress(partialTick));
            }
            return animToColor.argb();
        }
        if (k == FixtureKind.SPOTLIGHT) {
            return beamColor.argb();
        }
        return k == FixtureKind.AISLE_STEP_LIGHT ? 0xFFFFD88A : 0xFFF5FAFF;
    }

    private float computeAnimProgress(float partialTick) {
        if (!animActive || this.level == null || animDurationTicks <= 0) {
            return 1.0F;
        }
        float elapsed = (this.level.getGameTime() - animStartGameTime) + partialTick;
        return Mth.clamp(elapsed / (float) animDurationTicks, 0.0F, 1.0F);
    }

    /**
     * Static/manual circuit push from WallControllerBlockEntity (stops any active program animation).
     */
    public void applyCircuitState(boolean on, int newBrightness, int newRange,
                                  boolean volumetricBeam, @Nullable BeamColor overrideColor) {
        if (!hasFixture()) {
            return;
        }
        FixtureKind k = getKind();
        int clampedB = Mth.clamp(newBrightness, 1, 15);
        int clampedR = Mth.clamp(newRange, 1, k.maxRange());
        BeamColor nextCol = overrideColor == null ? this.beamColor : overrideColor;

        this.animActive = false;
        this.enabled = on;
        this.brightness = clampedB;
        this.range = clampedR;
        this.showVolumetricBeam = volumetricBeam;
        this.beamColor = nextCol;

        if (this.level instanceof ServerLevel serverLevel) {
            updateLitBlockProperty(serverLevel);
            if (needsWorldLightRebuild()) {
                refreshLightField(serverLevel);
            } else {
                syncToClients();
            }
        } else {
            this.setChanged();
        }
    }

    /**
     * Dynamic timeline step push from WallControllerBlockEntity's DMX program engine!
     */
    public void applyProgramCue(ServerLevel serverLevel,
                                boolean on, int cueBrightness, int cueRange, boolean volumetricBeam,
                                BeamColor fromCol, BeamColor toCol,
                                float fromYawOff, float toYawOff,
                                float fromPitchOff, float toPitchOff,
                                int stepDurationTicks, boolean smoothFade) {
        if (!hasFixture()) {
            return;
        }
        FixtureKind k = getKind();
        this.enabled = on;
        if (on && cueBrightness > 0) {
            this.brightness = Mth.clamp(cueBrightness, 1, 15);
        }
        this.range = Mth.clamp(cueRange, 1, k.maxRange());
        this.showVolumetricBeam = volumetricBeam;
        this.beamColor = toCol == null ? this.beamColor : toCol;

        this.animActive = true;
        this.animFromColor = fromCol == null ? this.beamColor : fromCol;
        this.animToColor = this.beamColor;
        this.animFromYawOff = fromYawOff;
        this.animToYawOff = toYawOff;
        this.animFromPitchOff = fromPitchOff;
        this.animToPitchOff = toPitchOff;
        this.animStartGameTime = serverLevel.getGameTime();
        this.animDurationTicks = Math.max(1, stepDurationTicks);
        this.animSmooth = smoothFade;

        updateLitBlockProperty(serverLevel);
        // Only schedule world AirLightNodeBlock updates if power/brightness/aim shifted meaningfully
        if (needsWorldLightRebuild()) {
            if (stepDurationTicks >= 10) {
                refreshLightField(serverLevel);
            } else {
                this.lightFieldDirty = true;
            }
        } else {
            syncToClients();
        }
    }

    /**
     * Granular Apple Shortcuts action: Power ON / OFF / TOGGLE.
     */
    public void applyShortcutPower(ServerLevel serverLevel, int powerMode) {
        if (!hasFixture()) return;
        boolean nextOn = switch (powerMode) {
            case 0 -> false;
            case 2 -> !this.enabled;
            default -> true;
        };
        if (this.enabled != nextOn) {
            this.enabled = nextOn;
            refreshLightField(serverLevel);
        }
    }

    /**
     * Granular Apple Shortcuts action: Brightness & optional Range.
     */
    public void applyShortcutBrightness(ServerLevel serverLevel, int newBrightness, int newRange) {
        if (!hasFixture()) return;
        int clampedB = Mth.clamp(newBrightness, 1, 15);
        int clampedR = newRange > 0 ? Mth.clamp(newRange, 1, getKind().maxRange()) : this.range;
        if (this.brightness != clampedB || this.range != clampedR || !this.enabled) {
            this.enabled = true;
            this.brightness = clampedB;
            this.range = clampedR;
            refreshLightField(serverLevel);
        }
    }

    /**
     * Granular Apple Shortcuts action: Smooth or instant color transition (fixed / next / random).
     */
    public void applyShortcutColor(ServerLevel serverLevel, int colorMode, BeamColor fixedColor,
                                   boolean smooth, int transitionTicks) {
        if (!hasFixture()) return;
        BeamColor prev = this.beamColor;
        BeamColor next = switch (colorMode) {
            case 1 -> prev.next();
            case 2 -> {
                BeamColor[] vals = BeamColor.values();
                yield vals[serverLevel.random.nextInt(vals.length)];
            }
            default -> fixedColor == null ? prev : fixedColor;
        };
        this.beamColor = next;
        this.animActive = true;
        this.animFromColor = prev;
        this.animToColor = next;
        this.animFromYawOff = this.animToYawOff;
        this.animFromPitchOff = this.animToPitchOff;
        this.animStartGameTime = serverLevel.getGameTime();
        this.animDurationTicks = Math.max(1, transitionTicks);
        this.animSmooth = smooth;
        syncToClients();
    }

    /**
     * Granular Apple Shortcuts action: Smooth or instant gimbal pan/tilt offset.
     */
    public void applyShortcutGimbal(ServerLevel serverLevel, float targetYawOff, float targetPitchOff,
                                    boolean smooth, int transitionTicks) {
        if (!hasFixture() || !isGimbalMount()) return;
        float curYaw = this.animActive ? this.animToYawOff : 0.0F;
        float curPitch = this.animActive ? this.animToPitchOff : 0.0F;
        this.animActive = true;
        this.animFromColor = this.beamColor;
        this.animToColor = this.beamColor;
        this.animFromYawOff = curYaw;
        this.animToYawOff = Mth.clamp(targetYawOff, -75.0F, 75.0F);
        this.animFromPitchOff = curPitch;
        this.animToPitchOff = Mth.clamp(targetPitchOff, -60.0F, 60.0F);
        this.animStartGameTime = serverLevel.getGameTime();
        this.animDurationTicks = Math.max(1, transitionTicks);
        this.animSmooth = smooth;
        if (needsWorldLightRebuild()) {
            this.lightFieldDirty = true;
        }
        syncToClients();
    }

    private boolean needsWorldLightRebuild() {
        boolean effOn = isEnabled();
        if (effOn != lastProjectedEnabled) {
            return true;
        }
        if (!effOn) {
            return false;
        }
        if (this.brightness != lastProjectedBrightness
                || this.range != lastProjectedRange) {
            return true;
        }
        Vec3 curAim = getCurrentServerAimVector();
        return lastProjectedAim.lengthSqr() < 0.5D || curAim.dot(lastProjectedAim) < 0.985D;
    }

    public void setLocalPower(ServerLevel level, boolean on) {
        if (enabled != on) {
            enabled = on;
            refreshLightField(level);
        }
    }

    public void setLocalBrightness(int value) {
        int next = Mth.clamp(value, 1, 15);
        if (brightness != next) {
            brightness = next;
            onLocalOpticsChanged();
        }
    }

    public void setBeamAngle(int degrees) {
        int next = SpotlightOptics.clampAngle(degrees);
        if (getKind() == FixtureKind.SPOTLIGHT && beamAngle != next) {
            beamAngle = next;
            onLocalOpticsChanged();
        }
    }

    private void onLocalOpticsChanged() {
        if (isEnabled()) {
            lightFieldDirty = true;
        }
        syncToClients();
    }

    public BeamColor cycleBeamColor() {
        BeamColor next = this.beamColor.next();
        this.beamColor = next;
        this.animActive = false;
        syncToClients();
        return next;
    }

    private void updateLitBlockProperty(ServerLevel serverLevel) {
        BlockState bs = getBlockState();
        boolean litVal = isEnabled();
        if (bs.hasProperty(LightFixtureBlock.LIT) && bs.getValue(LightFixtureBlock.LIT) != litVal) {
            bs = bs.setValue(LightFixtureBlock.LIT, litVal);
            serverLevel.setBlock(this.worldPosition, bs, Block.UPDATE_ALL);
        }
    }

    public void refreshLightField(ServerLevel serverLevel) {
        updateLitBlockProperty(serverLevel);

        boolean effOn = isEnabled();
        Vec3 curAim = getCurrentServerAimVector();
        Map<BlockPos, Integer> levels = effOn ? LightFieldEngine.computeLightField(
                serverLevel, worldPosition, getFacing(), curAim, getKind(), brightness, range, beamAngle, isGimbalMount()
        ) : Map.of();
        FixtureLightNodes.get(serverLevel).replace(serverLevel, worldPosition, projectedNodes, levels);
        projectedNodes.clear();
        projectedNodes.addAll(levels.keySet());

        this.lastProjectedEnabled = effOn;
        this.lastProjectedBrightness = this.brightness;
        this.lastProjectedRange = this.range;
        this.lastProjectedAim = curAim;
        this.lightFieldDirty = false;

        syncToClients();
    }

    private void clearLightField(ServerLevel serverLevel) {
        FixtureLightNodes.get(serverLevel).replace(serverLevel, worldPosition, projectedNodes, Map.of());
        projectedNodes.clear();
    }

    public void syncToClients() {
        this.setChanged();
        if (this.level instanceof ServerLevel sl) {
            BlockState bs = getBlockState();
            sl.sendBlockUpdated(this.worldPosition, bs, bs, Block.UPDATE_ALL);
        }
    }

    public void onBroken(ServerLevel serverLevel) {
        clearLightField(serverLevel);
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
            if (be.hasFixture()) {
                be.refreshLightField(serverLevel);
            }
            return;
        }
        if (be.lightFieldDirty) {
            be.dirtyCooldown++;
            if (be.dirtyCooldown >= 8) {
                be.dirtyCooldown = 0;
                be.refreshLightField(serverLevel);
            }
        }
        if (be.isEnabled() && !be.projectedNodes.isEmpty()) {
            be.healTicker++;
            if (be.healTicker >= 60) {
                be.healTicker = 0;
                FixtureLightNodes.get(serverLevel).restore(serverLevel, be.projectedNodes);
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeCommonTag(tag);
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

    private void writeCommonTag(CompoundTag tag) {
        tag.putBoolean("Enabled", enabled);
        tag.putInt("Brightness", brightness);
        tag.putInt("Range", range);
        tag.putInt("BeamAngle", beamAngle);
        tag.putBoolean("VolumetricBeam", showVolumetricBeam);
        tag.putString("BeamColor", beamColor.name());
        tag.putInt("GroupId", groupId);
        if (mountedKind != null) {
            tag.putString("MountedKind", mountedKind.name());
        } else {
            tag.putString("MountedKind", "");
        }
        tag.putFloat("BaseYaw", baseYaw);
        tag.putFloat("BasePitch", basePitch);

        tag.putBoolean("AnimActive", animActive);
        if (animActive) {
            tag.putString("AnimFromCol", animFromColor.name());
            tag.putString("AnimToCol", animToColor.name());
            tag.putFloat("AnimFromYaw", animFromYawOff);
            tag.putFloat("AnimToYaw", animToYawOff);
            tag.putFloat("AnimFromPitch", animFromPitchOff);
            tag.putFloat("AnimToPitch", animToPitchOff);
            tag.putLong("AnimStart", animStartGameTime);
            tag.putInt("AnimDur", animDurationTicks);
            tag.putBoolean("AnimSmooth", animSmooth);
        }

        if (controllerPos != null) {
            tag.putBoolean("HasCtrl", true);
            tag.putInt("CtrlX", controllerPos.getX());
            tag.putInt("CtrlY", controllerPos.getY());
            tag.putInt("CtrlZ", controllerPos.getZ());
        } else {
            tag.putBoolean("HasCtrl", false);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
        this.brightness = tag.contains("Brightness") ? Mth.clamp(tag.getInt("Brightness"), 1, 15) : 15;
        this.range = tag.contains("Range") ? Mth.clamp(tag.getInt("Range"), 1, 56) : 28;
        this.beamAngle = tag.contains("BeamAngle", Tag.TAG_ANY_NUMERIC)
                ? SpotlightOptics.clampAngle(tag.getInt("BeamAngle")) : SpotlightOptics.DEFAULT_ANGLE;
        this.showVolumetricBeam = !tag.contains("VolumetricBeam") || tag.getBoolean("VolumetricBeam");
        this.beamColor = BeamColor.fromName(tag.getString("BeamColor"));
        this.groupId = tag.contains("GroupId") ? Math.floorMod(tag.getInt("GroupId"), 4) : 0;

        String mk = tag.getString("MountedKind");
        this.mountedKind = null;
        if (!mk.isEmpty()) {
            for (FixtureKind fk : FixtureKind.values()) {
                if (fk.name().equalsIgnoreCase(mk)) {
                    this.mountedKind = fk;
                    break;
                }
            }
        }
        this.baseYaw = tag.getFloat("BaseYaw");
        this.basePitch = tag.getFloat("BasePitch");

        this.animActive = tag.getBoolean("AnimActive");
        if (this.animActive) {
            this.animFromColor = BeamColor.fromName(tag.getString("AnimFromCol"));
            this.animToColor = BeamColor.fromName(tag.getString("AnimToCol"));
            this.animFromYawOff = tag.getFloat("AnimFromYaw");
            this.animToYawOff = tag.getFloat("AnimToYaw");
            this.animFromPitchOff = tag.getFloat("AnimFromPitch");
            this.animToPitchOff = tag.getFloat("AnimToPitch");
            this.animStartGameTime = tag.getLong("AnimStart");
            this.animDurationTicks = Math.max(1, tag.getInt("AnimDur"));
            this.animSmooth = tag.getBoolean("AnimSmooth");
        }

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
        writeCommonTag(tag);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
