package com.neolights.block;

import com.mojang.serialization.MapCodec;
import com.neolights.data.FixtureKind;
import com.neolights.item.LightLinkerItem;
import com.neolights.network.ModNetwork;
import com.neolights.registry.ModRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Universal Pan/Tilt Gimbal Luminaire Mount ("万向灯具云台底座").
 * Mounts on any wall, ceiling, or floor; right-click with a Spotlight (or any NeoLights luminaire)
 * to install it onto the articulated yoke, then aim the light beam at any angle (-80..+80 yaw & pitch)!
 */
public class SwivelMountBlock extends BaseEntityBlock {
    public static final MapCodec<SwivelMountBlock> CODEC = simpleCodec(SwivelMountBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty HAS_FIXTURE = BooleanProperty.create("has_fixture");
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    // Empty gimbal bracket shapes
    private static final VoxelShape EMPTY_UP    = Block.box(3, 0, 3, 13, 6, 13);
    private static final VoxelShape EMPTY_DOWN  = Block.box(3, 10, 3, 13, 16, 13);
    private static final VoxelShape EMPTY_NORTH = Block.box(3, 3, 10, 13, 13, 16);
    private static final VoxelShape EMPTY_SOUTH = Block.box(3, 3, 0, 13, 13, 6);
    private static final VoxelShape EMPTY_WEST  = Block.box(10, 3, 3, 16, 13, 13);
    private static final VoxelShape EMPTY_EAST  = Block.box(0, 3, 3, 6, 13, 13);

    // Loaded gimbal + luminaire head shape
    private static final VoxelShape LOADED_SHAPE = Block.box(2, 2, 2, 14, 14, 14);

    public SwivelMountBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(HAS_FIXTURE, false)
                .setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (state.getValue(HAS_FIXTURE)) {
            return LOADED_SHAPE;
        }
        return switch (state.getValue(FACING)) {
            case DOWN -> EMPTY_DOWN;
            case NORTH -> EMPTY_NORTH;
            case SOUTH -> EMPTY_SOUTH;
            case WEST -> EMPTY_WEST;
            case EAST -> EMPTY_EAST;
            default -> EMPTY_UP;
        };
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getClickedFace())
                .setValue(HAS_FIXTURE, false)
                .setValue(LIT, false);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HAS_FIXTURE, LIT);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LightFixtureBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (stack.getItem() instanceof LightLinkerItem) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe && !fixtureBe.hasFixture()) {
            if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof LightFixtureBlock lfb) {
                if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
                    FixtureKind kind = lfb.getKind();
                    fixtureBe.installGimbalFixture(serverLevel, kind);
                    if (!player.getAbilities().instabuild) {
                        stack.shrink(1);
                    }
                    WallControllerBlockEntity nearestCtrl = LightFixtureBlock.findNearestController(serverLevel, pos, 48.0D);
                    if (nearestCtrl != null) {
                        nearestCtrl.registerAndSyncFixture(fixtureBe);
                    }
                    level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 1.35F);
                    player.displayClientMessage(Component.literal(
                            "§a✔ 已将【" + kind.displayName() + "】安装至万向底座 — 右键底座可自由调节发射角度"), true);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe
                && player instanceof ServerPlayer serverPlayer) {
            if (!fixtureBe.hasFixture()) {
                player.displayClientMessage(Component.literal(
                        "§e请手持【远距聚光追光射灯】或其他灯具右键点击此底座进行安装"), true);
                return InteractionResult.CONSUME;
            }
            if (player.isShiftKeyDown()) {
                fixtureBe.togglePower();
                boolean on = fixtureBe.isEnabled();
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, on ? 1.25F : 0.85F);
                player.displayClientMessage(Component.literal(
                        (on ? "§a☀ 已开启云台灯具 " : "§7🌙 已关闭云台灯具 ") + fixtureBe.getKind().displayName()), true);
                return InteractionResult.CONSUME;
            }
            PacketDistributor.sendToPlayer(serverPlayer, ModNetwork.OpenGimbalGuiPayload.fromEntity(fixtureBe));
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof ServerLevel serverLevel && level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe) {
                if (fixtureBe.hasFixture()) {
                    ItemStack mountedDrop = LightFixtureBlockEntity.stackForKind(fixtureBe.getKind());
                    if (!mountedDrop.isEmpty()) {
                        Containers.dropItemStack(serverLevel, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, mountedDrop);
                    }
                }
                fixtureBe.onBroken(serverLevel);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return createTickerHelper(type, ModRegistries.LIGHT_FIXTURE_BE.get(), LightFixtureBlockEntity::serverTick);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.literal("§b360° 万向可调角灯具云台底座 §7(支持射灯/主灯斜向投射)"));
        tooltipComponents.add(Component.literal("§8• 贴墙/吸顶/落地放置后，手持【射灯】右键即可装入云台"));
        tooltipComponents.add(Component.literal("§8• 右键打开角度面板调节俯仰/水平角，或用配对器激光指哪照哪"));
        tooltipComponents.add(Component.literal("§8• 接入灯光总控编程后，可化身自动摆头扫光的舞台摇头灯"));
    }
}
