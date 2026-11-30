package com.neolights.client;

import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.data.BeamColor;
import com.neolights.data.FixtureKind;
import com.neolights.network.ModNetwork;
import com.neolights.util.GimbalMath;
import com.neolights.util.SpotlightOptics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

public final class FixtureScreen extends Screen {
    private static final int PANEL_WIDTH = 216;
    private static final int CONTROL_WIDTH = PANEL_WIDTH - 20;
    private static final String LABEL = "gui.neolights.fixture.";

    private final BlockPos pos;
    private final FixtureKind kind;
    private final boolean gimbal;
    private final boolean spotlight;
    private final int panelHeight;

    private boolean enabled;
    private int brightness;
    private int beamAngle;
    private float yaw;
    private float pitch;
    private int group;
    private BeamColor color;
    private int left;
    private int top;
    private Button powerButton;
    private Button groupButton;
    private Button colorButton;
    private SettingSlider brightnessSlider;
    private SettingSlider angleSlider;

    public FixtureScreen(ModNetwork.OpenFixtureGuiPayload state) {
        super(Component.translatable(LABEL + (state.gimbal() ? "gimbal" : "title")));
        pos = state.pos();
        kind = state.kind();
        gimbal = state.gimbal();
        spotlight = kind == FixtureKind.SPOTLIGHT;
        panelHeight = (gimbal ? 210 : 106) + (spotlight ? 22 : 0);
        enabled = state.enabled();
        brightness = state.brightness();
        beamAngle = state.beamAngle();
        yaw = state.yawDeg();
        pitch = state.pitchDeg();
        group = state.groupId();
        color = state.color();
    }

    @Override
    protected void init() {
        left = Math.max(4, width - PANEL_WIDTH - 14);
        top = Math.max(2, (height - panelHeight) / 2);
        int x = left + 10;

        if (gimbal) {
            angleButtons(x, top + 41, false);
            int[] presets = {0, -30, -45, -60};
            for (int i = 0; i < presets.length; i++) {
                int preset = presets[i];
                addButton(x + i * 50, top + 62, 46, Component.literal(preset + "°"),
                        () -> setAim(yaw, preset));
            }
            angleButtons(x, top + 95, true);
            addButton(x, top + 117, 138, Component.translatable(LABEL + "aim"), this::aimAtLookTarget);
            addButton(x + 142, top + 117, 54, Component.translatable(LABEL + "center"),
                    () -> setAim(0, 0));
        }

        int y = top + (gimbal ? 141 : 34);
        powerButton = addButton(x, y, gimbal ? 96 : CONTROL_WIDTH, Component.empty(),
                () -> send(ModNetwork.FIXTURE_SET_POWER, enabled ? 0 : 1));
        if (gimbal) {
            groupButton = addButton(x + 100, y, 96, Component.empty(),
                    () -> send(ModNetwork.FIXTURE_SET_GROUP, (group + 1) % 4));
        }

        int sliderWidth = spotlight ? 96 : CONTROL_WIDTH;
        brightnessSlider = addRenderableWidget(new SettingSlider(x, y + 22, sliderWidth, "brightness",
                ModNetwork.FIXTURE_SET_BRIGHTNESS, 1, 15, brightness));
        if (spotlight) {
            angleSlider = addRenderableWidget(new SettingSlider(x + 100, y + 22, 96, "spread",
                    ModNetwork.FIXTURE_SET_BEAM_ANGLE, SpotlightOptics.MIN_ANGLE, SpotlightOptics.MAX_ANGLE, beamAngle));
            colorButton = addButton(x, y + 44, CONTROL_WIDTH, Component.empty(),
                    () -> send(ModNetwork.FIXTURE_CYCLE_COLOR, 0));
        }

        int bottom = y + (spotlight ? 66 : 44);
        if (gimbal) {
            addButton(x, bottom, 114, Component.translatable(LABEL + "detach"), () -> {
                send(ModNetwork.FIXTURE_DETACH, 0);
                onClose();
            });
        }
        addButton(gimbal ? x + 120 : x, bottom, gimbal ? 76 : CONTROL_WIDTH,
                Component.translatable("gui.done"), this::onClose);
        updateLabels();
    }

    private Button addButton(int x, int y, int width, Component text, Runnable action) {
        return addRenderableWidget(Button.builder(text, button -> action.run()).bounds(x, y, width, 18).build());
    }

    private void angleButtons(int x, int y, boolean horizontal) {
        addAngleButton(x, y, 28, -15, horizontal);
        addAngleButton(x + 30, y, 24, -5, horizontal);
        addAngleButton(x + 142, y, 24, 5, horizontal);
        addAngleButton(x + 168, y, 28, 15, horizontal);
    }

    private void addAngleButton(int x, int y, int width, int step, boolean horizontal) {
        addButton(x, y, width, Component.literal(signedAngle(step)),
                () -> setAim(horizontal ? yaw + step : yaw, horizontal ? pitch : pitch + step));
    }

