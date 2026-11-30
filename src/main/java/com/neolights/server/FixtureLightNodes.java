package com.neolights.server;

import com.neolights.NeoLightsMod;
import com.neolights.block.AirLightNodeBlock;
import com.neolights.registry.ModRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keeps each light node at the highest level currently projected onto it. */
@EventBusSubscriber(modid = NeoLightsMod.MOD_ID)
public final class FixtureLightNodes extends SavedData {
    private static final Factory<FixtureLightNodes> FACTORY =
            new Factory<>(FixtureLightNodes::new, FixtureLightNodes::load, null);

    private final Map<BlockPos, Map<BlockPos, Integer>> contributions = new HashMap<>();
    private final Set<BlockPos> pending = new HashSet<>();

    public static FixtureLightNodes get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "neolights_fixture_nodes");
    }

    public void replace(ServerLevel level, BlockPos fixture, List<BlockPos> previous, Map<BlockPos, Integer> next) {
        for (BlockPos node : previous) {
            if (next.containsKey(node)) {
                continue;
            }
            Map<BlockPos, Integer> owners = contributions.get(node);
            if (owners != null && owners.remove(fixture) != null) {
                if (owners.isEmpty()) {
                    contributions.remove(node);
                }
                setDirty();
            }
            updateNode(level, node);
        }
        next.forEach((node, brightness) -> {
            Map<BlockPos, Integer> owners = contributions.computeIfAbsent(node, key -> new HashMap<>());
            Integer old = owners.put(fixture, brightness);
            if (old == null || old.intValue() != brightness) {
                setDirty();
            }
            updateNode(level, node);
        });
    }

    public void restore(ServerLevel level, List<BlockPos> nodes) {
        for (BlockPos node : nodes) {
            if (level.isLoaded(node)) {
                updateNode(level, node);
            }
        }
    }

    private void updateNode(ServerLevel level, BlockPos node) {
        if (level.isLoaded(node)) {
            applyNode(level, node);
            if (pending.remove(node)) {
                setDirty();
            }
        } else if (pending.add(node)) {
            setDirty();
        }
    }

    private void applyNode(ServerLevel level, BlockPos node) {
        int brightness = 0;
        Map<BlockPos, Integer> owners = contributions.get(node);
        if (owners != null) {
            for (int contribution : owners.values()) {
                brightness = Math.max(brightness, contribution);
            }
        }

        Block block = ModRegistries.LIGHT_NODE_BLOCK.get();
        BlockState current = level.getBlockState(node);
        if (brightness == 0) {
            if (current.is(block)) {
                level.setBlock(node, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        } else if (current.isAir() || (current.is(block) && current.getValue(AirLightNodeBlock.LEVEL) != brightness)) {
            level.setBlock(node, block.defaultBlockState().setValue(AirLightNodeBlock.LEVEL, brightness), Block.UPDATE_ALL);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.getGameTime() % 20 == 0) {
            FixtureLightNodes data = level.getDataStorage().get(FACTORY, "neolights_fixture_nodes");
            if (data != null && data.pending.removeIf(node -> {
                if (!level.isLoaded(node)) {
                    return false;
                }
                data.applyNode(level, node);
                return true;
            })) {
                data.setDirty();
            }
        }
    }

    private static FixtureLightNodes load(CompoundTag tag, HolderLookup.Provider registries) {
        FixtureLightNodes data = new FixtureLightNodes();
        for (Tag entry : tag.getList("Nodes", Tag.TAG_COMPOUND)) {
            CompoundTag node = (CompoundTag) entry;
            Map<BlockPos, Integer> owners = new HashMap<>();
            for (Tag source : node.getList("Sources", Tag.TAG_COMPOUND)) {
                CompoundTag owner = (CompoundTag) source;
                owners.put(BlockPos.of(owner.getLong("Pos")), Math.clamp(owner.getInt("Level"), 1, 15));
            }
            if (!owners.isEmpty()) {
                data.contributions.put(BlockPos.of(node.getLong("Pos")), owners);
            }
        }
        for (long pos : tag.getLongArray("Pending")) {
            data.pending.add(BlockPos.of(pos));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag nodes = new ListTag();
        contributions.forEach((pos, owners) -> {
            CompoundTag node = new CompoundTag();
            node.putLong("Pos", pos.asLong());
            ListTag sources = new ListTag();
            owners.forEach((fixture, brightness) -> {
                CompoundTag owner = new CompoundTag();
                owner.putLong("Pos", fixture.asLong());
                owner.putInt("Level", brightness);
                sources.add(owner);
            });
            node.put("Sources", sources);
            nodes.add(node);
        });
        tag.put("Nodes", nodes);
        tag.putLongArray("Pending", pending.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }
}
