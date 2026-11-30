package com.neolights.registry;

import com.neolights.NeoLightsMod;
import com.neolights.block.AirLightNodeBlock;
import com.neolights.block.AisleStepLightBlock;
import com.neolights.block.LightFixtureBlock;
import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.block.MotionSensorBlock;
import com.neolights.block.MotionSensorBlockEntity;
import com.neolights.block.SwivelMountBlock;
import com.neolights.block.WallControllerBlock;
import com.neolights.block.WallControllerBlockEntity;
import com.neolights.data.FixtureKind;
import com.neolights.item.LightLinkerItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ModRegistries {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(NeoLightsMod.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(NeoLightsMod.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, NeoLightsMod.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, NeoLightsMod.MOD_ID);

    // Invisible projected air light emitter (not placed in inventory)
    public static final DeferredBlock<AirLightNodeBlock> LIGHT_NODE_BLOCK = BLOCKS.register("light_node",
            () -> new AirLightNodeBlock(BlockBehaviour.Properties.of()
                    .replaceable()
                    .noCollission()
                    .noLootTable()
                    .air()
                    .pushReaction(PushReaction.DESTROY)
                    .lightLevel(state -> state.getValue(AirLightNodeBlock.LEVEL))));

    // Wall Master Lighting Controller (lightLevel 0 so walls never glow unintentionally)
    public static final DeferredBlock<WallControllerBlock> WALL_CONTROLLER_BLOCK = registerBlockWithItem(
            "wall_controller",
            () -> new WallControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(1.5F, 6.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .lightLevel(state -> 0))
    );

    // Wireless Motion Sensor ("人体感应器")
    public static final DeferredBlock<MotionSensorBlock> MOTION_SENSOR_BLOCK = registerBlockWithItem(
            "motion_sensor",
            () -> new MotionSensorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.2F, 5.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .lightLevel(state -> 0))
    );

    // Universal Pan/Tilt Gimbal Luminaire Mount ("万向灯具云台底座")
    public static final DeferredBlock<SwivelMountBlock> SWIVEL_MOUNT_BLOCK = registerBlockWithItem(
            "swivel_mount",
            () -> new SwivelMountBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.4F, 6.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .lightLevel(state -> 0))
    );

    // 5 Architectural Luminaire Styles — ALL have block lightLevel = 0 so mounting ceilings/walls stay unlit ("灯下黑")!
    public static final DeferredBlock<LightFixtureBlock> PANEL_LIGHT_BLOCK = registerFixture(
            "panel_light", FixtureKind.PANEL_LIGHT);
    public static final DeferredBlock<LightFixtureBlock> HIGHBAY_LIGHT_BLOCK = registerFixture(
            "highbay_light", FixtureKind.HIGHBAY_LIGHT);
    public static final DeferredBlock<LightFixtureBlock> SPOTLIGHT_BLOCK = registerFixture(
            "spotlight", FixtureKind.SPOTLIGHT);
    public static final DeferredBlock<LightFixtureBlock> LINEAR_TUBE_BLOCK = registerFixture(
            "linear_tube", FixtureKind.LINEAR_TUBE);
    public static final DeferredBlock<LightFixtureBlock> AISLE_STEP_LIGHT_BLOCK = registerBlockWithItem(
            "aisle_step_light",
            () -> new AisleStepLightBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(1.0F, 5.0F)
                    .sound(SoundType.LANTERN)
                    .noOcclusion()
                    .lightLevel(state -> 0)));

    // Handheld Wireless Light Linker & Laser Gimbal Aimer
    public static final DeferredItem<LightLinkerItem> LIGHT_LINKER_ITEM = ITEMS.register("light_linker",
            () -> new LightLinkerItem(new Item.Properties().stacksTo(1)));

    // BlockEntity Types
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WallControllerBlockEntity>> WALL_CONTROLLER_BE =
            BLOCK_ENTITIES.register("wall_controller",
                    () -> BlockEntityType.Builder.of(WallControllerBlockEntity::new, WALL_CONTROLLER_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MotionSensorBlockEntity>> MOTION_SENSOR_BE =
            BLOCK_ENTITIES.register("motion_sensor",
                    () -> BlockEntityType.Builder.of(MotionSensorBlockEntity::new, MOTION_SENSOR_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LightFixtureBlockEntity>> LIGHT_FIXTURE_BE =
            BLOCK_ENTITIES.register("light_fixture",
                    () -> BlockEntityType.Builder.of(
                            LightFixtureBlockEntity::new,
                            SWIVEL_MOUNT_BLOCK.get(),
                            PANEL_LIGHT_BLOCK.get(),
                            HIGHBAY_LIGHT_BLOCK.get(),
                            SPOTLIGHT_BLOCK.get(),
                            LINEAR_TUBE_BLOCK.get(),
                            AISLE_STEP_LIGHT_BLOCK.get()
                    ).build(null));

    // Creative Mode Tab
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NEOLIGHTS_TAB =
            CREATIVE_TABS.register("neolights", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.neolights"))
                    .icon(() -> SPOTLIGHT_BLOCK.get().asItem().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(WALL_CONTROLLER_BLOCK.get());
                        output.accept(LIGHT_LINKER_ITEM.get());
                        output.accept(MOTION_SENSOR_BLOCK.get());
                        output.accept(SWIVEL_MOUNT_BLOCK.get());
                        output.accept(SPOTLIGHT_BLOCK.get());
                        output.accept(PANEL_LIGHT_BLOCK.get());
                        output.accept(HIGHBAY_LIGHT_BLOCK.get());
                        output.accept(LINEAR_TUBE_BLOCK.get());
                        output.accept(AISLE_STEP_LIGHT_BLOCK.get());
                    })
                    .build());

    private ModRegistries() {
    }

    private static DeferredBlock<LightFixtureBlock> registerFixture(String name, FixtureKind kind) {
        return registerBlockWithItem(name, () -> new LightFixtureBlock(kind, BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(1.2F, 5.0F)
                .sound(SoundType.LANTERN)
                .noOcclusion()
                .lightLevel(state -> 0)));
    }

    private static <T extends net.minecraft.world.level.block.Block> DeferredBlock<T> registerBlockWithItem(
            String name, Supplier<T> blockSupplier) {
        DeferredBlock<T> block = BLOCKS.register(name, blockSupplier);
        ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);
    }
}
