package com.neolights.client;

import com.neolights.data.BeamColor;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.ScenePreset;
import com.neolights.network.ModNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Custom-styled Wall Master Lighting Console GUI (Scheme A flat dark-slate architectural style).
 * Controls master power, 4 scene presets, 3 independent luminaire circuits, spotlight volumetric beam & color,
 * and wireless luminaire scanning.
 */
public class WallControllerScreen extends Screen {
    private static final int PANEL_W = 368;
    private static final int PANEL_H = 248;

    private final BlockPos controllerPos;
    private ControllerStateSnapshot state;
    private int leftPos;
    private int topPos;

    private StyledButton masterToggleBtn;
    private StyledButton mainToggleBtn;
    private StyledButton spotToggleBtn;
    private StyledButton spotBeamBtn;
    private StyledButton spotColorBtn;
    private StyledButton aisleToggleBtn;

    public WallControllerScreen(BlockPos controllerPos, ControllerStateSnapshot initialState) {
        super(Component.literal("壁挂式灯光总控台"));
        this.controllerPos = controllerPos;
        this.state = initialState;
    }

    public BlockPos getControllerPos() {
        return controllerPos;
    }

    public void updateFromServer(ControllerStateSnapshot refreshed) {
        this.state = refreshed;
        refreshDynamicLabels();
    }

