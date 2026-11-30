package com.neolights.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

/**
 * Immutable snapshot of the 3-circuit lighting state, DMX program configuration,
 * active cue step, and bound fixture counts for a WallControllerBlockEntity.
 */
public record ControllerStateSnapshot(
        boolean masterOn,
        boolean mainOn,
        int mainBrightness,
        int mainRange,
        boolean spotOn,
        int spotBrightness,
        int spotRange,
        boolean spotBeamVisible,
        BeamColor spotColor,
        boolean aisleOn,
        int aisleBrightness,
        int aisleRange,
        LightProgram program,
        int activeStepIndex,
        int mainCount,
        int spotCount,
        int aisleCount
) {
    public static ControllerStateSnapshot createDefault() {
        return new ControllerStateSnapshot(
                true,
                true, 15, 32,
                true, 15, 40, true, BeamColor.COOL_WHITE,
                true, 5, 3,
                LightProgram.rainbowCycle(false),
                0,
                0, 0, 0
        );
    }

    public int totalCount() {
        return mainCount + spotCount + aisleCount;
    }

    public ControllerStateSnapshot clamped() {
        LightProgram cleanProg = (program == null ? LightProgram.rainbowCycle(false) : program).sanitized();
        return new ControllerStateSnapshot(
                masterOn,
                mainOn,
                Mth.clamp(mainBrightness, 1, 15),
                Mth.clamp(mainRange, 4, 48),
                spotOn,
                Mth.clamp(spotBrightness, 1, 15),
                Mth.clamp(spotRange, 6, 56),
                spotBeamVisible,
                spotColor == null ? BeamColor.COOL_WHITE : spotColor,
                aisleOn,
                Mth.clamp(aisleBrightness, 1, 15),
                Mth.clamp(aisleRange, 1, 12),
                cleanProg,
                Mth.clamp(activeStepIndex, 0, Math.max(0, cleanProg.steps().size() - 1)),
                Math.max(0, mainCount),
                Math.max(0, spotCount),
                Math.max(0, aisleCount)
        );
    }

    public ControllerStateSnapshot withProgram(LightProgram newProgram) {
        return new ControllerStateSnapshot(
                masterOn,
                mainOn, mainBrightness, mainRange,
                spotOn, spotBrightness, spotRange, spotBeamVisible, spotColor,
                aisleOn, aisleBrightness, aisleRange,
                newProgram, activeStepIndex,
                mainCount, spotCount, aisleCount
        ).clamped();
    }

    public void writeBuf(FriendlyByteBuf buf) {
        buf.writeBoolean(masterOn);
        buf.writeBoolean(mainOn);
        buf.writeVarInt(mainBrightness);
        buf.writeVarInt(mainRange);
        buf.writeBoolean(spotOn);
        buf.writeVarInt(spotBrightness);
        buf.writeVarInt(spotRange);
        buf.writeBoolean(spotBeamVisible);
        buf.writeUtf((spotColor == null ? BeamColor.COOL_WHITE : spotColor).name());
        buf.writeBoolean(aisleOn);
        buf.writeVarInt(aisleBrightness);
        buf.writeVarInt(aisleRange);
        (program == null ? LightProgram.rainbowCycle(false) : program).writeBuf(buf);
        buf.writeVarInt(activeStepIndex);
        buf.writeVarInt(mainCount);
        buf.writeVarInt(spotCount);
        buf.writeVarInt(aisleCount);
    }

    public static ControllerStateSnapshot readBuf(FriendlyByteBuf buf) {
        return new ControllerStateSnapshot(
                buf.readBoolean(),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
                BeamColor.fromName(buf.readUtf(32)),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt(),
                LightProgram.readBuf(buf),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readVarInt()
        ).clamped();
    }

    public void saveNbt(CompoundTag tag) {
        tag.putBoolean("MasterOn", masterOn);
        tag.putBoolean("MainOn", mainOn);
        tag.putInt("MainBrightness", mainBrightness);
        tag.putInt("MainRange", mainRange);
        tag.putBoolean("SpotOn", spotOn);
        tag.putInt("SpotBrightness", spotBrightness);
        tag.putInt("SpotRange", spotRange);
        tag.putBoolean("SpotBeamVisible", spotBeamVisible);
        tag.putString("SpotColor", (spotColor == null ? BeamColor.COOL_WHITE : spotColor).name());
        tag.putBoolean("AisleOn", aisleOn);
        tag.putInt("AisleBrightness", aisleBrightness);
        tag.putInt("AisleRange", aisleRange);
        tag.put("Program", (program == null ? LightProgram.rainbowCycle(false) : program).toNbt());
        tag.putInt("ActiveStep", activeStepIndex);
    }

    public static ControllerStateSnapshot loadNbt(CompoundTag tag) {
        ControllerStateSnapshot def = createDefault();
        LightProgram prog = tag.contains("Program")
                ? LightProgram.fromNbt(tag.getCompound("Program"))
                : def.program();
        return new ControllerStateSnapshot(
                !tag.contains("MasterOn") || tag.getBoolean("MasterOn"),
                !tag.contains("MainOn") || tag.getBoolean("MainOn"),
                tag.contains("MainBrightness") ? tag.getInt("MainBrightness") : def.mainBrightness(),
                tag.contains("MainRange") ? tag.getInt("MainRange") : def.mainRange(),
                !tag.contains("SpotOn") || tag.getBoolean("SpotOn"),
                tag.contains("SpotBrightness") ? tag.getInt("SpotBrightness") : def.spotBrightness(),
                tag.contains("SpotRange") ? tag.getInt("SpotRange") : def.spotRange(),
                !tag.contains("SpotBeamVisible") || tag.getBoolean("SpotBeamVisible"),
                tag.contains("SpotColor") ? BeamColor.fromName(tag.getString("SpotColor")) : def.spotColor(),
                !tag.contains("AisleOn") || tag.getBoolean("AisleOn"),
                tag.contains("AisleBrightness") ? tag.getInt("AisleBrightness") : def.aisleBrightness(),
                tag.contains("AisleRange") ? tag.getInt("AisleRange") : def.aisleRange(),
                prog,
                tag.getInt("ActiveStep"),
                0, 0, 0
        ).clamped();
    }
}
