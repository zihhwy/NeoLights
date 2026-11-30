package com.neolights.client;

import com.neolights.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Clean settings panel for MotionSensorBlock ("人体感应器").
 * Features the independent direct-light switch, detection radius, hold-off delay,
 * and binding summary for both Wall Controller & Direct Fixtures.
 */
public class MotionSensorScreen extends Screen {
    private static final int PANEL_W = 248;
    private static final int PANEL_H = 196;

    private final BlockPos pos;
    private boolean directControlEnabled;
    private int detectRadius;
    private int holdSeconds;
    private boolean triggered;
    private int directFixtureCount;
    private boolean hasController;
    private BlockPos controllerPos;

    private int leftPos;
    private int topPos;

    public MotionSensorScreen(ModNetwork.OpenSensorGuiPayload init) {
        super(Component.literal("人体感应器设置"));
        this.pos = init.pos();
        applyPayload(init);
    }

    public BlockPos getSensorPos() {
        return pos;
    }

    public void updateFromServer(ModNetwork.OpenSensorGuiPayload p) {
        applyPayload(p);
        rebuildWidgets();
    }

    private void applyPayload(ModNetwork.OpenSensorGuiPayload p) {
        this.directControlEnabled = p.directControlEnabled();
        this.detectRadius = p.detectRadius();
        this.holdSeconds = p.holdSeconds();
        this.triggered = p.triggered();
        this.directFixtureCount = p.directFixtureCount();
        this.hasController = p.hasController();
        this.controllerPos = p.controllerPos();
    }

    @Override
    protected void init() {
        super.init();
        this.leftPos = (this.width - PANEL_W) / 2;
        this.topPos = (this.height - PANEL_H) / 2;

        // 1. Independent Direct-Light Auto Switch
        addRenderableWidget(new FlatBtn(leftPos + 12, topPos + 38, PANEL_W - 24, 22,
                Component.literal(directControlEnabled
                        ? "独立感应控灯开关: 已开启 (感应到人直接亮灯)"
                        : "独立感应控灯开关: 已关闭 (仅向总控汇报信号)"),
                directControlEnabled ? 0xFF15803D : 0xFF475569,
                b -> sendUpdate(!directControlEnabled, detectRadius, holdSeconds)));

        // 2. Detection Radius (2..32 blocks)
        int ry = topPos + 76;
        addRenderableWidget(new FlatBtn(leftPos + 12, ry, 28, 18, Component.literal("-2"), 0xFF283548,
                b -> sendUpdate(directControlEnabled, detectRadius - 2, holdSeconds)));
        addRenderableWidget(new FlatBtn(leftPos + PANEL_W - 40, ry, 28, 18, Component.literal("+2"), 0xFF283548,
                b -> sendUpdate(directControlEnabled, detectRadius + 2, holdSeconds)));

        // 3. Hold-off delay after player leaves (0..60 seconds)
        int hy = topPos + 110;
        addRenderableWidget(new FlatBtn(leftPos + 12, hy, 28, 18, Component.literal("-1s"), 0xFF283548,
                b -> sendUpdate(directControlEnabled, detectRadius, holdSeconds - 1)));
        addRenderableWidget(new FlatBtn(leftPos + PANEL_W - 40, hy, 28, 18, Component.literal("+1s"), 0xFF283548,
                b -> sendUpdate(directControlEnabled, detectRadius, holdSeconds + 1)));

        // 4. Bottom buttons: Clear Direct Fixtures & Close
        int by = topPos + 166;
        addRenderableWidget(new FlatBtn(leftPos + 12, by, 126, 18,
                Component.literal("🗑 清空直连灯具 (" + directFixtureCount + "盏)"), 0xFF6B2D36,
                b -> PacketDistributor.sendToServer(new ModNetwork.SensorActionPayload(
                        pos, true, directControlEnabled, detectRadius, holdSeconds))));
        addRenderableWidget(new FlatBtn(leftPos + 146, by, 90, 18,
                Component.literal("完成关闭"), 0xFF374151,
                b -> this.onClose()));
    }

    private void sendUpdate(boolean directOn, int radius, int holdSec) {
        this.directControlEnabled = directOn;
        this.detectRadius = Mth.clamp(radius, 2, 32);
        this.holdSeconds = Mth.clamp(holdSec, 0, 60);
        PacketDistributor.sendToServer(new ModNetwork.SensorActionPayload(
                pos, false, this.directControlEnabled, this.detectRadius, this.holdSeconds));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x80060A12);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        g.fill(leftPos, topPos, leftPos + PANEL_W, topPos + PANEL_H, 0xF4101622);
        drawBorder(g, leftPos, topPos, PANEL_W, PANEL_H, 0xFF334766);

        // Header
        g.fill(leftPos + 1, topPos + 1, leftPos + PANEL_W - 1, topPos + 29, 0xFF162133);
        g.drawString(this.font, "§a§l人体感应器 §f独立设置面板", leftPos + 10, topPos + 6, 0xFFFFFFFF, false);
        String stateTxt = triggered ? "§a● 当前状态：感应到玩家" : "§7○ 当前状态：无人待机";
        g.drawString(this.font, stateTxt, leftPos + 10, topPos + 17, 0xFFCBD5E1, false);

        // Labels & Value Pills
        g.drawString(this.font, "§7感应探测半径 (球形范围):", leftPos + 12, topPos + 65, 0xFF94A3B8, false);
        drawPill(g, leftPos + 46, topPos + 76, PANEL_W - 92, 18, detectRadius + " 格");

        g.drawString(this.font, "§7人走后延时关灯 (防频繁闪烁):", leftPos + 12, topPos + 99, 0xFF94A3B8, false);
        drawPill(g, leftPos + 46, topPos + 110, PANEL_W - 92, 18, holdSeconds == 0 ? "立即关闭 (0秒)" : (holdSeconds + " 秒"));

        // Connection status box
        g.fill(leftPos + 12, topPos + 134, leftPos + PANEL_W - 12, topPos + 160, 0xFF0C111A);
        drawBorder(g, leftPos + 12, topPos + 134, PANEL_W - 24, 26, 0xFF233044);
        String ctrlLine = hasController
                ? ("§b已接入壁挂总控: §f[" + controllerPos.toShortString() + "]")
                : "§7未接入总控 §8(可独立直连灯具运行)";
        g.drawString(this.font, ctrlLine, leftPos + 18, topPos + 138, 0xFFE2E8F0, false);
        g.drawString(this.font, "§8配对控具: Shift+右键本感应器后再点灯具即可直连", leftPos + 18, topPos + 149, 0xFF94A3B8, false);

        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawPill(GuiGraphics g, int x, int y, int w, int h, String text) {
        g.fill(x, y, x + w, y + h, 0xFF0C111A);
        drawBorder(g, x, y, w, h, 0xFF2C3E58);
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
        private final int accentBg;

        FlatBtn(int x, int y, int w, int h, Component msg, int accentBg, OnPress onPress) {
            super(x, y, w, h, msg, onPress, DEFAULT_NARRATION);
            this.accentBg = accentBg;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int bg = isHoveredOrFocused() ? brighten(accentBg, 24) : accentBg;
            int br = isHoveredOrFocused() ? 0xFF93C5FD : brighten(accentBg, 38);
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
