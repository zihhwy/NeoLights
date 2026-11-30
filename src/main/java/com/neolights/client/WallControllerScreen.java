package com.neolights.client;

import com.neolights.data.BeamColor;
import com.neolights.data.ControllerStateSnapshot;
import com.neolights.data.LightProgram;
import com.neolights.data.LinkageMode;
import com.neolights.data.ProgramStep;
import com.neolights.data.ScenePreset;
import com.neolights.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Two-Tab Wall Master Lighting Console GUI:
 * - Tab 0 ("常态场控"): 4 scene presets, 3 independent luminaire circuits, nearby scanning, & 4-group spatial auto-sort.
 * - Tab 1 ("灯光编程联动"): Multi-step DMX timeline sequencer (up to 8 cues), 4-group linkage modes,
 *   5 one-click editable templates, smooth RGB & gimbal pan/tilt choreography!
 */
public class WallControllerScreen extends Screen {
    private static final int PANEL_W = 384;
    private static final int PANEL_H = 264;
    private static final int[] SPEED_PRESETS = {5, 10, 20, 40, 80};

    private final BlockPos controllerPos;
    private ControllerStateSnapshot state;
    private int activeTab = 0; // 0 = Manual Scene & Circuits, 1 = DMX Sequencer Programming
    private int selectedEditStep = 0;

