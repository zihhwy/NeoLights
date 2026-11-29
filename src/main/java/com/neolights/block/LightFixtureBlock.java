package com.neolights.block;

import com.mojang.serialization.MapCodec;
import com.neolights.data.BeamColor;
import com.neolights.data.FixtureKind;
import com.neolights.registry.ModRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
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
 * FACING points in the direction light is emitted (e.g. clicking the underside of a ceiling sets FACING = DOWN!).
 */
public class LightFixtureBlock extends BaseEntityBlock {
    public static final MapCodec<LightFixtureBlock> CODEC = simpleCodec(p -> new LightFixtureBlock(FixtureKind.PANEL_LIGHT, p));
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    // Flush slim panel shapes (2/16 thick against mounting surface)
    private static final VoxelShape PANEL_DOWN  = Block.box(1, 14, 1, 15, 16, 15);
    private static final VoxelShape PANEL_UP    = Block.box(1, 0, 1, 15, 2, 15);
    private static final VoxelShape PANEL_NORTH = Block.box(1, 1, 14, 15, 15, 16);
    private static final VoxelShape PANEL_SOUTH = Block.box(1, 1, 0, 15, 15, 2);
    private static final VoxelShape PANEL_WEST  = Block.box(14, 1, 1, 16, 15, 15);
    private static final VoxelShape PANEL_EAST  = Block.box(0, 1, 1, 2, 15, 15);

    // Linear LED tube shapes
    private static final VoxelShape TUBE_DOWN   = Block.box(5, 13, 0, 11, 16, 16);
    private static final VoxelShape TUBE_UP     = Block.box(5, 0, 0, 11, 3, 16);
    private static final VoxelShape TUBE_NORTH  = Block.box(0, 6, 13, 16, 10, 16);
    private static final VoxelShape TUBE_SOUTH  = Block.box(0, 6, 0, 16, 10, 3);
    private static final VoxelShape TUBE_WEST   = Block.box(13, 6, 0, 16, 10, 16);
    private static final VoxelShape TUBE_EAST   = Block.box(0, 6, 0, 3, 10, 16);

    // Aisle step baseboard strip shapes
    private static final VoxelShape STEP_UP     = Block.box(0, 0, 5, 16, 2, 11);
    private static final VoxelShape STEP_DOWN   = Block.box(0, 14, 5, 16, 16, 11);
    private static final VoxelShape STEP_NORTH  = Block.box(0, 0, 14, 16, 4, 16);
    private static final VoxelShape STEP_SOUTH  = Block.box(0, 0, 0, 16, 4, 2);
    private static final VoxelShape STEP_WEST   = Block.box(14, 0, 0, 16, 4, 16);
    private static final VoxelShape STEP_EAST   = Block.box(0, 0, 0, 2, 4, 16);

    // Spotlight & Highbay compact housings
    private static final VoxelShape SPOT_HOUSING = Block.box(3, 3, 3, 13, 13, 13);
    private static final VoxelShape HIGHBAY_HOUSING = Block.box(2, 3, 2, 14, 16, 14);

    private final FixtureKind kind;

    public LightFixtureBlock(FixtureKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, kind.ceilingDefault() ? Direction.DOWN : Direction.UP)
                .setValue(LIT, true));
    }

    public FixtureKind getKind() {
        return kind;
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
                case UP -> TUBE_UP;
                case NORTH -> TUBE_NORTH;
                case SOUTH -> TUBE_SOUTH;
                case WEST -> TUBE_WEST;
                case EAST -> TUBE_EAST;
                default -> TUBE_DOWN;
            };
            case AISLE_STEP_LIGHT -> switch (f) {
                case DOWN -> STEP_DOWN;
                case NORTH -> STEP_NORTH;
                case SOUTH -> STEP_SOUTH;
                case WEST -> STEP_WEST;
                case EAST -> STEP_EAST;
                default -> STEP_UP;
            };
            case HIGHBAY_LIGHT -> HIGHBAY_HOUSING;
            case SPOTLIGHT -> SPOT_HOUSING;
        };
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getClickedFace())
                .setValue(LIT, true);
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
        builder.add(FACING, LIT);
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
            WallControllerBlockEntity nearestCtrl = findNearestController(serverLevel, pos, 48.0D);
            if (nearestCtrl != null) {
                nearestCtrl.registerAndSyncFixture(fixtureBe);
                if (placer instanceof Player p) {
                    p.displayClientMessage(Component.literal(
                            "§a✔ " + kind.displayName() + "已自动接入墙面灯光总控 §f[" + nearestCtrl.getBlockPos().toShortString() + "]"),
                            true
                    );
                }
            } else {
                fixtureBe.refreshLightField(serverLevel);
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(pos) instanceof LightFixtureBlockEntity fixtureBe) {
            if (player.isShiftKeyDown() && kind == FixtureKind.SPOTLIGHT) {
                BeamColor next = fixtureBe.cycleBeamColor();
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.6F, 1.35F);
                player.displayClientMessage(Component.literal("✨ 聚光射灯色温已切换为: §b" + next.label()), true);
                return InteractionResult.CONSUME;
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
        tooltipComponents.add(Component.literal("§8• 对天花板/墙壁/地面任意面放置，自动向内侧投射无遮挡强光"));
        tooltipComponents.add(Component.literal("§8• 空手右键单独开关"
                + (kind == FixtureKind.SPOTLIGHT ? " | Shift+右键切换射灯色温" : "")));
        tooltipComponents.add(Component.literal("§8• 放置在【壁挂灯光总控】附近会自动并入总控调光"));
    }

    @Nullable
    private static WallControllerBlockEntity findNearestController(ServerLevel level, BlockPos origin, double maxRadius) {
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
