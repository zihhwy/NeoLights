package com.neolights.client;

import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.data.BeamColor;
import com.neolights.data.FixtureKind;
import com.neolights.network.ModNetwork;
import com.neolights.util.GimbalMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Right-docked Live Gimbal Aiming & Group Console for SwivelMountBlock.
 * Leaves the center of the viewport unobstructed so players can watch the 3D spotlight head & light beam
 * pivot in real time as they adjust pitch/yaw!
 */
public class SwivelMountScreen extends Screen {
    private static final int PANEL_W = 216;
    private static final int PANEL_H = 224;

    private final BlockPos pos;
    private FixtureKind kind;
    private boolean enabled;
    private float yawDeg;
    private float pitchDeg;
    private int groupId;
    private BeamColor color;

    private int leftPos;
    private int topPos;

    private FlatBtn powerBtn;
    private FlatBtn colorBtn;
    private FlatBtn groupBtn;

    public SwivelMountScreen(ModNetwork.OpenGimbalGuiPayload init) {
        super(Component.literal("万向灯具云台调角"));
        this.pos = init.pos();
        this.kind = init.kind();
        this.enabled = init.enabled();
        this.yawDeg = init.yawDeg();
        this.pitchDeg = init.pitchDeg();
        this.groupId = init.groupId();
        this.color = init.color();
    }

    public BlockPos getMountPos() {
        return pos;
    }

    public void updateFromServer(ModNetwork.OpenGimbalGuiPayload p) {
        this.kind = p.kind();
        this.enabled = p.enabled();
        this.yawDeg = p.yawDeg();
        this.pitchDeg = p.pitchDeg();
        this.groupId = p.groupId();
        this.color = p.color();
        refreshDynamicLabels();
    }

