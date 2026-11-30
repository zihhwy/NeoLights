package com.neolights.shortcut;

import com.neolights.data.BeamColor;
import com.neolights.data.ScenePreset;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.Mth;

/**
 * Single configurable Apple Shortcuts-style Action Card.
 * Carries clean, compact parameters for lighting control, waits, loops, and conditional branches.
 */
public record ActionCard(
        ActionType type,
        LightTarget target,
        int intParam1,      // powerMode (0=off,1=on,2=toggle) | brightness (1..15) | colorMode (0=fixed,1=next,2=random) | yawDeg | waitTicks | repeatCount (0=infinite)
        int intParam2,      // range (0=keep) | transitionTicks | pitchDeg
        boolean flag1,      // smoothFade | relativeAngles
        boolean flag2,      // mirrorEvenGroups
        BeamColor color,
        ScenePreset scene,
        ShortcutCondition condition
) {
    // Convenient factories
    public static ActionCard setPower(LightTarget target, int powerMode) {
        return new ActionCard(ActionType.SET_POWER, target, Mth.clamp(powerMode, 0, 2), 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard setBrightness(LightTarget target, int brightness, int range) {
        return new ActionCard(ActionType.SET_BRIGHTNESS, target, Mth.clamp(brightness, 1, 15), Math.max(0, range),
                true, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard setColor(LightTarget target, int colorMode, BeamColor color, boolean smooth, int transitionTicks) {
        return new ActionCard(ActionType.SET_COLOR, target, Mth.clamp(colorMode, 0, 2), Mth.clamp(transitionTicks, 5, 100),
                smooth, false, color == null ? BeamColor.ICE_CYAN : color, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard setGimbal(LightTarget target, int yawDeg, int pitchDeg, boolean relative, boolean mirrorEven, boolean smooth, int transitionTicks) {
        // Pack transitionTicks cleanly? We use smooth=flag1, mirrorEven=flag2; relative is encoded or always relative-offset when yaw/pitch within range.
        // Wait: let's keep relative = true by default for smooth stage sweeps, or use intParam1=yaw, intParam2=pitch, flag1=smooth, flag2=mirrorEven!
        return new ActionCard(ActionType.SET_GIMBAL, target, Mth.clamp(yawDeg, -75, 75), Mth.clamp(pitchDeg, -60, 60),
                smooth, mirrorEven, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard applyScene(ScenePreset scene) {
        return new ActionCard(ActionType.APPLY_SCENE, LightTarget.ALL, 0, 0,
                false, false, BeamColor.COOL_WHITE, scene == null ? ScenePreset.ALL_BRIGHT : scene, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard waitTicks(int ticks) {
        return new ActionCard(ActionType.WAIT, LightTarget.ALL, Mth.clamp(ticks, 5, 600), 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard repeatStart(int count) {
        return new ActionCard(ActionType.REPEAT_START, LightTarget.ALL, Mth.clamp(count, 0, 50), 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard repeatEnd() {
        return new ActionCard(ActionType.REPEAT_END, LightTarget.ALL, 0, 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard ifStart(ShortcutCondition condition) {
        return new ActionCard(ActionType.IF_START, LightTarget.ALL, 0, 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, condition == null ? ShortcutCondition.IS_NIGHT : condition);
    }

    public static ActionCard ifElse() {
        return new ActionCard(ActionType.IF_ELSE, LightTarget.ALL, 0, 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public static ActionCard ifEnd() {
        return new ActionCard(ActionType.IF_END, LightTarget.ALL, 0, 0,
                false, false, BeamColor.COOL_WHITE, ScenePreset.ALL_BRIGHT, ShortcutCondition.IS_NIGHT);
    }

    public ActionCard sanitized() {
        return new ActionCard(
                type == null ? ActionType.WAIT : type,
                target == null ? LightTarget.ALL : target,
                intParam1,
                intParam2,
                flag1,
                flag2,
                color == null ? BeamColor.COOL_WHITE : color,
                scene == null ? ScenePreset.ALL_BRIGHT : scene,
                condition == null ? ShortcutCondition.IS_NIGHT : condition
        );
    }

    /**
     * Generates Apple Shortcuts-style natural-language Chinese summary for display on the card.
     */
    public String summaryText() {
        return switch (type) {
            case SET_POWER -> {
                String act = switch (intParam1) {
                    case 0 -> "§c关闭";
                    case 2 -> "§e切换开关";
                    default -> "§a开启";
                };
                yield "将 §b" + target.label() + " §f设为 " + act;
            }
            case SET_BRIGHTNESS -> "将 §b" + target.label() + " §f亮度调至 §e" + Mth.clamp(intParam1, 1, 15)
                    + (intParam2 > 0 ? (" §7(射程" + intParam2 + "格)") : "");
            case SET_COLOR -> {
                String colDesc = switch (intParam1) {
                    case 1 -> "§d下一色循环";
                    case 2 -> "§d随机舞台色";
                    default -> "§f" + color.label();
                };
                String fade = flag1 ? (" §7渐变" + formatSec(Math.max(5, intParam2))) : " §7直切";
                yield "§b" + target.label() + " §f变色 " + colDesc + fade;
            }
            case SET_GIMBAL -> "§b" + target.label() + " §f云台 水平§e"
                    + (intParam1 >= 0 ? "+" : "") + intParam1 + "° §f俯仰§e"
                    + (intParam2 >= 0 ? "+" : "") + intParam2 + "°"
                    + (flag2 ? " §7镜像" : "");
            case APPLY_SCENE -> "应用场景预设: §b" + scene.label();
            case WAIT -> "等待延时 §e" + formatSec(Mth.clamp(intParam1, 5, 600));
            case REPEAT_START -> intParam1 <= 0 ? "重复执行 §a[无限循环]" : ("重复执行 §e[" + intParam1 + " 次]");
            case REPEAT_END -> "§7结束重复";
            case IF_START -> "如果 §d[" + condition.label() + "]";
            case IF_ELSE -> "§d否则";
            case IF_END -> "§7结束如果";
        };
    }

    public static String formatSec(int ticks) {
        float sec = ticks / 20.0F;
        if (Math.abs(sec - Math.round(sec)) < 0.01F) {
            return Math.round(sec) + "秒";
        }
        return String.format("%.2f秒", sec).replaceAll("0+秒$", "秒");
    }

    public void writeBuf(FriendlyByteBuf buf) {
        buf.writeUtf(type.name());
        buf.writeUtf(target.name());
        buf.writeVarInt(intParam1);
        buf.writeVarInt(intParam2);
        buf.writeBoolean(flag1);
        buf.writeBoolean(flag2);
        buf.writeUtf(color.name());
        buf.writeVarInt(scene.ordinal());
        buf.writeUtf(condition.name());
    }

    public static ActionCard readBuf(FriendlyByteBuf buf) {
        return new ActionCard(
                ActionType.fromName(buf.readUtf(32)),
                LightTarget.fromName(buf.readUtf(32)),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readBoolean(),
                BeamColor.fromName(buf.readUtf(32)),
                ScenePreset.fromOrdinal(buf.readVarInt()),
                ShortcutCondition.fromName(buf.readUtf(32))
        ).sanitized();
    }

    public CompoundTag toNbt() {
        CompoundTag t = new CompoundTag();
        t.putString("Type", type.name());
        t.putString("Target", target.name());
        t.putInt("P1", intParam1);
        t.putInt("P2", intParam2);
        t.putBoolean("F1", flag1);
        t.putBoolean("F2", flag2);
        t.putString("Col", color.name());
        t.putInt("Scene", scene.ordinal());
        t.putString("Cond", condition.name());
        return t;
    }

    public static ActionCard fromNbt(CompoundTag t) {
        return new ActionCard(
                ActionType.fromName(t.getString("Type")),
                LightTarget.fromName(t.getString("Target")),
                t.getInt("P1"),
                t.getInt("P2"),
                t.getBoolean("F1"),
                t.getBoolean("F2"),
                BeamColor.fromName(t.getString("Col")),
                ScenePreset.fromOrdinal(t.getInt("Scene")),
                ShortcutCondition.fromName(t.getString("Cond"))
        ).sanitized();
    }
}
