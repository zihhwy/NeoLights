package com.neolights.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Multi-step lighting choreography program executed by WallControllerBlockEntity.
 */
public record LightProgram(
        boolean running,
        int stepDurationTicks,
        boolean smoothFade,
        boolean loop,
        LinkageMode linkageMode,
        List<ProgramStep> steps
) {
    public static final int MAX_STEPS = 8;

    public LightProgram sanitized() {
        List<ProgramStep> clean = new ArrayList<>();
        if (steps != null) {
            for (ProgramStep s : steps) {
                if (s != null && clean.size() < MAX_STEPS) {
                    clean.add(s.clamped());
                }
            }
        }
        if (clean.isEmpty()) {
            clean.add(new ProgramStep(BeamColor.ICE_CYAN, 15, 0, true, 0, 0));
        }
        return new LightProgram(
                running,
                Mth.clamp(stepDurationTicks, 5, 200),
                smoothFade,
                loop,
                linkageMode == null ? LinkageMode.WAVE_CHASE : linkageMode,
                List.copyOf(clean)
        );
    }

    public LightProgram withRunning(boolean run) {
        return new LightProgram(run, stepDurationTicks, smoothFade, loop, linkageMode, steps).sanitized();
    }

    /**
     * Template 0: 6-color smooth rainbow wave across 4 fixture groups.
     */
    public static LightProgram rainbowCycle(boolean runNow) {
        return new LightProgram(runNow, 25, true, true, LinkageMode.WAVE_CHASE, List.of(
                new ProgramStep(BeamColor.ICE_CYAN, 15, 0, true, -20, 0),
                new ProgramStep(BeamColor.NEON_VIOLET, 15, 0, true, -7, 5),
                new ProgramStep(BeamColor.SAKURA_PINK, 15, 0, true, 7, 0),
                new ProgramStep(BeamColor.CRIMSON_RED, 15, 0, true, 20, -5),
                new ProgramStep(BeamColor.STAGE_AMBER, 15, 0, true, 7, 0),
                new ProgramStep(BeamColor.EMERALD_MINT, 15, 0, true, -7, 5)
        )).sanitized();
    }

    /**
     * Template 1: Sequential 4-group spotlight chaser wave with pan sweep.
     */
    public static LightProgram chaserWave(boolean runNow) {
        return new LightProgram(runNow, 12, false, true, LinkageMode.WAVE_CHASE, List.of(
                new ProgramStep(BeamColor.COOL_WHITE, 15, 0, true, -30, 0),
                new ProgramStep(BeamColor.ICE_CYAN, 8, 0, true, -10, 0),
                new ProgramStep(BeamColor.ICE_CYAN, 0, 0, true, 10, 0),
                new ProgramStep(BeamColor.ICE_CYAN, 0, 0, true, 30, 0)
        )).sanitized();
    }

    /**
     * Template 2: Symmetrical mirror pan/tilt stage beam show.
     */
    public static LightProgram mirrorCrossShow(boolean runNow) {
        return new LightProgram(runNow, 30, true, true, LinkageMode.MIRROR_SYMMETRY, List.of(
                new ProgramStep(BeamColor.STAGE_AMBER, 15, 0, true, -35, -10),
                new ProgramStep(BeamColor.COOL_WHITE, 15, 0, true, 35, 10),
                new ProgramStep(BeamColor.NEON_VIOLET, 15, 0, true, -35, 10),
                new ProgramStep(BeamColor.ICE_CYAN, 15, 0, true, 35, -10)
        )).sanitized();
    }

    /**
     * Template 3: Cinema pre-show dimming sequence (runs once and holds dark auditorium!).
     */
    public static LightProgram cinemaIntroFade(boolean runNow) {
        return new LightProgram(runNow, 40, true, false, LinkageMode.SYNC_ALL, List.of(
                new ProgramStep(BeamColor.WARM_GOLD, 15, 15, true, 0, 0),
                new ProgramStep(BeamColor.WARM_GOLD, 15, 6, true, -15, -5),
                new ProgramStep(BeamColor.STAGE_AMBER, 8, 0, true, 0, -10),
                new ProgramStep(BeamColor.WARM_GOLD, 0, 0, true, 0, 0)
        )).sanitized();
    }

    /**
     * Template 4: Fast odd/even dual-color party strobe.
     */
    public static LightProgram partyStrobe(boolean runNow) {
        return new LightProgram(runNow, 6, false, true, LinkageMode.ODD_EVEN_ALT, List.of(
                new ProgramStep(BeamColor.CRIMSON_RED, 15, 0, true, -25, 0),
                new ProgramStep(BeamColor.CRIMSON_RED, 0, 0, false, -25, 0),
                new ProgramStep(BeamColor.ICE_CYAN, 15, 0, true, 25, 0),
                new ProgramStep(BeamColor.ICE_CYAN, 0, 0, false, 25, 0)
        )).sanitized();
    }

    public static LightProgram fromTemplateId(int id, boolean runNow) {
        return switch (id) {
            case 1 -> chaserWave(runNow);
            case 2 -> mirrorCrossShow(runNow);
            case 3 -> cinemaIntroFade(runNow);
            case 4 -> partyStrobe(runNow);
            default -> rainbowCycle(runNow);
        };
    }

    public void writeBuf(FriendlyByteBuf buf) {
        buf.writeBoolean(running);
        buf.writeVarInt(stepDurationTicks);
        buf.writeBoolean(smoothFade);
        buf.writeBoolean(loop);
        buf.writeUtf((linkageMode == null ? LinkageMode.WAVE_CHASE : linkageMode).name());
        List<ProgramStep> list = steps == null ? List.of() : steps;
        int n = Math.min(list.size(), MAX_STEPS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            list.get(i).writeBuf(buf);
        }
    }

    public static LightProgram readBuf(FriendlyByteBuf buf) {
        boolean running = buf.readBoolean();
        int stepTicks = buf.readVarInt();
        boolean smooth = buf.readBoolean();
        boolean loop = buf.readBoolean();
        LinkageMode mode = LinkageMode.fromName(buf.readUtf(32));
        int n = Math.min(buf.readVarInt(), MAX_STEPS);
        List<ProgramStep> list = new ArrayList<>(Math.max(1, n));
        for (int i = 0; i < n; i++) {
            list.add(ProgramStep.readBuf(buf));
        }
        return new LightProgram(running, stepTicks, smooth, loop, mode, list).sanitized();
    }

    public CompoundTag toNbt() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("Run", running);
        t.putInt("StepTicks", stepDurationTicks);
        t.putBoolean("Smooth", smoothFade);
        t.putBoolean("Loop", loop);
        t.putString("Linkage", (linkageMode == null ? LinkageMode.WAVE_CHASE : linkageMode).name());
        ListTag list = new ListTag();
        if (steps != null) {
            for (ProgramStep s : steps) {
                list.add(s.toNbt());
            }
        }
        t.put("Steps", list);
        return t;
    }

    public static LightProgram fromNbt(CompoundTag t) {
        if (t == null || t.isEmpty()) {
            return rainbowCycle(false);
        }
        boolean run = t.getBoolean("Run");
        int ticks = t.contains("StepTicks") ? t.getInt("StepTicks") : 25;
        boolean smooth = !t.contains("Smooth") || t.getBoolean("Smooth");
        boolean loop = !t.contains("Loop") || t.getBoolean("Loop");
        LinkageMode mode = LinkageMode.fromName(t.getString("Linkage"));
        List<ProgramStep> list = new ArrayList<>();
        if (t.contains("Steps", Tag.TAG_LIST)) {
            ListTag lt = t.getList("Steps", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(lt.size(), MAX_STEPS); i++) {
                list.add(ProgramStep.fromNbt(lt.getCompound(i)));
            }
        }
        return new LightProgram(run, ticks, smooth, loop, mode, list).sanitized();
    }
}
