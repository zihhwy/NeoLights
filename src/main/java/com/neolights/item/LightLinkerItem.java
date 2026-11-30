package com.neolights.item;

import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.block.MotionSensorBlockEntity;
import com.neolights.block.WallControllerBlockEntity;
import com.neolights.util.GimbalMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Handheld Wireless Light Linker & Laser Gimbal Aimer.
 * Mode 1 (Controller Binding): Right-click a WallControllerBlock, then right-click fixtures to bind (Shift+Right-Click non-gimbal fixture to unbind).
 * Mode 2 (Laser Target Aiming): Shift+Right-Click a SwivelMountBlock (with fixture) to lock it, then right-click ANY block in the room to aim the light beam directly at that spot!
 */
public class LightLinkerItem extends Item {
    private static final double MAX_LINK_DISTANCE_SQ = 96.0D * 96.0D;

    public LightLinkerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos clickedPos = context.getClickedPos();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        BlockEntity be = level.getBlockEntity(clickedPos);

        // 1. Clicking Wall Controller -> switch to Controller Binding mode
        if (be instanceof WallControllerBlockEntity ctrlBe) {
            if (!level.isClientSide) {
                setSelectedController(stack, level, clickedPos);
                level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, 1.35F);
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            "§b📡 已锁定总控 §f[" + clickedPos.toShortString() + "] §7(当前管辖 §e"
                                    + ctrlBe.getBoundFixtures().size() + " §7盏) — 右键灯具绑定/转绑，再点解绑"), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 1b. Clicking Motion Sensor -> either bind to locked Wall Controller, or lock Sensor for direct fixture linking!
        if (be instanceof MotionSensorBlockEntity sensorBe) {
            if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                BlockPos lockedCtrl = getSelectedControllerPos(stack, level);
                boolean inCtrlMode = isCtrlMode(stack) && lockedCtrl != null;
                boolean sneak = player != null && player.isShiftKeyDown();

                if (!sneak && inCtrlMode && serverLevel.isLoaded(lockedCtrl)
                        && serverLevel.getBlockEntity(lockedCtrl) instanceof WallControllerBlockEntity ctrlBe) {
                    if (lockedCtrl.distSqr(clickedPos) > MAX_LINK_DISTANCE_SQ) {
                        if (player != null) {
                            player.displayClientMessage(Component.literal("§c感应器距离总控超过 96 格上限"), true);
                        }
                        return InteractionResult.CONSUME;
                    }
                    boolean nowBound = ctrlBe.registerSensor(sensorBe);
                    level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, nowBound ? 1.5F : 0.8F);
                    if (player != null) {
                        player.displayClientMessage(Component.literal(nowBound
                                ? "§a✔ 已将人体感应器接入总控 §f[" + lockedCtrl.toShortString() + "]"
                                : "§e已将人体感应器从总控 §f[" + lockedCtrl.toShortString() + "] §e解除绑定"), true);
                    }
                    return InteractionResult.CONSUME;
                }