    private void setAim(float newYaw, float newPitch) {
        yaw = Mth.clamp(newYaw, -80.0F, 80.0F);
        pitch = Mth.clamp(newPitch, -80.0F, 80.0F);
        PacketDistributor.sendToServer(ModNetwork.FixtureActionPayload.setAngles(pos, yaw, pitch));
    }

    private void aimAtLookTarget() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != null
                && mc.level.getBlockEntity(pos) instanceof LightFixtureBlockEntity be) {
            Vec3 target = mc.player.pick(72.0D, 1.0F, false).getLocation();
            float[] angles = GimbalMath.computeAnglesToTarget(be.getFacing(), Vec3.atCenterOf(pos), target);
            setAim(angles[0], angles[1]);
        }
    }

    private void send(int action, int value) {
        PacketDistributor.sendToServer(ModNetwork.FixtureActionPayload.simple(pos, action, value));
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.player.canInteractWithBlock(pos, 1.0D)
                || !(mc.level.getBlockEntity(pos) instanceof LightFixtureBlockEntity be)
                || !be.hasFixture() || be.getKind() != kind || be.isGimbalMount() != gimbal) {
            onClose();
            return;
        }

        enabled = be.isEnabled();
        brightness = be.getBrightness();
        beamAngle = be.getBeamAngle();
        yaw = be.getBaseYaw();
        pitch = be.getBasePitch();
        group = be.getGroupId();
        color = be.getBeamColor();
        brightnessSlider.sync(brightness);
        if (angleSlider != null) {
            angleSlider.sync(beamAngle);
        }
        updateLabels();
    }

    private void updateLabels() {
        powerButton.setMessage(Component.translatable(LABEL + (enabled ? "on" : "off")));
        if (groupButton != null) {
            groupButton.setMessage(Component.translatable(LABEL + "group", group + 1));
        }
        if (colorButton != null) {
            colorButton.setMessage(Component.translatable(LABEL + "color", color.label()));
        }
    }

    private static String signedAngle(float angle) {
        int rounded = Math.round(angle);
        return (rounded > 0 ? "+" : "") + rounded + "°";
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left, top, left + PANEL_WIDTH, top + panelHeight, 0xEB101622);
        graphics.renderOutline(left, top, PANEL_WIDTH, panelHeight, 0xFF3B5275);
        graphics.fill(left + 1, top + 1, left + PANEL_WIDTH - 1, top + 28, 0xFF172234);
        graphics.drawString(font, title, left + 10, top + 5, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("block.neolights." + kind.name().toLowerCase(Locale.ROOT)),
                left + 10, top + 16, 0xFFCBD5E1, false);

        if (gimbal) {
            graphics.drawString(font, Component.translatable(LABEL + "pitch"), left + 10, top + 30, 0xFF94A3B8, false);
            graphics.drawCenteredString(font, signedAngle(pitch), left + PANEL_WIDTH / 2, top + 46, 0xFF38BDF8);
            graphics.drawString(font, Component.translatable(LABEL + "yaw"), left + 10, top + 84, 0xFF94A3B8, false);
            graphics.drawCenteredString(font, signedAngle(yaw), left + PANEL_WIDTH / 2, top + 100, 0xFF38BDF8);
        }

        super.render(graphics, mouseX, mouseY, partialTick);
        if (colorButton != null) {
            int x = colorButton.getX() + colorButton.getWidth() - 16;
            int y = colorButton.getY() + 5;
            graphics.fill(x, y, x + 8, y + 8, color.argb());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class SettingSlider extends AbstractSliderButton {
        private final String label;
        private final int action;
        private final int min;
        private final int max;
        private int lastSent;
        private int lastObserved;
        private boolean dragging;

        SettingSlider(int x, int y, int width, String label, int action, int min, int max, int current) {
            super(x, y, width, 18, Component.empty(), (current - min) / (double) (max - min));
            this.label = label;
            this.action = action;
            this.min = min;
            this.max = max;
            lastSent = current;
            lastObserved = current;
            updateMessage();
        }

        void sync(int current) {
            int previous = lastObserved;
            lastObserved = current;
            if (dragging) {
                commit();
            } else if (current != previous) {
                this.value = (current - min) / (double) (max - min);
                lastSent = current;
                updateMessage();
            }
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            dragging = true;
            super.onClick(mouseX, mouseY);
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            dragging = false;
            commit();
            super.onRelease(mouseX, mouseY);
        }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                int next = Mth.clamp(currentValue() + (key == GLFW.GLFW_KEY_LEFT ? -1 : 1), min, max);
                value = (next - min) / (double) (max - min);
                commit();
                updateMessage();
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable(LABEL + label, currentValue()));
        }

        @Override
        protected void applyValue() {
            // Mouse changes are sent at most once each client tick and on release.
        }

        private int currentValue() {
            return min + (int) Math.round(value * (max - min));
        }

        private void commit() {
            int next = currentValue();
            if (next != lastSent) {
                lastSent = next;
                send(action, next);
            }
        }
    }
}
