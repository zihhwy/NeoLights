package com.neolights.block;

import com.mojang.serialization.MapCodec;
import com.neolights.data.BeamColor;
import com.neolights.data.FixtureKind;
import com.neolights.item.LightLinkerItem;
import com.neolights.registry.ModRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 6-Direction Mountable High-Power Architectural Luminaire Block.
 * Supports ROTATED (90-degree in-plane orientation flip when sneaking) for Linear Tubes and Aisle Step Lights.
 */
public class LightFixtureBlock extends BaseEntityBlock {
    public static final MapCodec<LightFixtureBlock> CODEC = simpleCodec(p -> new LightFixtureBlock(FixtureKind.PANEL_LIGHT, p));
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final BooleanProperty ROTATED = BooleanProperty.create("rotated");

    // Flush slim panel shapes
    private static final VoxelShape PANEL_DOWN  = Block.box(1, 14, 1, 15, 16, 15);
    private static final VoxelShape PANEL_UP    = Block.box(1, 0, 1, 15, 2, 15);
    private static final VoxelShape PANEL_NORTH = Block.box(1, 1, 14, 15, 15, 16);
    private static final VoxelShape PANEL_SOUTH = Block.box(1, 1, 0, 15, 15, 2);
    private static final VoxelShape PANEL_WEST  = Block.box(14, 1, 1, 16, 15, 15);
    private static final VoxelShape PANEL_EAST  = Block.box(0, 1, 1, 2, 15, 15);

    // Linear LED tube shapes — rotated=false (Horizontal on walls / X-axis on floor & ceiling)
    private static final VoxelShape TUBE_UP_X    = Block.box(0, 0, 5, 16, 3, 11);
    private static final VoxelShape TUBE_DOWN_X  = Block.box(0, 13, 5, 16, 16, 11);
    private static final VoxelShape TUBE_NORTH_H = Block.box(0, 5, 13, 16, 11, 16);
    private static final VoxelShape TUBE_SOUTH_H = Block.box(0, 5, 0, 16, 11, 3);
    private static final VoxelShape TUBE_WEST_H  = Block.box(13, 5, 0, 16, 11, 16);
    private static final VoxelShape TUBE_EAST_H  = Block.box(0, 5, 0, 3, 11, 16);

    // Linear LED tube shapes — rotated=true (Vertical on walls / Z-axis on floor & ceiling)
    private static final VoxelShape TUBE_UP_Z    = Block.box(5, 0, 0, 11, 3, 16);
    private static final VoxelShape TUBE_DOWN_Z  = Block.box(5, 13, 0, 11, 16, 16);
    private static final VoxelShape TUBE_NORTH_V = Block.box(5, 0, 13, 11, 16, 16);
    private static final VoxelShape TUBE_SOUTH_V = Block.box(5, 0, 0, 11, 16, 3);
    private static final VoxelShape TUBE_WEST_V  = Block.box(13, 0, 5, 16, 16, 11);
    private static final VoxelShape TUBE_EAST_V  = Block.box(0, 0, 5, 3, 16, 11);

    // Spotlight & Highbay compact housings
    private static final VoxelShape SPOT_HOUSING = Block.box(3, 3, 3, 13, 13, 13);
    private static final VoxelShape HIGHBAY_HOUSING = Block.box(2, 3, 2, 14, 16, 14);

    protected final FixtureKind kind;