    @Override
    protected void init() {
        super.init();
        this.leftPos = (this.width - PANEL_W) / 2;
        this.topPos = (this.height - PANEL_H) / 2;

        // Top-right Master Power button
        this.masterToggleBtn = addRenderableWidget(new StyledButton(
                leftPos + PANEL_W - 88, topPos + 8, 78, 18,
                Component.empty(), 0xFF1F6E43,
                b -> pushUpdatedState(withMaster(!state.masterOn()))
        ));

        // Scene Preset Row (y = topPos + 34)
        int presetY = topPos + 34;
        int presetW = 84;
        int presetGap = 5;
        addRenderableWidget(new StyledButton(leftPos + 10, presetY, presetW, 20,
                Component.literal("☀ 全场全亮"), 0xFF285880,
                b -> sendPreset(ScenePreset.ALL_BRIGHT)));
        addRenderableWidget(new StyledButton(leftPos + 10 + (presetW + presetGap), presetY, presetW, 20,
                Component.literal("🎬 观影暗场"), 0xFF473A7A,
                b -> sendPreset(ScenePreset.CINEMA_DIM)));
        addRenderableWidget(new StyledButton(leftPos + 10 + (presetW + presetGap) * 2, presetY, presetW, 20,
                Component.literal("🎯 舞台射灯"), 0xFF6B4C24,
                b -> sendPreset(ScenePreset.STAGE_SPOT)));
        addRenderableWidget(new StyledButton(leftPos + 10 + (presetW + presetGap) * 3, presetY, presetW, 20,
                Component.literal("🌙 全场总关"), 0xFF3A3F4B,
                b -> sendPreset(ScenePreset.ALL_OFF)));

        // Circuit 1: Main Lighting (y = topPos + 64, h = 44)
        int c1Y = topPos + 64;
        this.mainToggleBtn = addRenderableWidget(new StyledButton(
                leftPos + 18, c1Y + 20, 56, 18, Component.empty(), 0xFF225B42,
                b -> pushUpdatedState(withMain(!state.mainOn(), state.mainBrightness(), state.mainRange()))));
        addStepperButtons(leftPos + 130, c1Y + 20,
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness() - 1, state.mainRange())),
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness() + 1, state.mainRange())));
        addStepperButtons(leftPos + 258, c1Y + 20,
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness(), state.mainRange() - 4)),
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness(), state.mainRange() + 4)));

        // Circuit 2: Spotlight Circuit (y = topPos + 114, h = 58 — includes volumetric beam & color controls!)
        int c2Y = topPos + 114;
        this.spotToggleBtn = addRenderableWidget(new StyledButton(
                leftPos + 18, c2Y + 18, 56, 17, Component.empty(), 0xFF225B42,
                b -> pushUpdatedState(withSpot(!state.spotOn(), state.spotBrightness(), state.spotRange(),
                        state.spotBeamVisible(), state.spotColor()))));
        addStepperButtons(leftPos + 130, c2Y + 18,
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness() - 1, state.spotRange(),
                        state.spotBeamVisible(), state.spotColor())),
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness() + 1, state.spotRange(),
                        state.spotBeamVisible(), state.spotColor())));
        addStepperButtons(leftPos + 258, c2Y + 18,
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange() - 4,
                        state.spotBeamVisible(), state.spotColor())),
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange() + 4,
                        state.spotBeamVisible(), state.spotColor())));

        this.spotBeamBtn = addRenderableWidget(new StyledButton(
                leftPos + 18, c2Y + 38, 132, 16, Component.empty(), 0xFF264966,
                b -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange(),
                        !state.spotBeamVisible(), state.spotColor()))));
        this.spotColorBtn = addRenderableWidget(new StyledButton(
                leftPos + 158, c2Y + 38, 192, 16, Component.empty(), 0xFF334155,
                b -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange(),
                        state.spotBeamVisible(), state.spotColor().next()))));

        // Circuit 3: Ambient Aisle Step Lights (y = topPos + 178, h = 40)
        int c3Y = topPos + 178;
        this.aisleToggleBtn = addRenderableWidget(new StyledButton(
                leftPos + 18, c3Y + 18, 56, 17, Component.empty(), 0xFF225B42,
                b -> pushUpdatedState(withAisle(!state.aisleOn(), state.aisleBrightness(), state.aisleRange()))));
        addStepperButtons(leftPos + 130, c3Y + 18,
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness() - 1, state.aisleRange())),
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness() + 1, state.aisleRange())));
        addStepperButtons(leftPos + 258, c3Y + 18,
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness(), state.aisleRange() - 1)),
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness(), state.aisleRange() + 1)));

        // Bottom Bar: Scan Nearby + Wide Hall Scan + Close
        int botY = topPos + 223;
        addRenderableWidget(new StyledButton(leftPos + 10, botY, 134, 18,
                Component.literal("📡 扫描周围灯具 (48格)"), 0xFF1F5A73,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.scanNearby(controllerPos, 48))));
        addRenderableWidget(new StyledButton(leftPos + 150, botY, 134, 18,
                Component.literal("📡 大场馆远距扫描 (80格)"), 0xFF2A4768,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.scanNearby(controllerPos, 80))));
        addRenderableWidget(new StyledButton(leftPos + 290, botY, 68, 18,
                Component.literal("完成关闭"), 0xFF374151,
                b -> this.onClose()));

        refreshDynamicLabels();
    }

    private void addStepperButtons(int baseX, int y, Runnable onMinus, Runnable onPlus) {
        addRenderableWidget(new StyledButton(baseX, y, 18, 17,
                Component.literal("-"), 0xFF2B3544, b -> onMinus.run()));
        addRenderableWidget(new StyledButton(baseX + 70, y, 18, 17,
                Component.literal("+"), 0xFF2B3544, b -> onPlus.run()));
    }

    private void refreshDynamicLabels() {
        if (masterToggleBtn == null) {
            return;
        }
        masterToggleBtn.setMessage(Component.literal(state.masterOn() ? "总电源: 开启" : "总电源: 待机"));
        masterToggleBtn.setAccentBg(state.masterOn() ? 0xFF1E6F46 : 0xFF6B2D36);

        boolean mActive = state.masterOn() && state.mainOn();
        mainToggleBtn.setMessage(Component.literal(state.mainOn() ? "回路开启" : "回路关闭"));
        mainToggleBtn.setAccentBg(mActive ? 0xFF1E6F46 : 0xFF3E4654);

        boolean sActive = state.masterOn() && state.spotOn();
        spotToggleBtn.setMessage(Component.literal(state.spotOn() ? "回路开启" : "回路关闭"));
        spotToggleBtn.setAccentBg(sActive ? 0xFF1E6F46 : 0xFF3E4654);

        spotBeamBtn.setMessage(Component.literal("3D体积光束: " + (state.spotBeamVisible() ? "开启" : "隐藏")));
        spotBeamBtn.setAccentBg(state.spotBeamVisible() ? 0xFF245980 : 0xFF363E4C);

        BeamColor col = state.spotColor() == null ? BeamColor.COOL_WHITE : state.spotColor();
        spotColorBtn.setMessage(Component.literal("射灯色温: " + col.label()));

        boolean aActive = state.masterOn() && state.aisleOn();
        aisleToggleBtn.setMessage(Component.literal(state.aisleOn() ? "回路开启" : "回路关闭"));
        aisleToggleBtn.setAccentBg(aActive ? 0xFF1E6F46 : 0xFF3E4654);
    }

    private void sendPreset(ScenePreset preset) {
        PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.applyPreset(controllerPos, preset));
    }

    private void pushUpdatedState(ControllerStateSnapshot next) {
        this.state = next.clamped();
        refreshDynamicLabels();
        PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.updateState(controllerPos, this.state));
    }

    private ControllerStateSnapshot withMaster(boolean master) {
        return new ControllerStateSnapshot(
                master,
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    private ControllerStateSnapshot withMain(boolean on, int bright, int range) {
        return new ControllerStateSnapshot(
                state.masterOn(),
                on, Mth.clamp(bright, 1, 15), Mth.clamp(range, 4, 48),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    private ControllerStateSnapshot withSpot(boolean on, int bright, int range, boolean beam, BeamColor col) {
        return new ControllerStateSnapshot(
                state.masterOn(),
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                on, Mth.clamp(bright, 1, 15), Mth.clamp(range, 6, 56), beam, col,
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    private ControllerStateSnapshot withAisle(boolean on, int bright, int range) {
        return new ControllerStateSnapshot(
                state.masterOn(),
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                on, Mth.clamp(bright, 1, 15), Mth.clamp(range, 1, 12),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        guiGraphics.fill(0, 0, this.width, this.height, 0x9006090F);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        // Main console frame
        g.fill(leftPos, topPos, leftPos + PANEL_W, topPos + PANEL_H, 0xF210151F);
        drawBorder(g, leftPos, topPos, PANEL_W, PANEL_H, 0xFF334766);

        // Top header bar
        g.fill(leftPos + 1, topPos + 1, leftPos + PANEL_W - 1, topPos + 30, 0xFF162030);
        g.drawString(this.font, "§b§lNeoLights §f壁挂灯光总控台", leftPos + 12, topPos + 7, 0xFFFFFFFF, false);
        g.drawString(this.font,
                "§7坐标 [" + controllerPos.toShortString() + "]  |  已接入灯具: §e" + state.totalCount() + " 盏",
                leftPos + 12, topPos + 18, 0xFFAAB8CC, false);

        // Circuit 1 Card: Main Illumination
        drawCircuitCard(g, leftPos + 10, topPos + 64, PANEL_W - 20, 44,
                "主照明回路 (平板灯 / 高天棚吊灯 / 线性灯带)",
                state.mainCount(), state.masterOn() && state.mainOn(), 0xFF38BDF8);
        drawValuePill(g, leftPos + 150, topPos + 84, 48, 17, "亮度 " + state.mainBrightness());
        drawValuePill(g, leftPos + 278, topPos + 84, 48, 17, state.mainRange() + " 格");

        // Circuit 2 Card: Spotlight
        drawCircuitCard(g, leftPos + 10, topPos + 114, PANEL_W - 20, 58,
                "聚光射灯回路 (远距聚光射灯 & 3D体积追光)",
                state.spotCount(), state.masterOn() && state.spotOn(), 0xFFFBBF24);
        drawValuePill(g, leftPos + 150, topPos + 132, 48, 17, "亮度 " + state.spotBrightness());
        drawValuePill(g, leftPos + 278, topPos + 132, 48, 17, state.spotRange() + " 格");

        // Circuit 3 Card: Ambient Aisle
        drawCircuitCard(g, leftPos + 10, topPos + 178, PANEL_W - 20, 40,
                "氛围地脚回路 (观影过道灯 / 台阶低亮导引)",
                state.aisleCount(), state.masterOn() && state.aisleOn(), 0xFF34D399);
        drawValuePill(g, leftPos + 150, topPos + 196, 48, 17, "亮度 " + state.aisleBrightness());
        drawValuePill(g, leftPos + 278, topPos + 196, 48, 17, state.aisleRange() + " 格");

        super.render(g, mouseX, mouseY, partialTick);

        // Color swatch indicator inside the Spotlight Color button
        if (spotColorBtn != null) {
            int swatchColor = (state.spotColor() == null ? BeamColor.COOL_WHITE : state.spotColor()).argb();
            int sx = spotColorBtn.getX() + spotColorBtn.getWidth() - 16;
            int sy = spotColorBtn.getY() + 4;
            g.fill(sx - 1, sy - 1, sx + 9, sy + 9, 0xFF0B0F17);
            g.fill(sx, sy, sx + 8, sy + 8, swatchColor);
        }
    }

    private void drawCircuitCard(GuiGraphics g, int x, int y, int w, int h,
                                 String title, int count, boolean active, int accentColor) {
        g.fill(x, y, x + w, y + h, 0xFF161E2B);
        drawBorder(g, x, y, w, h, active ? (0x99000000 | (accentColor & 0x00FFFFFF)) : 0xFF263142);
        // Left accent stripe
        g.fill(x, y, x + 3, y + h, active ? accentColor : 0xFF475569);
        g.drawString(this.font, title, x + 9, y + 6, active ? 0xFFF1F5F9 : 0xFF94A3B8, false);
        String badge = count + " 盏";
        int bw = this.font.width(badge);
        g.drawString(this.font, badge, x + w - bw - 8, y + 6, count > 0 ? accentColor : 0xFF64748B, false);
    }

    private void drawValuePill(GuiGraphics g, int x, int y, int w, int h, String text) {
        g.fill(x, y, x + w, y + h, 0xFF0E141D);
        drawBorder(g, x, y, w, h, 0xFF2C3A4F);
        g.drawCenteredString(this.font, text, x + w / 2, y + (h - 8) / 2, 0xFFE2E8F0);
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

    /**
     * Flat custom-rendered button immune to resource-pack texture stretching.
     */
    private static final class StyledButton extends Button {
        private int accentBg;

        StyledButton(int x, int y, int width, int height, Component message, int accentBg, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
            this.accentBg = accentBg;
        }

        void setAccentBg(int accentBg) {
            this.accentBg = accentBg;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int bg = this.isHoveredOrFocused() ? brighten(accentBg, 26) : accentBg;
            int border = this.isHoveredOrFocused() ? 0xFF93C5FD : brighten(accentBg, 42);
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
            drawBorder(g, getX(), getY(), getWidth(), getHeight(), border);
            int textY = getY() + (getHeight() - 8) / 2;
            g.drawCenteredString(net.minecraft.client.Minecraft.getInstance().font,
                    getMessage(), getX() + getWidth() / 2, textY, 0xFFF8FAFC);
        }

        private static int brighten(int argb, int delta) {
            int a = (argb >>> 24) & 0xFF;
            int r = Math.min(255, ((argb >>> 16) & 0xFF) + delta);
            int gr = Math.min(255, ((argb >>> 8) & 0xFF) + delta);
            int b = Math.min(255, (argb & 0xFF) + delta);
            return (a << 24) | (r << 16) | (gr << 8) | b;
        }
    }
}