    @Override
    protected void init() {
        super.init();
        // Dock to the right side so the center 3D view stays completely clear!
        this.leftPos = Math.max(8, this.width - PANEL_W - 14);
        this.topPos = (this.height - PANEL_H) / 2;

        // Row 1: Pitch adjustment (-15, -5, [val], +5, +15)
        int py = topPos + 42;
        addRenderableWidget(new FlatBtn(leftPos + 10, py, 28, 17, Component.literal("-15°"), 0xFF283548,
                b -> setAngles(yawDeg, pitchDeg - 15)));
        addRenderableWidget(new FlatBtn(leftPos + 40, py, 24, 17, Component.literal("-5°"), 0xFF283548,
                b -> setAngles(yawDeg, pitchDeg - 5)));
        addRenderableWidget(new FlatBtn(leftPos + 152, py, 24, 17, Component.literal("+5°"), 0xFF283548,
                b -> setAngles(yawDeg, pitchDeg + 5)));
        addRenderableWidget(new FlatBtn(leftPos + 178, py, 28, 17, Component.literal("+15°"), 0xFF283548,
                b -> setAngles(yawDeg, pitchDeg + 15)));

        // Quick Pitch presets (matching Figure 3 wall-to-floor angles!)
        int qy = topPos + 63;
        addRenderableWidget(new FlatBtn(leftPos + 10, qy, 46, 16, Component.literal("0°正前"), 0xFF223042,
                b -> setAngles(yawDeg, 0)));
        addRenderableWidget(new FlatBtn(leftPos + 60, qy, 46, 16, Component.literal("-30°下倾"), 0xFF244B6B,
                b -> setAngles(yawDeg, -30)));
        addRenderableWidget(new FlatBtn(leftPos + 110, qy, 46, 16, Component.literal("-45°斜射"), 0xFF244B6B,
                b -> setAngles(yawDeg, -45)));
        addRenderableWidget(new FlatBtn(leftPos + 160, qy, 46, 16, Component.literal("-60°深俯"), 0xFF244B6B,
                b -> setAngles(yawDeg, -60)));

        // Row 2: Horizontal Yaw adjustment (-15, -5, [val], +5, +15)
        int yy = topPos + 96;
        addRenderableWidget(new FlatBtn(leftPos + 10, yy, 28, 17, Component.literal("-15°"), 0xFF283548,
                b -> setAngles(yawDeg - 15, pitchDeg)));
        addRenderableWidget(new FlatBtn(leftPos + 40, yy, 24, 17, Component.literal("-5°"), 0xFF283548,
                b -> setAngles(yawDeg - 5, pitchDeg)));
        addRenderableWidget(new FlatBtn(leftPos + 152, yy, 24, 17, Component.literal("+5°"), 0xFF283548,
                b -> setAngles(yawDeg + 5, pitchDeg)));
        addRenderableWidget(new FlatBtn(leftPos + 178, yy, 28, 17, Component.literal("+15°"), 0xFF283548,
                b -> setAngles(yawDeg + 15, pitchDeg)));

        // Aim-at-crosshair & Center reset
        int ay = topPos + 118;
        addRenderableWidget(new FlatBtn(leftPos + 10, ay, 138, 18,
                Component.literal("🎯 对准当前视线落点"), 0xFF5B347A, b -> aimAtPlayerCrosshair()));
        addRenderableWidget(new FlatBtn(leftPos + 152, ay, 54, 18,
                Component.literal("回正归零"), 0xFF334155, b -> setAngles(0, 0)));

        // Power + Group ID
        int gy = topPos + 144;
        this.powerBtn = addRenderableWidget(new FlatBtn(leftPos + 10, gy, 94, 18,
                Component.empty(), 0xFF1E6F46,
                b -> PacketDistributor.sendToServer(ModNetwork.GimbalActionPayload.simple(pos, ModNetwork.GIMBAL_TOGGLE_POWER, 0))));
        this.groupBtn = addRenderableWidget(new FlatBtn(leftPos + 110, gy, 96, 18,
                Component.empty(), 0xFF264966,
                b -> PacketDistributor.sendToServer(ModNetwork.GimbalActionPayload.simple(pos, ModNetwork.GIMBAL_SET_GROUP, (groupId + 1) % 4))));

        // Color selector
        int cy = topPos + 168;
        this.colorBtn = addRenderableWidget(new FlatBtn(leftPos + 10, cy, 196, 18,
                Component.empty(), 0xFF2C3A4F,
                b -> PacketDistributor.sendToServer(ModNetwork.GimbalActionPayload.simple(pos, ModNetwork.GIMBAL_CYCLE_COLOR, 0))));

        // Detach fixture & Close
        int by = topPos + 196;
        addRenderableWidget(new FlatBtn(leftPos + 10, by, 114, 18,
                Component.literal("🔧 拆下底座上的灯具"), 0xFF6B2D36, b -> {
            PacketDistributor.sendToServer(ModNetwork.GimbalActionPayload.simple(pos, ModNetwork.GIMBAL_DETACH_FIXTURE, 0));
            this.onClose();
        }));
        addRenderableWidget(new FlatBtn(leftPos + 130, by, 76, 18,
                Component.literal("完成关闭"), 0xFF374151, b -> this.onClose()));

        refreshDynamicLabels();
    }

    private void setAngles(float newYaw, float newPitch) {
        this.yawDeg = Mth.clamp(Math.round(newYaw), -80.0F, 80.0F);
        this.pitchDeg = Mth.clamp(Math.round(newPitch), -80.0F, 80.0F);
        PacketDistributor.sendToServer(ModNetwork.GimbalActionPayload.setAngles(pos, this.yawDeg, this.pitchDeg));
    }