    private int leftPos;
    private int topPos;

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
        if (selectedEditStep >= state.program().steps().size()) {
            selectedEditStep = Math.max(0, state.program().steps().size() - 1);
        }
        rebuildWidgets();
    }

    @Override
    protected void init() {
        super.init();
        this.leftPos = (this.width - PANEL_W) / 2;
        this.topPos = (this.height - PANEL_H) / 2;

        // Top Bar: Manual Console + Apple Shortcuts Programming Studio + Master Power
        addRenderableWidget(new StyledButton(leftPos + 140, topPos + 7, 66, 18,
                Component.literal("🎛 常态场控"),
                0xFF2563EB,
                b -> {
                    activeTab = 0;
                    rebuildWidgets();
                }));
        addRenderableWidget(new StyledButton(leftPos + 210, topPos + 7, 90, 18,
                Component.literal("✨ 快捷指令编程"),
                0xFF7C3AED,
                b -> PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.simple(
                        controllerPos, ModNetwork.SHORTCUT_OPEN_STUDIO, 0))));
        addRenderableWidget(new StyledButton(leftPos + PANEL_W - 80, topPos + 7, 72, 18,
                Component.literal(state.masterOn() ? "总电: 开启" : "总电: 待机"),
                state.masterOn() ? 0xFF1E6F46 : 0xFF6B2D36,
                b -> pushUpdatedState(withMaster(!state.masterOn()))));

        if (activeTab == 0) {
            buildManualTab();
        } else {
            buildProgramTab();
        }

        // Shared Bottom Bar
        int botY = topPos + PANEL_H - 24;
        addRenderableWidget(new StyledButton(leftPos + 10, botY, 102, 18,
                Component.literal("📡 扫描周围(48格)"), 0xFF1F5A73,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.scanNearby(controllerPos, 48))));
        addRenderableWidget(new StyledButton(leftPos + 116, botY, 102, 18,
                Component.literal("🗑 清空本控绑定"), 0xFF6B2D36,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.clearBindings(controllerPos))));
        addRenderableWidget(new StyledButton(leftPos + 222, botY, 92, 18,
                Component.literal("🔢 自动排1~4组"), 0xFF3B4266,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.autoAssignGroups(controllerPos))));
        addRenderableWidget(new StyledButton(leftPos + 318, botY, 56, 18,
                Component.literal("关闭"), 0xFF374151,
                b -> this.onClose()));
    }

    private void buildManualTab() {
        int presetY = topPos + 36;
        int presetW = 88;
        int gap = 4;
        addRenderableWidget(new StyledButton(leftPos + 10, presetY, presetW, 19,
                Component.literal("☀ 全场全亮"), 0xFF285880,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.applyPreset(controllerPos, ScenePreset.ALL_BRIGHT))));
        addRenderableWidget(new StyledButton(leftPos + 10 + (presetW + gap), presetY, presetW, 19,
                Component.literal("🎬 观影暗场"), 0xFF473A7A,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.applyPreset(controllerPos, ScenePreset.CINEMA_DIM))));
        addRenderableWidget(new StyledButton(leftPos + 10 + (presetW + gap) * 2, presetY, presetW, 19,
                Component.literal("🎯 舞台射灯"), 0xFF6B4C24,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.applyPreset(controllerPos, ScenePreset.STAGE_SPOT))));
        addRenderableWidget(new StyledButton(leftPos + 10 + (presetW + gap) * 3, presetY, presetW, 19,
                Component.literal("🌙 全场总关"), 0xFF3A3F4B,
                b -> PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.applyPreset(controllerPos, ScenePreset.ALL_OFF))));

        boolean progRunning = state.program().running();

        // Circuit 1: Main Lighting
        int c1Y = topPos + 62;
        addRenderableWidget(new StyledButton(leftPos + 18, c1Y + 20, 60, 17,
                Component.literal(state.mainOn() ? "回路开启" : "回路关闭"),
                (state.masterOn() && state.mainOn() && !progRunning) ? 0xFF1E6F46 : 0xFF3E4654,
                b -> pushUpdatedState(withMain(!state.mainOn(), state.mainBrightness(), state.mainRange()))));
        addStepperButtons(leftPos + 136, c1Y + 20,
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness() - 1, state.mainRange())),
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness() + 1, state.mainRange())));
        addStepperButtons(leftPos + 266, c1Y + 20,
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness(), state.mainRange() - 4)),
                () -> pushUpdatedState(withMain(state.mainOn(), state.mainBrightness(), state.mainRange() + 4)));

        // Circuit 2: Spotlight
        int c2Y = topPos + 112;
        addRenderableWidget(new StyledButton(leftPos + 18, c2Y + 18, 60, 17,
                Component.literal(state.spotOn() ? "回路开启" : "回路关闭"),
                (state.masterOn() && state.spotOn() && !progRunning) ? 0xFF1E6F46 : 0xFF3E4654,
                b -> pushUpdatedState(withSpot(!state.spotOn(), state.spotBrightness(), state.spotRange(),
                        state.spotBeamVisible(), state.spotColor()))));
        addStepperButtons(leftPos + 136, c2Y + 18,
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness() - 1, state.spotRange(),
                        state.spotBeamVisible(), state.spotColor())),
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness() + 1, state.spotRange(),
                        state.spotBeamVisible(), state.spotColor())));
        addStepperButtons(leftPos + 266, c2Y + 18,
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange() - 4,
                        state.spotBeamVisible(), state.spotColor())),
                () -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange() + 4,
                        state.spotBeamVisible(), state.spotColor())));

        addRenderableWidget(new StyledButton(leftPos + 18, c2Y + 38, 138, 16,
                Component.literal("3D体积光束: " + (state.spotBeamVisible() ? "开启" : "隐藏")),
                state.spotBeamVisible() ? 0xFF245980 : 0xFF363E4C,
                b -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange(),
                        !state.spotBeamVisible(), state.spotColor()))));
        addRenderableWidget(new StyledButton(leftPos + 164, c2Y + 38, 200, 16,
                Component.literal("射灯静态色温: " + state.spotColor().label()), 0xFF334155,
                b -> pushUpdatedState(withSpot(state.spotOn(), state.spotBrightness(), state.spotRange(),
                        state.spotBeamVisible(), state.spotColor().next()))));

        // Circuit 3: Ambient Aisle
        int c3Y = topPos + 176;
        addRenderableWidget(new StyledButton(leftPos + 18, c3Y + 18, 60, 17,
                Component.literal(state.aisleOn() ? "回路开启" : "回路关闭"),
                (state.masterOn() && state.aisleOn() && !progRunning) ? 0xFF1E6F46 : 0xFF3E4654,
                b -> pushUpdatedState(withAisle(!state.aisleOn(), state.aisleBrightness(), state.aisleRange()))));
        addStepperButtons(leftPos + 136, c3Y + 18,
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness() - 1, state.aisleRange())),
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness() + 1, state.aisleRange())));
        addStepperButtons(leftPos + 266, c3Y + 18,
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness(), state.aisleRange() - 1)),
                () -> pushUpdatedState(withAisle(state.aisleOn(), state.aisleBrightness(), state.aisleRange() + 1)));
    }

    private void buildProgramTab() {
        LightProgram prog = state.program();
        List<ProgramStep> steps = prog.steps();
        selectedEditStep = Mth.clamp(selectedEditStep, 0, steps.size() - 1);

        // Row 1: Play/Stop + Speed + Smooth/Snap + Loop + Linkage Mode
        int r1Y = topPos + 35;
        addRenderableWidget(new StyledButton(leftPos + 10, r1Y, 82, 18,
                Component.literal(prog.running() ? "⏹ 停止编程秀" : "▶ 启动编程秀"),
                prog.running() ? 0xFFB91C1C : 0xFF15803D,
                b -> pushProgram(prog.withRunning(!prog.running()))));

        String speedSec = String.format("%.2fs/步", prog.stepDurationTicks() / 20.0F).replace(".00", "");
        addRenderableWidget(new StyledButton(leftPos + 96, r1Y, 68, 18,
                Component.literal("节拍:" + speedSec), 0xFF284666,
                b -> pushProgram(new LightProgram(prog.running(), nextSpeed(prog.stepDurationTicks()),
                        prog.smoothFade(), prog.loop(), prog.linkageMode(), steps))));

        addRenderableWidget(new StyledButton(leftPos + 168, r1Y, 66, 18,
                Component.literal(prog.smoothFade() ? "过渡:渐变" : "过渡:跳变"),
                prog.smoothFade() ? 0xFF245980 : 0xFF3E4654,
                b -> pushProgram(new LightProgram(prog.running(), prog.stepDurationTicks(),
                        !prog.smoothFade(), prog.loop(), prog.linkageMode(), steps))));

        addRenderableWidget(new StyledButton(leftPos + 238, r1Y, 50, 18,
                Component.literal(prog.loop() ? "循环" : "单次"),
                prog.loop() ? 0xFF1E5E59 : 0xFF5A4228,
                b -> pushProgram(new LightProgram(prog.running(), prog.stepDurationTicks(),
                        prog.smoothFade(), !prog.loop(), prog.linkageMode(), steps))));

        addRenderableWidget(new StyledButton(leftPos + 292, r1Y, 82, 18,
                Component.literal("联动:" + prog.linkageMode().label()), 0xFF4C3575,
                b -> pushProgram(new LightProgram(prog.running(), prog.stepDurationTicks(),
                        prog.smoothFade(), prog.loop(), prog.linkageMode().next(), steps))));

        // Row 2: 5 Built-in One-Click Program Templates
        int r2Y = topPos + 57;
        String[] tplNames = {"🌈幻彩循环", "🎯跑马追光", "⚔交叉摇摆", "🎬开映渐暗", "⚡电音频闪"};
        int tw = 71;
        for (int i = 0; i < tplNames.length; i++) {
            final int tid = i;
            addRenderableWidget(new StyledButton(leftPos + 10 + i * (tw + 2), r2Y, tw, 17,
                    Component.literal(tplNames[i]), 0xFF24344D,
                    b -> {
                        selectedEditStep = 0;
                        PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.loadTemplate(controllerPos, tid, true));
                    }));
        }

        // Row 3: Timeline Step Selector (Steps 1..N + [+新增] + [-删除])
        int r3Y = topPos + 92;
        for (int i = 0; i < steps.size(); i++) {
            final int idx = i;
            boolean isSel = (i == selectedEditStep);
            boolean isLive = prog.running() && (i == state.activeStepIndex());
            int bg = isSel ? 0xFF2563EB : (isLive ? 0xFF166534 : 0xFF1E293B);
            addRenderableWidget(new StyledButton(leftPos + 14 + i * 35, r3Y, 32, 18,
                    Component.literal("S" + (i + 1)), bg,
                    b -> {
                        selectedEditStep = idx;
                        rebuildWidgets();
                    }));
        }
        if (steps.size() < LightProgram.MAX_STEPS) {
            addRenderableWidget(new StyledButton(leftPos + 300, r3Y, 34, 18,
                    Component.literal("+步"), 0xFF1E5E42, b -> {
                List<ProgramStep> copy = new ArrayList<>(steps);
                ProgramStep last = copy.get(copy.size() - 1);
                copy.add(new ProgramStep(last.color().next(), last.spotBrightness(), last.mainBrightness(),
                        last.aisleOn(), -last.yawOffsetDeg(), last.pitchOffsetDeg()));
                selectedEditStep = copy.size() - 1;
                pushProgram(new LightProgram(prog.running(), prog.stepDurationTicks(),
                        prog.smoothFade(), prog.loop(), prog.linkageMode(), copy));
            }));
        }
        if (steps.size() > 1) {
            addRenderableWidget(new StyledButton(leftPos + 338, r3Y, 34, 18,
                    Component.literal("-步"), 0xFF6B2D36, b -> {
                List<ProgramStep> copy = new ArrayList<>(steps);
                copy.remove(copy.size() - 1);
                selectedEditStep = Math.min(selectedEditStep, copy.size() - 1);
                pushProgram(new LightProgram(prog.running(), prog.stepDurationTicks(),
                        prog.smoothFade(), prog.loop(), prog.linkageMode(), copy));
            }));
        }

        // Selected Step Inspector Controls
        ProgramStep cur = steps.get(selectedEditStep);
        int edY1 = topPos + 132;
        addRenderableWidget(new StyledButton(leftPos + 16, edY1, 168, 18,
                Component.literal("射灯颜色: " + cur.color().label()), 0xFF2D3B50,
                b -> replaceSelectedStep(new ProgramStep(cur.color().next(), cur.spotBrightness(),
                        cur.mainBrightness(), cur.aisleOn(), cur.yawOffsetDeg(), cur.pitchOffsetDeg()))));

        String spotLbl = cur.spotBrightness() >= 12 ? "满亮(15)" : (cur.spotBrightness() > 0 ? "半亮(8)" : "熄灭(0)");
        addRenderableWidget(new StyledButton(leftPos + 192, edY1, 90, 18,
                Component.literal("射灯:" + spotLbl),
                cur.spotBrightness() > 0 ? 0xFF6B4C24 : 0xFF334155,
                b -> {
                    int nextB = cur.spotBrightness() >= 12 ? 8 : (cur.spotBrightness() > 0 ? 0 : 15);
                    replaceSelectedStep(new ProgramStep(cur.color(), nextB,
                            cur.mainBrightness(), cur.aisleOn(), cur.yawOffsetDeg(), cur.pitchOffsetDeg()));
                }));

        String mainLbl = cur.mainBrightness() >= 12 ? "满亮" : (cur.mainBrightness() > 0 ? "微光" : "熄灭");
        addRenderableWidget(new StyledButton(leftPos + 288, edY1, 80, 18,
                Component.literal("主灯:" + mainLbl),
                cur.mainBrightness() > 0 ? 0xFF245980 : 0xFF334155,
                b -> {
                    int nextM = cur.mainBrightness() == 0 ? 6 : (cur.mainBrightness() < 12 ? 15 : 0);
                    replaceSelectedStep(new ProgramStep(cur.color(), cur.spotBrightness(),
                            nextM, cur.aisleOn(), cur.yawOffsetDeg(), cur.pitchOffsetDeg()));
                }));

        int edY2 = topPos + 158;
        addRenderableWidget(new StyledButton(leftPos + 16, edY2, 86, 18,
                Component.literal("地脚灯:" + (cur.aisleOn() ? "开启" : "关闭")),
                cur.aisleOn() ? 0xFF1E5E42 : 0xFF334155,
                b -> replaceSelectedStep(new ProgramStep(cur.color(), cur.spotBrightness(),
                        cur.mainBrightness(), !cur.aisleOn(), cur.yawOffsetDeg(), cur.pitchOffsetDeg()))));

        // Gimbal Yaw offset for this step
        addRenderableWidget(new StyledButton(leftPos + 110, edY2, 22, 18, Component.literal("-"), 0xFF283548,
                b -> replaceSelectedStep(new ProgramStep(cur.color(), cur.spotBrightness(),
                        cur.mainBrightness(), cur.aisleOn(), cur.yawOffsetDeg() - 15, cur.pitchOffsetDeg()))));
        addRenderableWidget(new StyledButton(leftPos + 214, edY2, 22, 18, Component.literal("+"), 0xFF283548,
                b -> replaceSelectedStep(new ProgramStep(cur.color(), cur.spotBrightness(),
                        cur.mainBrightness(), cur.aisleOn(), cur.yawOffsetDeg() + 15, cur.pitchOffsetDeg()))));

        // Gimbal Pitch offset for this step
        addRenderableWidget(new StyledButton(leftPos + 244, edY2, 22, 18, Component.literal("-"), 0xFF283548,
                b -> replaceSelectedStep(new ProgramStep(cur.color(), cur.spotBrightness(),
                        cur.mainBrightness(), cur.aisleOn(), cur.yawOffsetDeg(), cur.pitchOffsetDeg() - 10))));
        addRenderableWidget(new StyledButton(leftPos + 346, edY2, 22, 18, Component.literal("+"), 0xFF283548,
                b -> replaceSelectedStep(new ProgramStep(cur.color(), cur.spotBrightness(),
                        cur.mainBrightness(), cur.aisleOn(), cur.yawOffsetDeg(), cur.pitchOffsetDeg() + 10))));
    }

    private void replaceSelectedStep(ProgramStep updatedStep) {
        LightProgram prog = state.program();
        List<ProgramStep> copy = new ArrayList<>(prog.steps());
        if (selectedEditStep >= 0 && selectedEditStep < copy.size()) {
            copy.set(selectedEditStep, updatedStep.clamped());
            pushProgram(new LightProgram(prog.running(), prog.stepDurationTicks(),
                    prog.smoothFade(), prog.loop(), prog.linkageMode(), copy));
        }
    }

    private void pushProgram(LightProgram updatedProg) {
        ControllerStateSnapshot next = state.withProgram(updatedProg);
        if (updatedProg.running() && !state.masterOn()) {
            next = new ControllerStateSnapshot(
                    true,
                    next.mainOn(), next.mainBrightness(), next.mainRange(),
                    next.spotOn(), next.spotBrightness(), next.spotRange(), next.spotBeamVisible(), next.spotColor(),
                    next.aisleOn(), next.aisleBrightness(), next.aisleRange(),
                    next.program(), next.activeStepIndex(),
                    next.mainCount(), next.spotCount(), next.aisleCount()
            );
        }
        pushUpdatedState(next);
    }

    private static int nextSpeed(int cur) {
        for (int s : SPEED_PRESETS) {
            if (s > cur) return s;
        }
        return SPEED_PRESETS[0];
    }

    private void addStepperButtons(int baseX, int y, Runnable onMinus, Runnable onPlus) {
        addRenderableWidget(new StyledButton(baseX, y, 18, 17, Component.literal("-"), 0xFF2B3544, b -> onMinus.run()));
        addRenderableWidget(new StyledButton(baseX + 70, y, 18, 17, Component.literal("+"), 0xFF2B3544, b -> onPlus.run()));
    }

    private void pushUpdatedState(ControllerStateSnapshot next) {
        this.state = next.clamped();
        PacketDistributor.sendToServer(ModNetwork.ControllerActionPayload.updateState(controllerPos, this.state));
        rebuildWidgets();
    }

    private ControllerStateSnapshot withMaster(boolean master) {
        return new ControllerStateSnapshot(
                master,
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.program(), state.activeStepIndex(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    private ControllerStateSnapshot withMain(boolean on, int bright, int range) {
        return new ControllerStateSnapshot(
                state.masterOn(),
                on, Mth.clamp(bright, 1, 15), Mth.clamp(range, 4, 48),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.program().withRunning(false), state.activeStepIndex(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    private ControllerStateSnapshot withSpot(boolean on, int bright, int range, boolean beam, BeamColor col) {
        return new ControllerStateSnapshot(
                state.masterOn(),
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                on, Mth.clamp(bright, 1, 15), Mth.clamp(range, 6, 56), beam, col,
                state.aisleOn(), state.aisleBrightness(), state.aisleRange(),
                state.program().withRunning(false), state.activeStepIndex(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    private ControllerStateSnapshot withAisle(boolean on, int bright, int range) {
        return new ControllerStateSnapshot(
                state.masterOn(),
                state.mainOn(), state.mainBrightness(), state.mainRange(),
                state.spotOn(), state.spotBrightness(), state.spotRange(), state.spotBeamVisible(), state.spotColor(),
                on, Mth.clamp(bright, 1, 15), Mth.clamp(range, 1, 12),
                state.program().withRunning(false), state.activeStepIndex(),
                state.mainCount(), state.spotCount(), state.aisleCount()
        );
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x8806090F);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        g.fill(leftPos, topPos, leftPos + PANEL_W, topPos + PANEL_H, 0xF410151F);
        drawBorder(g, leftPos, topPos, PANEL_W, PANEL_H, 0xFF334766);

        // Top header bar
        g.fill(leftPos + 1, topPos + 1, leftPos + PANEL_W - 1, topPos + 30, 0xFF162030);
        g.drawString(this.font, "§b§lNeoLights §f灯光总控", leftPos + 10, topPos + 6, 0xFFFFFFFF, false);
        String statusBadge = state.program().running()
                ? "§d● 编程联动运行中"
                : ("§7管控 §e" + state.totalCount() + " §7盏");
        g.drawString(this.font, statusBadge, leftPos + 10, topPos + 18, 0xFFAAB8CC, false);

        if (activeTab == 0) {
            renderManualTabBg(g);
        } else {
            renderProgramTabBg(g);
        }

        super.render(g, mouseX, mouseY, partialTick);

        // Render live color swatch on active tab
        if (activeTab == 0) {
            int sx = leftPos + 164 + 200 - 15;
            int sy = topPos + 112 + 38 + 4;
            g.fill(sx - 1, sy - 1, sx + 9, sy + 9, 0xFF090D14);
            g.fill(sx, sy, sx + 8, sy + 8, state.spotColor().argb());
        } else {
            List<ProgramStep> steps = state.program().steps();
            if (!steps.isEmpty()) {
                ProgramStep cur = steps.get(Mth.clamp(selectedEditStep, 0, steps.size() - 1));
                int sx = leftPos + 16 + 168 - 15;
                int sy = topPos + 132 + 5;
                g.fill(sx - 1, sy - 1, sx + 9, sy + 9, 0xFF090D14);
                g.fill(sx, sy, sx + 8, sy + 8, cur.color().argb());
            }
        }
    }

    private void renderManualTabBg(GuiGraphics g) {
        drawCircuitCard(g, leftPos + 10, topPos + 62, PANEL_W - 20, 44,
                "主照明回路 (平板灯 / 高天棚吊灯 / 线性灯带)",
                state.mainCount(), state.masterOn() && state.mainOn(), 0xFF38BDF8);
        drawValuePill(g, leftPos + 156, topPos + 82, 48, 17, "亮度 " + state.mainBrightness());
        drawValuePill(g, leftPos + 286, topPos + 82, 48, 17, state.mainRange() + " 格");

        drawCircuitCard(g, leftPos + 10, topPos + 112, PANEL_W - 20, 58,
                "聚光射灯回路 (远距聚光射灯 & 万向云台追光)",
                state.spotCount(), state.masterOn() && state.spotOn(), 0xFFFBBF24);
        drawValuePill(g, leftPos + 156, topPos + 130, 48, 17, "亮度 " + state.spotBrightness());
        drawValuePill(g, leftPos + 286, topPos + 130, 48, 17, state.spotRange() + " 格");

        drawCircuitCard(g, leftPos + 10, topPos + 176, PANEL_W - 20, 40,
                "氛围地脚回路 (观影过道灯 / 台阶低亮导引)",
                state.aisleCount(), state.masterOn() && state.aisleOn(), 0xFF34D399);
        drawValuePill(g, leftPos + 156, topPos + 194, 48, 17, "亮度 " + state.aisleBrightness());
        drawValuePill(g, leftPos + 286, topPos + 194, 48, 17, state.aisleRange() + " 格");
    }

    private void renderProgramTabBg(GuiGraphics g) {
        LightProgram prog = state.program();
        List<ProgramStep> steps = prog.steps();

        // Timeline card
        g.fill(leftPos + 10, topPos + 79, leftPos + PANEL_W - 10, topPos + 116, 0xFF151D2A);
        drawBorder(g, leftPos + 10, topPos + 79, PANEL_W - 20, 37, 0xFF2A3950);
        g.drawString(this.font, "§b时间轴关键帧序列 §7(点击 S1~S8 编辑单步状态，颜色圆点为该步射灯色温):", leftPos + 15, topPos + 82, 0xFFCBD5E1, false);

        // Mini color bar under each step button
        for (int i = 0; i < steps.size(); i++) {
            int bx = leftPos + 14 + i * 35;
            int by = topPos + 111;
            g.fill(bx, by, bx + 32, by + 3, steps.get(i).color().argb());
        }

        // Step Inspector card
        g.fill(leftPos + 10, topPos + 120, leftPos + PANEL_W - 10, topPos + 232, 0xFF151D2A);
        drawBorder(g, leftPos + 10, topPos + 120, PANEL_W - 20, 112, 0xFF334766);
        g.fill(leftPos + 10, topPos + 120, leftPos + 13, topPos + 232, 0xFFA855F7);

        ProgramStep cur = steps.get(Mth.clamp(selectedEditStep, 0, steps.size() - 1));
        g.drawString(this.font,
                "§f正在编辑 §eStep " + (selectedEditStep + 1) + " / " + steps.size()
                        + " §7— 可自由搭配颜色、各回路亮度与万向底座摆角",
                leftPos + 18, topPos + 122, 0xFFE2E8F0, false);

        drawValuePill(g, leftPos + 134, topPos + 158, 78, 18,
                "水平摆 " + (cur.yawOffsetDeg() >= 0 ? "+" : "") + cur.yawOffsetDeg() + "°");
        drawValuePill(g, leftPos + 268, topPos + 158, 76, 18,
                "俯仰 " + (cur.pitchOffsetDeg() >= 0 ? "+" : "") + cur.pitchOffsetDeg() + "°");

        // Helpful linkage explanation box at bottom of inspector
        g.fill(leftPos + 16, topPos + 184, leftPos + PANEL_W - 16, topPos + 225, 0xFF0E141E);
        drawBorder(g, leftPos + 16, topPos + 184, PANEL_W - 32, 41, 0xFF233044);
        String modeDesc = switch (prog.linkageMode()) {
            case SYNC_ALL -> "§b同步齐变§7：所有编组(1~4组)灯具在同一节拍执行相同的颜色与云台摆角。";
            case WAVE_CHASE -> "§b四组流光§7：1→2→3→4组依次错开一步执行，自动形成彩虹流光波浪与跑马追光！";
            case ODD_EVEN_ALT -> "§b奇偶交替§7：1/3组与2/4组错开半拍对向运行，云台左右交叉摆头扫射。";
            case MIRROR_SYMMETRY -> "§b镜像开合§7：1/2组与3/4组颜色同步，但万向底座水平摆角左右镜像开合。";
        };
        g.drawString(this.font, modeDesc, leftPos + 22, topPos + 190, 0xFFCBD5E1, false);
        g.drawString(this.font, "§8提示：点下方【自动排1~4组】可按空间位置排好灯具顺序；装在【万向底座】上的射灯会自动随角度摆头。",
                leftPos + 22, topPos + 204, 0xFF94A3B8, false);
    }

    private void drawCircuitCard(GuiGraphics g, int x, int y, int w, int h,
                                 String title, int count, boolean active, int accentColor) {
        g.fill(x, y, x + w, y + h, 0xFF161E2B);
        drawBorder(g, x, y, w, h, active ? (0x99000000 | (accentColor & 0x00FFFFFF)) : 0xFF263142);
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

    private static final class StyledButton extends Button {
        private final int accentBg;

        StyledButton(int x, int y, int width, int height, Component message, int accentBg, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
            this.accentBg = accentBg;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int bg = this.isHoveredOrFocused() ? brighten(accentBg, 26) : accentBg;
            int border = this.isHoveredOrFocused() ? 0xFF93C5FD : brighten(accentBg, 42);
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
            drawBorder(g, getX(), getY(), getWidth(), getHeight(), border);
            int textY = getY() + (getHeight() - 8) / 2;
            g.drawCenteredString(Minecraft.getInstance().font,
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
