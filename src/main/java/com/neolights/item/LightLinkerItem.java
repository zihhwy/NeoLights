package com.neolights.item;

import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.block.WallControllerBlockEntity;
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
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Handheld Wireless Light Linker & Circuit Inspector.
 * Right-click a WallControllerBlock to select it, then right-click any LightFixtureBlock to bind it
 * (or Shift+Right-Click a fixture to unbind it). Holding this tool renders 3D circuit topology lines!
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

        if (be instanceof WallControllerBlockEntity) {
            if (!level.isClientSide) {
                setSelectedController(stack, level, clickedPos);
                level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.55F, 1.35F);
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            "§b📡 已锁定壁挂灯光总控 §f[" + clickedPos.toShortString() + "] §7— 右键灯具进行绑定"), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (be instanceof LightFixtureBlockEntity fixtureBe) {
            if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                if (player != null && player.isShiftKeyDown()) {
                    BlockPos oldCtrlPos = fixtureBe.getControllerPos();
                    if (oldCtrlPos != null && serverLevel.isLoaded(oldCtrlPos)
                            && serverLevel.getBlockEntity(oldCtrlPos) instanceof WallControllerBlockEntity oldCtrl) {
                        oldCtrl.unregisterFixture(clickedPos);
                    }
                    fixtureBe.setControllerPos(null);
                    level.playSound(null, clickedPos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.6F, 0.75F);
                    player.displayClientMessage(Component.literal(
                            "§e已解除该 " + fixtureBe.getKind().displayName() + " 的总控绑定（改为独立控制）"), true);
                    return InteractionResult.CONSUME;
                }

                BlockPos targetCtrlPos = getSelectedControllerPos(stack, level);
                if (targetCtrlPos == null) {
                    if (player != null) {
                        player.displayClientMessage(Component.literal("§c请先右键点击墙上的【壁挂灯光总控】以选择绑定目标"), true);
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
                        player.displayClientMessage(Component.literal("§c所选的壁挂灯光总控不存在或所在区块未加载"), true);
                    }
                    return InteractionResult.CONSUME;
                }

                ctrlBe.registerAndSyncFixture(fixtureBe);
                level.playSound(null, clickedPos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5F, 1.55F);
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            "§a✔ 已将 " + fixtureBe.getKind().displayName()
                                    + " 接入总控 §f[" + targetCtrlPos.toShortString() + "]"), true);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        return InteractionResult.PASS;
    }

    public static void setSelectedController(ItemStack stack, Level level, BlockPos pos) {
        CustomData existing = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = existing.copyTag();
        tag.putBoolean("HasTarget", true);
        tag.putString("Dim", level.dimension().location().toString());
        tag.putInt("CtrlX", pos.getX());
        tag.putInt("CtrlY", pos.getY());
        tag.putInt("CtrlZ", pos.getZ());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    @Nullable
    public static BlockPos getSelectedControllerPos(ItemStack stack, @Nullable Level level) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.getBoolean("HasTarget")) {
            return null;
        }
        if (level != null && tag.contains("Dim")) {
            String dim = level.dimension().location().toString();
            if (!dim.equals(tag.getString("Dim"))) {
                return null;
            }
        }
        return new BlockPos(tag.getInt("CtrlX"), tag.getInt("CtrlY"), tag.getInt("CtrlZ"));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        BlockPos target = getSelectedControllerPos(stack, null);
        if (target != null) {
            tooltipComponents.add(Component.literal("§a当前绑定目标: §f[" + target.toShortString() + "]"));
        } else {
            tooltipComponents.add(Component.literal("§7当前未选择总控面板"));
        }
        tooltipComponents.add(Component.literal("§8• 右键【壁挂灯光总控】锁定目标，再右键灯具进行跨房间绑定"));
        tooltipComponents.add(Component.literal("§8• Shift+右键灯具可解除总控绑定 | 手持时显示 3D 回路连接线"));
    }
}