    private void aimAtPlayerCrosshair() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        HitResult hit = mc.player.pick(72.0D, 1.0F, false);
        Vec3 target = hit.getLocation();
        Direction mountFace = Direction.NORTH;
        if (mc.level.getBlockEntity(pos) instanceof LightFixtureBlockEntity be) {
            mountFace = be.getFacing();
        }
        float[] computed = GimbalMath.computeAnglesToTarget(mountFace, Vec3.atCenterOf(pos), target);
        setAngles(computed[0], computed[1]);
    }

    private void refreshDynamicLabels() {
        if (powerBtn == null) return;
        powerBtn.setMessage(Component.literal(enabled ? "状态: 发光中" : "状态: 已关闭"));
        powerBtn.setAccentBg(enabled ? 0xFF1E6F46 : 0xFF475569);
        groupBtn.setMessage(Component.literal("联动编组: 第 " + (groupId + 1) + " 组"));
        colorBtn.setMessage(Component.literal("光束色温: " + color.label()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Keep world clear — no full-screen dark tint!
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(leftPos, topPos, leftPos + PANEL_W, topPos + PANEL_H, 0xEC101622);
        drawBorder(g, leftPos, topPos, PANEL_W, PANEL_H, 0xFF3B5275);

        g.fill(leftPos + 1, topPos + 1, leftPos + PANEL_W - 1, topPos + 27, 0xFF172234);
        g.drawString(this.font, "§b§l万向云台 §f角度与编组调节", leftPos + 10, topPos + 6, 0xFFFFFFFF, false);
        g.drawString(this.font, "§7承载: §e" + kind.displayName(), leftPos + 10, topPos + 16, 0xFFCBD5E1, false);

        g.drawString(this.font, "§7俯仰倾角 (负值为向地面下倾):", leftPos + 10, topPos + 31, 0xFF94A3B8, false);
        drawPill(g, leftPos + 66, topPos + 42, 84, 17, (pitchDeg >= 0 ? "+" : "") + (int) pitchDeg + "°");

        g.drawString(this.font, "§7水平偏航角 (左右旋转扫光):", leftPos + 10, topPos + 85, 0xFF94A3B8, false);
        drawPill(g, leftPos + 66, topPos + 96, 84, 17, (yawDeg >= 0 ? "+" : "") + (int) yawDeg + "°");

        super.render(g, mouseX, mouseY, partialTick);

        if (colorBtn != null) {
            int sx = colorBtn.getX() + colorBtn.getWidth() - 16;
            int sy = colorBtn.getY() + 5;
            g.fill(sx - 1, sy - 1, sx + 9, sy + 9, 0xFF090D14);
            g.fill(sx, sy, sx + 8, sy + 8, color.argb());
        }
    }

    private void drawPill(GuiGraphics g, int x, int y, int w, int h, String text) {
        g.fill(x, y, x + w, y + h, 0xFF0C111A);
        drawBorder(g, x, y, w, h, 0xFF334766);
        g.drawCenteredString(this.font, text, x + w / 2, y + (h - 8) / 2, 0xFF38BDF8);
    }

    private static void drawBorder(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class FlatBtn extends Button {
        private int accentBg;

        FlatBtn(int x, int y, int w, int h, Component msg, int accentBg, OnPress onPress) {
            super(x, y, w, h, msg, onPress, DEFAULT_NARRATION);
            this.accentBg = accentBg;
        }

        void setAccentBg(int bg) {
            this.accentBg = bg;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int bg = isHoveredOrFocused() ? brighten(accentBg, 26) : accentBg;
            int br = isHoveredOrFocused() ? 0xFF93C5FD : brighten(accentBg, 40);
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
            drawBorder(g, getX(), getY(), getWidth(), getHeight(), br);
            g.drawCenteredString(Minecraft.getInstance().font, getMessage(),
                    getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, 0xFFF8FAFC);
        }

        private static int brighten(int argb, int d) {
            int a = (argb >>> 24) & 0xFF;
            int r = Math.min(255, ((argb >>> 16) & 0xFF) + d);
            int gr = Math.min(255, ((argb >>> 8) & 0xFF) + d);
            int b = Math.min(255, (argb & 0xFF) + d);
            return (a << 24) | (r << 16) | (gr << 8) | b;
        }
    }
}
