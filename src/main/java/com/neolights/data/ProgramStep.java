package com.neolights.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

/**
 * Single timeline cue step inside a programmable DMX lighting sequence.
 */
public record ProgramStep(
        BeamColor color,
        int spotBrightness,
        int mainBrightness,
        boolean aisleOn,
        int yawOffsetDeg,
        int pitchOffsetDeg
) {
    public ProgramStep clamped() {
        return new ProgramStep(
                color == null ? BeamColor.COOL_WHITE : color,
                Mth.clamp(spotBrightness, 0, 15),
                Mth.clamp(mainBrightness, 0, 15),
                aisleOn,
                Mth.clamp(yawOffsetDeg, -60, 60),
                Mth.clamp(pitchOffsetDeg, -45, 45)
        );
    }

    public void writeBuf(FriendlyByteBuf buf) {
        buf.writeUtf((color == null ? BeamColor.COOL_WHITE : color).name());
        buf.writeVarInt(spotBrightness);
        buf.writeVarInt(mainBrightness);
        buf.writeBoolean(aisleOn);
        buf.writeVarInt(yawOffsetDeg);
        buf.writeVarInt(pitchOffsetDeg);
    }

    public static ProgramStep readBuf(FriendlyByteBuf buf) {
        return new ProgramStep(
                BeamColor.fromName(buf.readUtf(32)),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readVarInt()
        ).clamped();
    }

    public CompoundTag toNbt() {
        CompoundTag t = new CompoundTag();
        t.putString("Col", (color == null ? BeamColor.COOL_WHITE : color).name());
        t.putInt("SpotB", spotBrightness);
        t.putInt("MainB", mainBrightness);
        t.putBoolean("Aisle", aisleOn);
        t.putInt("Yaw", yawOffsetDeg);
        t.putInt("Pitch", pitchOffsetDeg);
        return t;
    }

    public static ProgramStep fromNbt(CompoundTag t) {
        return new ProgramStep(
                BeamColor.fromName(t.getString("Col")),
                t.getInt("SpotB"),
                t.getInt("MainB"),
                !t.contains("Aisle") || t.getBoolean("Aisle"),
                t.getInt("Yaw"),
                t.getInt("Pitch")
        ).clamped();
    }
}
