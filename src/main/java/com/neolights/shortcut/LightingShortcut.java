package com.neolights.shortcut;

import com.neolights.data.BeamColor;
import com.neolights.data.ScenePreset;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * A complete Apple Shortcuts-style lighting automation program:
 * Name + Event Trigger + Ordered List of ActionCards (up to 32 cards).
 */
public record LightingShortcut(
        String name,
        ShortcutTrigger trigger,
        List<ActionCard> cards
) {
    public static final int MAX_CARDS = 32;
    public static final int SLOT_COUNT = 4;

    public LightingShortcut sanitized() {
        String cleanName = (name == null || name.isBlank()) ? "未命名指令" : name.trim();
        if (cleanName.length() > 16) cleanName = cleanName.substring(0, 16);
        List<ActionCard> cleanCards = new ArrayList<>();
        if (cards != null) {
            for (ActionCard c : cards) {
                if (c != null && cleanCards.size() < MAX_CARDS) {
                    cleanCards.add(c.sanitized());
                }
            }
        }
        return new LightingShortcut(
                cleanName,
                trigger == null ? ShortcutTrigger.MANUAL : trigger,
                List.copyOf(cleanCards)
        );
    }

    /**
     * Default 4 ready-to-use Shortcuts pre-installed on every Wall Controller.
     */
    public static List<LightingShortcut> createDefaultSlots() {
        return List.of(
                presetRainbowWave(),
                presetCinemaIntro(),
                presetStageSweep(),
                presetPlayerSensor()
        );
    }

    public static LightingShortcut presetRainbowWave() {
        return new LightingShortcut("彩虹流光秀", ShortcutTrigger.MANUAL, List.of(
                ActionCard.setPower(LightTarget.SPOT_CIRCUIT, 1),
                ActionCard.repeatStart(0),
                ActionCard.setColor(LightTarget.GROUP_1, 1, BeamColor.ICE_CYAN, true, 20),
                ActionCard.waitTicks(10),
                ActionCard.setColor(LightTarget.GROUP_2, 1, BeamColor.NEON_VIOLET, true, 20),
                ActionCard.waitTicks(10),
                ActionCard.setColor(LightTarget.GROUP_3, 1, BeamColor.CRIMSON_RED, true, 20),
                ActionCard.waitTicks(10),
                ActionCard.setColor(LightTarget.GROUP_4, 1, BeamColor.EMERALD_MINT, true, 20),
                ActionCard.waitTicks(10),
                ActionCard.repeatEnd()
        )).sanitized();
    }

    public static LightingShortcut presetCinemaIntro() {
        return new LightingShortcut("开映渐暗仪式", ShortcutTrigger.REDSTONE_RISING, List.of(
                ActionCard.applyScene(ScenePreset.ALL_BRIGHT),
                ActionCard.waitTicks(30),
                ActionCard.setBrightness(LightTarget.MAIN_CIRCUIT, 7, 0),
                ActionCard.setColor(LightTarget.SPOT_CIRCUIT, 0, BeamColor.WARM_GOLD, true, 25),
                ActionCard.waitTicks(30),
                ActionCard.setPower(LightTarget.MAIN_CIRCUIT, 0),
                ActionCard.setBrightness(LightTarget.SPOT_CIRCUIT, 6, 0),
                ActionCard.waitTicks(25),
                ActionCard.applyScene(ScenePreset.CINEMA_DIM)
        )).sanitized();
    }

    public static LightingShortcut presetStageSweep() {
        return new LightingShortcut("舞台摇头追光", ShortcutTrigger.MANUAL, List.of(
                ActionCard.setPower(LightTarget.MAIN_CIRCUIT, 0),
                ActionCard.setPower(LightTarget.AISLE_CIRCUIT, 1),
                ActionCard.repeatStart(0),
                ActionCard.setPower(LightTarget.ODD_GROUPS, 1),
                ActionCard.setPower(LightTarget.EVEN_GROUPS, 0),
                ActionCard.setColor(LightTarget.ODD_GROUPS, 0, BeamColor.ICE_CYAN, true, 20),
                ActionCard.setGimbal(LightTarget.ALL, -35, -10, true, true, true, 25),
                ActionCard.waitTicks(25),
                ActionCard.setPower(LightTarget.ODD_GROUPS, 0),
                ActionCard.setPower(LightTarget.EVEN_GROUPS, 1),
                ActionCard.setColor(LightTarget.EVEN_GROUPS, 0, BeamColor.CRIMSON_RED, true, 20),
                ActionCard.setGimbal(LightTarget.ALL, 35, 5, true, true, true, 25),
                ActionCard.waitTicks(25),
                ActionCard.repeatEnd()
        )).sanitized();
    }

    public static LightingShortcut presetPlayerSensor() {
        return new LightingShortcut("迎宾感应灯", ShortcutTrigger.MANUAL, List.of(
                ActionCard.repeatStart(0),
                ActionCard.ifStart(ShortcutCondition.PLAYER_NEARBY),
                ActionCard.applyScene(ScenePreset.ALL_BRIGHT),
                ActionCard.ifElse(),
                ActionCard.applyScene(ScenePreset.CINEMA_DIM),
                ActionCard.ifEnd(),
                ActionCard.waitTicks(40),
                ActionCard.repeatEnd()
        )).sanitized();
    }

    public static LightingShortcut fromSlotTemplate(int idx) {
        return switch (idx) {
            case 1 -> presetCinemaIntro();
            case 2 -> presetStageSweep();
            case 3 -> presetPlayerSensor();
            default -> presetRainbowWave();
        };
    }

    public void writeBuf(FriendlyByteBuf buf) {
        buf.writeUtf(name, 32);
        buf.writeUtf(trigger.name(), 32);
        int n = Math.min(cards.size(), MAX_CARDS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            cards.get(i).writeBuf(buf);
        }
    }

    public static LightingShortcut readBuf(FriendlyByteBuf buf) {
        String name = buf.readUtf(32);
        ShortcutTrigger trig = ShortcutTrigger.fromName(buf.readUtf(32));
        int n = Math.min(buf.readVarInt(), MAX_CARDS);
        List<ActionCard> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(ActionCard.readBuf(buf));
        }
        return new LightingShortcut(name, trig, list).sanitized();
    }

    public CompoundTag toNbt() {
        CompoundTag t = new CompoundTag();
        t.putString("Name", name);
        t.putString("Trigger", trigger.name());
        ListTag lt = new ListTag();
        for (ActionCard c : cards) {
            lt.add(c.toNbt());
        }
        t.put("Cards", lt);
        return t;
    }

    public static LightingShortcut fromNbt(CompoundTag t) {
        if (t == null || t.isEmpty()) {
            return presetRainbowWave();
        }
        String name = t.getString("Name");
        ShortcutTrigger trig = ShortcutTrigger.fromName(t.getString("Trigger"));
        List<ActionCard> list = new ArrayList<>();
        if (t.contains("Cards", Tag.TAG_LIST)) {
            ListTag lt = t.getList("Cards", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(lt.size(), MAX_CARDS); i++) {
                list.add(ActionCard.fromNbt(lt.getCompound(i)));
            }
        }
        return new LightingShortcut(name, trig, list).sanitized();
    }
}