    public LightFixtureBlock(FixtureKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, kind.ceilingDefault() ? Direction.DOWN : Direction.UP)
                .setValue(LIT, true)
                .setValue(ROTATED, false));
    }

    public FixtureKind getKind() {
        return kind;
    }

    public boolean supportsRotationFlip() {
        return kind == FixtureKind.LINEAR_TUBE || kind == FixtureKind.AISLE_STEP_LIGHT;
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
        Direction f = state.getValue(FACING);
        boolean rot = state.getValue(ROTATED);
        return switch (kind) {
            case PANEL_LIGHT -> switch (f) {
                case UP -> PANEL_UP;
                case NORTH -> PANEL_NORTH;
                case SOUTH -> PANEL_SOUTH;
                case WEST -> PANEL_WEST;
                case EAST -> PANEL_EAST;
                default -> PANEL_DOWN;
            };
            case LINEAR_TUBE -> switch (f) {
                case UP -> rot ? TUBE_UP_Z : TUBE_UP_X;
                case DOWN -> rot ? TUBE_DOWN_Z : TUBE_DOWN_X;
                case NORTH -> rot ? TUBE_NORTH_V : TUBE_NORTH_H;
                case SOUTH -> rot ? TUBE_SOUTH_V : TUBE_SOUTH_H;
                case WEST -> rot ? TUBE_WEST_V : TUBE_WEST_H;
                case EAST -> rot ? TUBE_EAST_V : TUBE_EAST_H;
            };
            case HIGHBAY_LIGHT -> HIGHBAY_HOUSING;
            case SPOTLIGHT, AISLE_STEP_LIGHT -> SPOT_HOUSING;
        };
    }

    /**
     * Computes ROTATED for strip fixtures:
     * - On Walls: standing = Horizontal (false), sneaking = Vertical (true).
     * - On Floor/Ceiling: standing = perpendicular to player look (across the aisle),
     *   sneaking = parallel to player look (running lengthwise down the aisle!).
     */
    protected boolean computeStripRotated(BlockPlaceContext context, Direction clickedFace) {
        if (!supportsRotationFlip()) {
            return false;
        }
        boolean sneaking = context.isSecondaryUseActive();
        if (clickedFace.getAxis().isHorizontal()) {
            return sneaking;
        }
        // On UP/DOWN: player looking N/S -> across is X (false), lengthwise is Z (true).
        // Player looking E/W -> across is Z (true), lengthwise is X (false).
        boolean defaultRotated = context.getHorizontalDirection().getAxis() == Direction.Axis.X;
        return sneaking ? !defaultRotated : defaultRotated;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clicked = context.getClickedFace();
        return this.defaultBlockState()
                .setValue(FACING, clicked)
                .setValue(LIT, true)
                .setValue(ROTATED, computeStripRotated(context, clicked));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState next = state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        if (supportsRotationFlip() && (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90)
                && next.getValue(FACING).getAxis() == Direction.Axis.Y) {
            next = next.setValue(ROTATED, !next.getValue(ROTATED));
        }
        return next;
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, ROTATED);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LightFixtureBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel serverLevel && level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe) {
            fixtureBe.refreshLightField(serverLevel);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (stack.getItem() instanceof LightLinkerItem) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe) {
            if (player.isShiftKeyDown()) {
                if (kind == FixtureKind.SPOTLIGHT) {
                    BeamColor next = fixtureBe.cycleBeamColor();
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.6F, 1.35F);
                    player.displayClientMessage(Component.literal("✨ 聚光射灯色温已切换为: §b" + next.label()), true);
                    return InteractionResult.CONSUME;
                }
                if (supportsRotationFlip()) {
                    boolean nextRot = !state.getValue(ROTATED);
                    level.setBlock(pos, state.setValue(ROTATED, nextRot), Block.UPDATE_ALL);
                    level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.55F, 1.25F);
                    player.displayClientMessage(Component.literal(
                            "§b↻ 已切换 " + kind.displayName() + " 方向为: §f" + (nextRot ? "纵向 (90°)" : "横向 (0°)")), true);
                    return InteractionResult.CONSUME;
                }
            }
            fixtureBe.togglePower();
            boolean nowOn = fixtureBe.isEnabled();
            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.5F, nowOn ? 1.2F : 0.85F);
            player.displayClientMessage(Component.literal(
                    (nowOn ? "§a☀ 已开启 " : "§7🌙 已关闭 ") + kind.displayName()
                            + " §8(亮度 " + fixtureBe.getBrightness() + " / 射程 " + fixtureBe.getRange() + "格)"),
                    true
            );
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            if (level instanceof ServerLevel serverLevel && level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe) {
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
        tooltipComponents.add(Component.literal("§7所属回路: §b" + kind.category().label()
                + " §7| 最大射程: §e" + kind.maxRange() + " 格"));
        tooltipComponents.add(Component.literal("§8• 仅沿发射方向照亮前方目标，安装面保持暗场不泛光"));
        if (supportsRotationFlip()) {
            tooltipComponents.add(Component.literal("§b• 下蹲放置可切换横/纵方向（已放置后 Shift+右键 也可原地旋转 90°）"));
        } else if (kind == FixtureKind.SPOTLIGHT) {
            tooltipComponents.add(Component.literal("§8• 空手右键单独开关 | Shift+右键切换射灯色温"));
        }
    }

    @Nullable
    public static WallControllerBlockEntity findNearestController(ServerLevel level, BlockPos origin, double maxRadius) {
        int cx0 = origin.getX() >> 4;
        int cz0 = origin.getZ() >> 4;
        int cr = ((int) Math.ceil(maxRadius)) >> 4;
        WallControllerBlockEntity best = null;
        double bestDistSq = maxRadius * maxRadius;

        for (int dx = -cr; dx <= cr; dx++) {
            for (int dz = -cr; dz <= cr; dz++) {
                if (!level.hasChunk(cx0 + dx, cz0 + dz)) continue;
                LevelChunk chunk = level.getChunk(cx0 + dx, cz0 + dz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof WallControllerBlockEntity ctrl) {
                        double dSq = be.getBlockPos().distSqr(origin);
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            best = ctrl;
                        }
                    }
                }
            }
        }
        return best;
    }
}
