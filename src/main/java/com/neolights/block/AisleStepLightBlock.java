package com.neolights.block;

import com.neolights.data.FixtureKind;
import com.neolights.data.StepMount;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Dedicated Aisle Step Guide Light block.
 * - Zero player collision (never snags your feet on stairs!).
 * - Sneak while placing (or Shift+Right-Click after placing) to flip 90 degrees between transverse & lengthwise!
 * - Automatically snaps flush onto Bottom Slabs (drops -8px onto slab top) and Bottom Stairs (hugs the stair tread nosing)!
 */
public class AisleStepLightBlock extends LightFixtureBlock {
    public static final EnumProperty<StepMount> STEP_MOUNT = EnumProperty.create("step_mount", StepMount.class);

    // Normal surface shapes (rotated=false -> X-strip / wall horizontal; rotated=true -> Z-strip / wall vertical)
    private static final VoxelShape STEP_UP_X    = Block.box(0, 0, 5.5, 16, 1.8, 10.5);
    private static final VoxelShape STEP_UP_Z    = Block.box(5.5, 0, 0, 10.5, 1.8, 16);
    private static final VoxelShape STEP_DOWN_X  = Block.box(0, 14.2, 5.5, 16, 16, 10.5);
    private static final VoxelShape STEP_DOWN_Z  = Block.box(5.5, 14.2, 0, 10.5, 16, 16);
    private static final VoxelShape STEP_NORTH_H = Block.box(0, 5.5, 14.2, 16, 10.5, 16);
    private static final VoxelShape STEP_NORTH_V = Block.box(5.5, 0, 14.2, 10.5, 16, 16);
    private static final VoxelShape STEP_SOUTH_H = Block.box(0, 5.5, 0, 16, 10.5, 1.8);
    private static final VoxelShape STEP_SOUTH_V = Block.box(5.5, 0, 0, 10.5, 16, 1.8);
    private static final VoxelShape STEP_WEST_H  = Block.box(14.2, 5.5, 0, 16, 10.5, 16);
    private static final VoxelShape STEP_WEST_V  = Block.box(14.2, 0, 5.5, 16, 16, 10.5);
    private static final VoxelShape STEP_EAST_H  = Block.box(0, 5.5, 0, 1.8, 10.5, 16);
    private static final VoxelShape STEP_EAST_V  = Block.box(0, 0, 5.5, 1.8, 16, 10.5);

    // Slab-dropped selection shapes (flush on the half-slab surface below)
    private static final VoxelShape SLAB_X = Shapes.or(Block.box(0, -8, 5.5, 16, -6.2, 10.5), Block.box(0, 0, 5.5, 16, 0.4, 10.5));
    private static final VoxelShape SLAB_Z = Shapes.or(Block.box(5.5, -8, 0, 10.5, -6.2, 16), Block.box(5.5, 0, 0, 10.5, 0.4, 16));

    // Stair tread nosing shapes (sits cleanly on the solid upper tread edge!)
    private static final VoxelShape STAIR_N = Block.box(0, 0, 2.5, 16, 1.8, 7.5);
    private static final VoxelShape STAIR_S = Block.box(0, 0, 8.5, 16, 1.8, 13.5);
    private static final VoxelShape STAIR_E = Block.box(8.5, 0, 0, 13.5, 1.8, 16);
    private static final VoxelShape STAIR_W = Block.box(2.5, 0, 0, 7.5, 1.8, 16);

    public AisleStepLightBlock(Properties properties) {
        super(FixtureKind.AISLE_STEP_LIGHT, properties);
        this.registerDefaultState(this.defaultBlockState().setValue(STEP_MOUNT, StepMount.NORMAL));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(STEP_MOUNT);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // Walk smoothly over aisle step strips & stair nosings without tripping!
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        StepMount sm = state.getValue(STEP_MOUNT);
        boolean rot = state.getValue(ROTATED);
        if (sm == StepMount.SLAB_DROP) {
            return rot ? SLAB_Z : SLAB_X;
        }
        if (sm == StepMount.STAIR_NORTH) return STAIR_N;
        if (sm == StepMount.STAIR_SOUTH) return STAIR_S;
        if (sm == StepMount.STAIR_EAST) return STAIR_E;
        if (sm == StepMount.STAIR_WEST) return STAIR_W;

        return switch (state.getValue(FACING)) {
            case UP -> rot ? STEP_UP_Z : STEP_UP_X;
            case DOWN -> rot ? STEP_DOWN_Z : STEP_DOWN_X;
            case NORTH -> rot ? STEP_NORTH_V : STEP_NORTH_H;
            case SOUTH -> rot ? STEP_SOUTH_V : STEP_SOUTH_H;
            case WEST -> rot ? STEP_WEST_V : STEP_WEST_H;
            case EAST -> rot ? STEP_EAST_V : STEP_EAST_H;
        };
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clicked = context.getClickedFace();
        BlockPos pos = context.getClickedPos();
        BlockState below = context.getLevel().getBlockState(pos.below());

        // Automatically snap onto Bottom Slabs or Bottom Stairs when placing on top of them!
        if (clicked == Direction.UP) {
            if (below.getBlock() instanceof SlabBlock && below.getValue(SlabBlock.TYPE) == SlabType.BOTTOM) {
                return this.defaultBlockState()
                        .setValue(FACING, Direction.UP)
                        .setValue(LIT, true)
                        .setValue(ROTATED, computeStripRotated(context, Direction.UP))
                        .setValue(STEP_MOUNT, StepMount.SLAB_DROP);
            }
            if (below.getBlock() instanceof StairBlock && below.getValue(StairBlock.HALF) == Half.BOTTOM) {
                Direction stairFacing = below.getValue(StairBlock.FACING);
                boolean stairAlongZ = stairFacing.getAxis() == Direction.Axis.X;
                return this.defaultBlockState()
                        .setValue(FACING, Direction.UP)
                        .setValue(LIT, true)
                        .setValue(ROTATED, stairAlongZ)
                        .setValue(STEP_MOUNT, StepMount.fromStairFacing(stairFacing));
            }
        }

        return this.defaultBlockState()
                .setValue(FACING, clicked)
                .setValue(LIT, true)
                .setValue(ROTATED, computeStripRotated(context, clicked))
                .setValue(STEP_MOUNT, StepMount.NORMAL);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        tooltipComponents.add(Component.literal("§e• 支持直接放置在【楼梯台阶】与【下半砖】上，自动贴合踏板且不卡脚！"));
    }
}