                // Lock this Motion Sensor for direct fixture linking!
                setSelectedSensor(stack, level, clickedPos);
                level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, 1.4F);
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            "§a📡 已锁定人体感应器 §f[" + clickedPos.toShortString() + "] §7(直连模式，当前 "
                                    + sensorBe.getDirectFixtures().size() + " 盏) — 右键灯具直连/断开"), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 2. Shift + Clicking a loaded Gimbal Mount -> switch to Laser Target Aiming mode!
        if (be instanceof LightFixtureBlockEntity fixtureBe && fixtureBe.isGimbalMount() && fixtureBe.hasFixture()
                && player != null && player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                setSelectedGimbal(stack, level, clickedPos);
                level.playSound(null, clickedPos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.4F);
                player.displayClientMessage(Component.literal(
                        "§d🎯 激光瞄准模式：已锁定万向底座 §f[" + clickedPos.toShortString() + "] §7— 右键任意地面/墙面使光束对准该点！"), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 3. If currently in Laser Aiming mode and clicking ANY target block (not the gimbal itself) -> aim gimbal at it!
        BlockPos aimingGimbalPos = getSelectedGimbalPos(stack, level);
        if (aimingGimbalPos != null && !aimingGimbalPos.equals(clickedPos) && !(be instanceof LightFixtureBlockEntity)) {
            if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                if (serverLevel.isLoaded(aimingGimbalPos)
                        && serverLevel.getBlockEntity(aimingGimbalPos) instanceof LightFixtureBlockEntity gimbalBe
                        && gimbalBe.isGimbalMount() && gimbalBe.hasFixture()) {
                    Vec3 targetPoint = context.getClickLocation();
                    float[] angles = GimbalMath.computeAnglesToTarget(
                            gimbalBe.getFacing(), Vec3.atCenterOf(aimingGimbalPos), targetPoint);
                    gimbalBe.setGimbalAngles(serverLevel, angles[0], angles[1]);
                    level.playSound(null, clickedPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.65F, 1.45F);
                    if (player != null) {
                        player.displayClientMessage(Component.literal(
                                "§a🎯 光束已对准目标点 §7(水平 " + (int) angles[0] + "° / 俯仰 " + (int) angles[1] + "°)"), true);
                    }
                    return InteractionResult.CONSUME;
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // 4. Clicking a Light Fixture (or loaded Gimbal Mount) in Sensor Direct Mode OR Controller Binding Mode
        if (be instanceof LightFixtureBlockEntity fixtureBe && fixtureBe.hasFixture()) {
            if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                BlockPos targetSensorPos = getSelectedSensorPos(stack, level);
                if (targetSensorPos != null) {
                    if (targetSensorPos.distSqr(clickedPos) > MAX_LINK_DISTANCE_SQ) {
                        if (player != null) {
                            player.displayClientMessage(Component.literal("§c距离人体感应器超过 96 格上限"), true);
                        }
                        return InteractionResult.CONSUME;
                    }
                    if (!serverLevel.isLoaded(targetSensorPos)
                            || !(serverLevel.getBlockEntity(targetSensorPos) instanceof MotionSensorBlockEntity sensorBe)) {
                        if (player != null) {
                            player.displayClientMessage(Component.literal("§c所选的人体感应器不存在或区块未加载"), true);
                        }
                        return InteractionResult.CONSUME;
                    }
                    boolean nowLinked = sensorBe.toggleDirectFixture(serverLevel, clickedPos);
                    level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, nowLinked ? 1.55F : 0.8F);
                    if (player != null) {
                        player.displayClientMessage(Component.literal(nowLinked
                                ? ("§a✔ 已将 " + fixtureBe.getKind().displayName() + " 直连至人体感应器 §f[" + targetSensorPos.toShortString() + "]")
                                : ("§e已将 " + fixtureBe.getKind().displayName() + " 与人体感应器断开直连")), true);
                    }
                    return InteractionResult.CONSUME;
                }

                if (player != null && player.isShiftKeyDown() && !fixtureBe.isGimbalMount()) {
                    BlockPos oldCtrlPos = fixtureBe.getControllerPos();
                    if (oldCtrlPos != null && serverLevel.isLoaded(oldCtrlPos)
                            && serverLevel.getBlockEntity(oldCtrlPos) instanceof WallControllerBlockEntity oldCtrl) {
                        oldCtrl.unregisterFixture(clickedPos);
                    }
                    fixtureBe.setControllerPos(null);
                    level.playSound(null, clickedPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6F, 0.75F);
                    player.displayClientMessage(Component.literal(
                            "§e已解除该 " + fixtureBe.getKind().displayName() + " 的总控绑定"), true);
                    return InteractionResult.CONSUME;
                }

                BlockPos targetCtrlPos = getSelectedControllerPos(stack, level);
                if (targetCtrlPos == null) {
                    if (player != null) {
                        player.displayClientMessage(Component.literal(
                                "§c请先右键点击【壁挂灯光总控】（或 Shift+右键万向底座进入激光对准模式）"), true);
                    }
                    return InteractionResult.CONSUME;
                }
                if (targetCtrlPos.distSqr(clickedPos) > MAX_LINK_DISTANCE_SQ) {
                    if (player != null) {
                        player.displayClientMessage(Component.literal("§c距离超过 96 格无线组网距离上限"), true);
                    }
                    return InteractionResult.CONSUME;
                }
                if (!serverLevel.isLoaded(targetCtrlPos)
                        || !(serverLevel.getBlockEntity(targetCtrlPos) instanceof WallControllerBlockEntity ctrlBe)) {
                    if (player != null) {
                        player.displayClientMessage(Component.literal("§c所选的壁挂灯光总控不存在或区块未加载"), true);
                    }
                    return InteractionResult.CONSUME;
                }

                BlockPos prevCtrl = fixtureBe.getControllerPos();
                if (targetCtrlPos.equals(prevCtrl)) {
                    // Clicking an already-bound fixture toggles it OFF (unbinds cleanly!)
                    ctrlBe.unregisterFixture(clickedPos);
                    fixtureBe.setControllerPos(null);
                    level.playSound(null, clickedPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6F, 0.78F);
                    if (player != null) {
                        player.displayClientMessage(Component.literal(
                                "§e已将 " + fixtureBe.getKind().displayName()
                                        + " 从总控 §f[" + targetCtrlPos.toShortString() + "] §e解除绑定"), true);
                    }
                    return InteractionResult.CONSUME;
                }

                boolean transferred = prevCtrl != null && !targetCtrlPos.equals(prevCtrl);
                ctrlBe.registerAndSyncFixture(fixtureBe);
                level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, 1.55F);
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            (transferred ? "§a⇄ 已将 " : "§a✔ 已将 ") + fixtureBe.getKind().displayName()
                                    + (transferred ? " 从旧总控转绑至总控 §f[" : " 绑定至总控 §f[")
                                    + targetCtrlPos.toShortString() + "] §7(该控共 "
                                    + ctrlBe.getBoundFixtures().size() + " 盏)"), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        return InteractionResult.PASS;
    }

    public static void setSelectedController(ItemStack stack, Level level, BlockPos pos) {
        CustomData existing = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = existing.copyTag();
        tag.putString("Mode", "CTRL");
        tag.putBoolean("HasTarget", true);
        tag.putString("Dim", level.dimension().location().toString());
        tag.putInt("CtrlX", pos.getX());
        tag.putInt("CtrlY", pos.getY());
        tag.putInt("CtrlZ", pos.getZ());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static void setSelectedSensor(ItemStack stack, Level level, BlockPos pos) {
        CustomData existing = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = existing.copyTag();
        tag.putString("Mode", "SENSOR");
        tag.putString("Dim", level.dimension().location().toString());
        tag.putInt("SenX", pos.getX());
        tag.putInt("SenY", pos.getY());
        tag.putInt("SenZ", pos.getZ());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static boolean isCtrlMode(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && "CTRL".equals(data.copyTag().getString("Mode"));
    }

    @Nullable
    public static BlockPos getSelectedSensorPos(ItemStack stack, @Nullable Level level) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        if (!"SENSOR".equals(tag.getString("Mode"))) return null;
        if (level != null && tag.contains("Dim") && !level.dimension().location().toString().equals(tag.getString("Dim"))) {
            return null;
        }
        return new BlockPos(tag.getInt("SenX"), tag.getInt("SenY"), tag.getInt("SenZ"));
    }

    public static void setSelectedGimbal(ItemStack stack, Level level, BlockPos pos) {
        CustomData existing = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = existing.copyTag();
        tag.putString("Mode", "GIMBAL");
        tag.putString("Dim", level.dimension().location().toString());
        tag.putInt("GimX", pos.getX());
        tag.putInt("GimY", pos.getY());
        tag.putInt("GimZ", pos.getZ());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    @Nullable
    public static BlockPos getSelectedControllerPos(ItemStack stack, @Nullable Level level) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        if (!tag.getBoolean("HasTarget")) return null;
        if (level != null && tag.contains("Dim") && !level.dimension().location().toString().equals(tag.getString("Dim"))) {
            return null;
        }
        return new BlockPos(tag.getInt("CtrlX"), tag.getInt("CtrlY"), tag.getInt("CtrlZ"));
    }

    @Nullable
    public static BlockPos getSelectedGimbalPos(ItemStack stack, @Nullable Level level) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        if (!"GIMBAL".equals(tag.getString("Mode"))) return null;
        if (level != null && tag.contains("Dim") && !level.dimension().location().toString().equals(tag.getString("Dim"))) {
            return null;
        }
        return new BlockPos(tag.getInt("GimX"), tag.getInt("GimY"), tag.getInt("GimZ"));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        BlockPos gimbal = getSelectedGimbalPos(stack, null);
        BlockPos ctrl = getSelectedControllerPos(stack, null);
        if (gimbal != null) {
            tooltipComponents.add(Component.literal("§d🎯 激光瞄准目标云台: §f[" + gimbal.toShortString() + "] §7(右键地面即可对准)"));
        } else if (ctrl != null) {
            tooltipComponents.add(Component.literal("§a📡 当前绑定总控: §f[" + ctrl.toShortString() + "]"));
        } else {
            tooltipComponents.add(Component.literal("§7未锁定总控或云台"));
        }
        tooltipComponents.add(Component.literal("§8• 组网：右键【壁挂灯光总控】锁定，再右键灯具绑定"));
        tooltipComponents.add(Component.literal("§8• 调角：Shift+右键【万向灯具底座】锁定，再右键地面任意位置使射灯指向该处！"));
    }
}
