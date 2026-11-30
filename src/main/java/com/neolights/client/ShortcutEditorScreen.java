package com.neolights.client;

import com.neolights.data.BeamColor;
import com.neolights.data.ScenePreset;
import com.neolights.network.ModNetwork;
import com.neolights.shortcut.ActionCard;
import com.neolights.shortcut.ActionType;
import com.neolights.shortcut.LightTarget;
import com.neolights.shortcut.LightingShortcut;
import com.neolights.shortcut.ShortcutCondition;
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
 * Apple Shortcuts-inspired Visual Lighting Automation Studio.
 * Features:
 * - 4 independent Shortcut slots with Event Triggers (Manual, Redstone, Night/Dawn, Loop)
 * - Left Action Library (click to append lighting or flow-control cards)
 * - Center Scrollable Card Flow with nested block indentation, live execution indicator,
 *   inline duplicate/delete buttons, and true mouse Drag-and-Drop card reordering!
 * - Right Dedicated Parameter Inspector tailored to each ActionCard type (including 2x4 color swatch grid).
 */
public class ShortcutEditorScreen extends Screen {
    private static final int PANEL_W = 468;
    private static final int PANEL_H = 276;

    private static final int LIB_X_OFF = 8;
    private static final int LIB_W = 100;
    private static final int LIST_X_OFF = 114;
    private static final int LIST_W = 214;
    private static final int LIST_Y_OFF = 60;
    private static final int LIST_H = 208;
    private static final int INSP_X_OFF = 334;
    private static final int INSP_W = 126;

    private static final int CARD_H = 23;
    private static final int CARD_GAP = 4;
    private static final int CARD_STRIDE = CARD_H + CARD_GAP;

    private final BlockPos controllerPos;
    private List<LightingShortcut> slots;
    private int editingSlot = 0;
    private int selectedCardIndex = 0;

    // Live VM execution status from server
    private int runningSlot = 0;
    private boolean running = false;
    private int activeCardIndex = -1;
    private int waitRemaining = 0;
    private int waitTotal = 0;
    private int boundCount = 0;

    private int leftPos;
    private int topPos;
    private double scrollOffset = 0.0D;
    private int pollTicker = 0;

    // Drag-and-drop state
    private int dragSourceIndex = -1;
    private boolean isDragging = false;
    private double dragStartY = 0.0D;
    private double dragMouseY = 0.0D;
    private int dragInsertIndex = -1;

    public ShortcutEditorScreen(ModNetwork.OpenShortcutGuiPayload init) {
        super(Component.literal("灯光快捷指令编程台"));
        this.controllerPos = init.pos();
        this.slots = new ArrayList<>(init.slots());
        this.editingSlot = Mth.clamp(init.activeSlot(), 0, Math.max(0, slots.size() - 1));
        applyStatusFromPayload(init);
    }

    public BlockPos getControllerPos() {
        return controllerPos;
    }

    public void updateFromServer(ModNetwork.OpenShortcutGuiPayload p) {
        boolean prevRunning = this.running;
        int prevRunSlot = this.runningSlot;
        int prevCardCount = currentShortcut().cards().size();
        if (!isDragging) {
            this.slots = new ArrayList<>(p.slots());
        }
        applyStatusFromPayload(p);
        clampSelectionAndScroll();
        if (prevRunning != this.running || prevRunSlot != this.runningSlot
                || prevCardCount != currentShortcut().cards().size()) {
            rebuildWidgets();
        }
    }

    private void applyStatusFromPayload(ModNetwork.OpenShortcutGuiPayload p) {
        this.runningSlot = p.activeSlot();
        this.running = p.running();
        this.activeCardIndex = p.activeCardIndex();
        this.waitRemaining = p.waitRemaining();
        this.waitTotal = p.waitTotal();
        this.boundCount = p.boundCount();
    }

    private LightingShortcut currentShortcut() {
        if (slots.isEmpty()) {
            return LightingShortcut.presetRainbowWave();
        }
        return slots.get(Mth.clamp(editingSlot, 0, slots.size() - 1));
    }

    private void clampSelectionAndScroll() {
        int count = currentShortcut().cards().size();
        if (count == 0) {
            selectedCardIndex = -1;
        } else {
            selectedCardIndex = Mth.clamp(selectedCardIndex, 0, count - 1);
        }
        double maxScroll = Math.max(0.0D, count * CARD_STRIDE - LIST_H + 8);
        scrollOffset = Mth.clamp(scrollOffset, 0.0D, maxScroll);
    }

    @Override
    protected void init() {
        super.init();
        this.leftPos = (this.width - PANEL_W) / 2;
        this.topPos = (this.height - PANEL_H) / 2;
        clampSelectionAndScroll();

        // 1. Top Bar: 4 Shortcut Slot Tabs + Run/Stop + Back to Manual Console
        for (int i = 0; i < Math.min(4, slots.size()); i++) {
            final int slotIdx = i;
            LightingShortcut sc = slots.get(i);
            String label = (running && runningSlot == i ? "● " : (i + 1) + ".") + trimStr(sc.name(), 6);
            int bg = (editingSlot == i) ? 0xFF0A84FF : (running && runningSlot == i ? 0xFF166534 : 0xFF1F2937);
            addRenderableWidget(new PillBtn(leftPos + 8 + i * 74, topPos + 6, 70, 18,
                    Component.literal(label), bg, b -> {
                editingSlot = slotIdx;
                selectedCardIndex = 0;
                scrollOffset = 0;
                rebuildWidgets();
            }));
        }

        boolean thisSlotRunning = running && runningSlot == editingSlot;
        addRenderableWidget(new PillBtn(leftPos + PANEL_W - 140, topPos + 6, 68, 18,
                Component.literal(thisSlotRunning ? "⏹ 停止" : "▶ 运行"),
                thisSlotRunning ? 0xFFDC2626 : 0xFF16A34A, b -> {
            if (thisSlotRunning) {
                PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.simple(
                        controllerPos, ModNetwork.SHORTCUT_STOP, editingSlot));
            } else {
                PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.simple(
                        controllerPos, ModNetwork.SHORTCUT_RUN_SLOT, editingSlot));
            }
        }));

        addRenderableWidget(new PillBtn(leftPos + PANEL_W - 68, topPos + 6, 60, 18,
                Component.literal("← 场控"), 0xFF334155, b ->
                PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.simple(
                        controllerPos, ModNetwork.SHORTCUT_RETURN_MAIN, editingSlot))));

        // 2. Left Column: Apple Shortcuts Action Library
        int lx = leftPos + LIB_X_OFF + 4;
        int lw = LIB_W - 8;
        int ly = topPos + 46;
        addLibButton(lx, ly, lw, "💡 开关灯具", 0xFF0369A1, () -> insertCards(ActionCard.setPower(LightTarget.ALL, 1)));
        addLibButton(lx, ly + 19, lw, "☀ 调节亮度", 0xFFB45309, () -> insertCards(ActionCard.setBrightness(LightTarget.MAIN_CIRCUIT, 12, 0)));
        addLibButton(lx, ly + 38, lw, "🎨 变换光色", 0xFF7E22CE, () -> insertCards(ActionCard.setColor(LightTarget.SPOT_CIRCUIT, 1, BeamColor.ICE_CYAN, true, 20)));
        addLibButton(lx, ly + 57, lw, "🎯 旋转云台", 0xFF047857, () -> insertCards(ActionCard.setGimbal(LightTarget.ALL, 30, -10, true, true, true, 20)));
        addLibButton(lx, ly + 76, lw, "🏛 应用场景", 0xFF1D4ED8, () -> insertCards(ActionCard.applyScene(ScenePreset.CINEMA_DIM)));

        int fy = topPos + 152;
        addLibButton(lx, fy, lw, "⏱ 等待延时", 0xFF475569, () -> insertCards(ActionCard.waitTicks(20)));
        addLibButton(lx, fy + 19, lw, "🔁 重复循环", 0xFF4338CA, () -> insertCards(ActionCard.repeatStart(4), ActionCard.repeatEnd()));
        addLibButton(lx, fy + 38, lw, "🔀 如果条件", 0xFFBE185D, () -> insertCards(ActionCard.ifStart(ShortcutCondition.IS_NIGHT), ActionCard.ifElse(), ActionCard.ifEnd()));

        addRenderableWidget(new PillBtn(lx, topPos + 230, lw, 16,
                Component.literal("↺ 恢复预设模板"), 0xFF283548, b ->
                PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.simple(
                        controllerPos, ModNetwork.SHORTCUT_RESET_SLOT, editingSlot))));
        addRenderableWidget(new PillBtn(lx, topPos + 249, lw, 16,
                Component.literal("🗑 清空全部卡片"), 0xFF6B2D36, b -> {
            LightingShortcut cur = currentShortcut();
            saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger(), List.of()));
            selectedCardIndex = -1;
            rebuildWidgets();
        }));

        // 3. Center Top: Pinned Event Trigger Selector Button
        LightingShortcut cur = currentShortcut();
        addRenderableWidget(new PillBtn(leftPos + LIST_X_OFF + 4, topPos + 35, LIST_W - 8, 19,
                Component.literal("⚡ 触发方式: " + cur.trigger().label()), 0xFF312E81, b -> {
            saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger().next(), cur.cards()));
            rebuildWidgets();
        }));

        // 4. Right Column: Dedicated Parameter Inspector for selected card
        buildInspectorWidgets();
    }

    private void addLibButton(int x, int y, int w, String text, int color, Runnable onClick) {
        addRenderableWidget(new PillBtn(x, y, w, 17, Component.literal(text), color, b -> onClick.run()));
    }

    private void buildInspectorWidgets() {
        List<ActionCard> cards = currentShortcut().cards();
        if (selectedCardIndex < 0 || selectedCardIndex >= cards.size()) {
            return;
        }
        ActionCard card = cards.get(selectedCardIndex);
        int ix = leftPos + INSP_X_OFF + 5;
        int iw = INSP_W - 10;
        int y = topPos + 56;

        switch (card.type()) {
            case SET_POWER -> {
                addRenderableWidget(new PillBtn(ix, y, iw, 18,
                        Component.literal("目标: " + card.target().label()), 0xFF1E3A5F,
                        b -> updateSelectedCard(ActionCard.setPower(card.target().next(), card.intParam1()))));
                int bw = (iw - 4) / 3;
                addRenderableWidget(new PillBtn(ix, y + 26, bw, 18, Component.literal("开启"),
                        card.intParam1() == 1 ? 0xFF16A34A : 0xFF283548,
                        b -> updateSelectedCard(ActionCard.setPower(card.target(), 1))));
                addRenderableWidget(new PillBtn(ix + bw + 2, y + 26, bw, 18, Component.literal("关闭"),
                        card.intParam1() == 0 ? 0xFFDC2626 : 0xFF283548,
                        b -> updateSelectedCard(ActionCard.setPower(card.target(), 0))));
                addRenderableWidget(new PillBtn(ix + (bw + 2) * 2, y + 26, bw, 18, Component.literal("切换"),
                        card.intParam1() == 2 ? 0xFFD97706 : 0xFF283548,
                        b -> updateSelectedCard(ActionCard.setPower(card.target(), 2))));
            }
            case SET_BRIGHTNESS -> {
                addRenderableWidget(new PillBtn(ix, y, iw, 18,
                        Component.literal("目标: " + card.target().label()), 0xFF1E3A5F,
                        b -> updateSelectedCard(ActionCard.setBrightness(card.target().next(), card.intParam1(), card.intParam2()))));
                addInspectorStepper(ix, y + 28, iw,
                        () -> updateSelectedCard(ActionCard.setBrightness(card.target(), card.intParam1() - 1, card.intParam2())),
                        () -> updateSelectedCard(ActionCard.setBrightness(card.target(), card.intParam1() + 1, card.intParam2())));
                addInspectorStepper(ix, y + 58, iw,
                        () -> updateSelectedCard(ActionCard.setBrightness(card.target(), card.intParam1(), Math.max(0, card.intParam2() - 4))),
                        () -> updateSelectedCard(ActionCard.setBrightness(card.target(), card.intParam1(), Math.min(56, card.intParam2() + 4))));
            }
            case SET_COLOR -> {
                addRenderableWidget(new PillBtn(ix, y, iw, 17,
                        Component.literal("目标: " + card.target().label()), 0xFF1E3A5F,
                        b -> updateSelectedCard(ActionCard.setColor(card.target().next(), card.intParam1(), card.color(), card.flag1(), card.intParam2()))));
                String modeLbl = switch (card.intParam1()) {
                    case 1 -> "模式: 下一色循环";
                    case 2 -> "模式: 随机舞台色";
                    default -> "模式: 指定颜色";
                };
                addRenderableWidget(new PillBtn(ix, y + 20, iw, 17,
                        Component.literal(modeLbl), 0xFF581C87,
                        b -> updateSelectedCard(ActionCard.setColor(card.target(), (card.intParam1() + 1) % 3, card.color(), card.flag1(), card.intParam2()))));

                // 2x4 Visual Color Swatch Grid!
                BeamColor[] allCols = BeamColor.values();
                int swW = (iw - 6) / 4;
                for (int i = 0; i < allCols.length; i++) {
                    final BeamColor col = allCols[i];
                    int colX = ix + (i % 4) * (swW + 2);
                    int colY = y + 42 + (i / 4) * 18;
                    boolean sel = (card.intParam1() == 0 && card.color() == col);
                    addRenderableWidget(new ColorSwatchBtn(colX, colY, swW, 15, col.argb(), sel,
                            b -> updateSelectedCard(ActionCard.setColor(card.target(), 0, col, card.flag1(), card.intParam2()))));
                }

                addRenderableWidget(new PillBtn(ix, y + 82, iw, 17,
                        Component.literal(card.flag1() ? "过渡: 平滑渐变" : "过渡: 立即切换"),
                        card.flag1() ? 0xFF0E7490 : 0xFF334155,
                        b -> updateSelectedCard(ActionCard.setColor(card.target(), card.intParam1(), card.color(), !card.flag1(), card.intParam2()))));
                addInspectorStepper(ix, y + 104, iw,
                        () -> updateSelectedCard(ActionCard.setColor(card.target(), card.intParam1(), card.color(), card.flag1(), card.intParam2() - 5)),
                        () -> updateSelectedCard(ActionCard.setColor(card.target(), card.intParam1(), card.color(), card.flag1(), card.intParam2() + 5)));
            }
            case SET_GIMBAL -> {
                addRenderableWidget(new PillBtn(ix, y, iw, 17,
                        Component.literal("目标: " + card.target().label()), 0xFF1E3A5F,
                        b -> updateSelectedCard(ActionCard.setGimbal(card.target().next(), card.intParam1(), card.intParam2(), true, card.flag2(), card.flag1(), 20))));
                addInspectorStepper(ix, y + 26, iw,
                        () -> updateSelectedCard(ActionCard.setGimbal(card.target(), card.intParam1() - 15, card.intParam2(), true, card.flag2(), card.flag1(), 20)),
                        () -> updateSelectedCard(ActionCard.setGimbal(card.target(), card.intParam1() + 15, card.intParam2(), true, card.flag2(), card.flag1(), 20)));
                addInspectorStepper(ix, y + 54, iw,
                        () -> updateSelectedCard(ActionCard.setGimbal(card.target(), card.intParam1(), card.intParam2() - 10, true, card.flag2(), card.flag1(), 20)),
                        () -> updateSelectedCard(ActionCard.setGimbal(card.target(), card.intParam1(), card.intParam2() + 10, true, card.flag2(), card.flag1(), 20)));
                addRenderableWidget(new PillBtn(ix, y + 80, iw, 17,
                        Component.literal("偶数/右组镜像: " + (card.flag2() ? "开" : "关")),
                        card.flag2() ? 0xFF047857 : 0xFF334155,
                        b -> updateSelectedCard(ActionCard.setGimbal(card.target(), card.intParam1(), card.intParam2(), true, !card.flag2(), card.flag1(), 20))));
                addRenderableWidget(new PillBtn(ix, y + 101, iw, 17,
                        Component.literal("云台平滑转动: " + (card.flag1() ? "开" : "关")),
                        card.flag1() ? 0xFF0E7490 : 0xFF334155,
                        b -> updateSelectedCard(ActionCard.setGimbal(card.target(), card.intParam1(), card.intParam2(), true, card.flag2(), !card.flag1(), 20))));
            }
            case APPLY_SCENE -> {
                ScenePreset[] presets = ScenePreset.values();
                for (int i = 0; i < presets.length; i++) {
                    final ScenePreset sp = presets[i];
                    addRenderableWidget(new PillBtn(ix, y + i * 21, iw, 18,
                            Component.literal(sp.label()),
                            card.scene() == sp ? 0xFF2563EB : 0xFF283548,
                            b -> updateSelectedCard(ActionCard.applyScene(sp))));
                }
            }
            case WAIT -> {
                int[] quickTicks = {5, 10, 20, 40, 60, 100};
                String[] quickLbl = {"0.25秒", "0.5秒", "1.0秒", "2.0秒", "3.0秒", "5.0秒"};
                int qw = (iw - 4) / 2;
                for (int i = 0; i < quickTicks.length; i++) {
                    final int qt = quickTicks[i];
                    addRenderableWidget(new PillBtn(ix + (i % 2) * (qw + 4), y + (i / 2) * 20, qw, 17,
                            Component.literal(quickLbl[i]),
                            card.intParam1() == qt ? 0xFF0A84FF : 0xFF283548,
                            b -> updateSelectedCard(ActionCard.waitTicks(qt))));
                }
                addInspectorStepper(ix, y + 68, iw,
                        () -> updateSelectedCard(ActionCard.waitTicks(card.intParam1() - 5)),
                        () -> updateSelectedCard(ActionCard.waitTicks(card.intParam1() + 5)));
            }
            case REPEAT_START -> {
                boolean inf = card.intParam1() <= 0;
                addRenderableWidget(new PillBtn(ix, y, iw, 18,
                        Component.literal(inf ? "循环方式: 无限循环" : "循环方式: 固定次数"),
                        inf ? 0xFF16A34A : 0xFF4338CA,
                        b -> updateSelectedCard(ActionCard.repeatStart(inf ? 4 : 0))));
                if (!inf) {
                    addInspectorStepper(ix, y + 28, iw,
                            () -> updateSelectedCard(ActionCard.repeatStart(Math.max(1, card.intParam1() - 1))),
                            () -> updateSelectedCard(ActionCard.repeatStart(Math.min(50, card.intParam1() + 1))));
                }
            }
            case IF_START -> {
                ShortcutCondition[] conds = ShortcutCondition.values();
                for (int i = 0; i < conds.length; i++) {
                    final ShortcutCondition sc = conds[i];
                    addRenderableWidget(new PillBtn(ix, y + i * 19, iw, 17,
                            Component.literal(sc.label()),
                            card.condition() == sc ? 0xFFDB2777 : 0xFF283548,
                            b -> updateSelectedCard(ActionCard.ifStart(sc))));
                }
            }
            default -> {
                // REPEAT_END, IF_ELSE, IF_END have no extra parameters
            }
        }

        // Bottom card order & quick actions inside Inspector
        int by1 = topPos + 228;
        int halfW = (iw - 4) / 2;
        addRenderableWidget(new PillBtn(ix, by1, halfW, 16, Component.literal("↑ 上移"), 0xFF283548,
                b -> moveCard(selectedCardIndex, selectedCardIndex - 1)));
        addRenderableWidget(new PillBtn(ix + halfW + 4, by1, halfW, 16, Component.literal("↓ 下移"), 0xFF283548,
                b -> moveCard(selectedCardIndex, selectedCardIndex + 1)));

        int by2 = topPos + 247;
        addRenderableWidget(new PillBtn(ix, by2, halfW, 16, Component.literal("❐ 复制"), 0xFF1E40AF,
                b -> duplicateCard(selectedCardIndex)));
        addRenderableWidget(new PillBtn(ix + halfW + 4, by2, halfW, 16, Component.literal("✕ 删除"), 0xFF991B1B,
                b -> deleteCard(selectedCardIndex)));
    }

    private void addInspectorStepper(int x, int y, int w, Runnable onMinus, Runnable onPlus) {
        addRenderableWidget(new PillBtn(x, y, 22, 17, Component.literal("-"), 0xFF283548, b -> onMinus.run()));
        addRenderableWidget(new PillBtn(x + w - 22, y, 22, 17, Component.literal("+"), 0xFF283548, b -> onPlus.run()));
    }

    private void insertCards(ActionCard... toAdd) {
        LightingShortcut cur = currentShortcut();
        List<ActionCard> copy = new ArrayList<>(cur.cards());
        int insertAt = (selectedCardIndex >= 0 && selectedCardIndex < copy.size())
                ? selectedCardIndex + 1 : copy.size();
        for (ActionCard c : toAdd) {
            if (copy.size() < LightingShortcut.MAX_CARDS) {
                copy.add(insertAt, c);
                insertAt++;
            }
        }
        selectedCardIndex = Math.min(copy.size() - 1, Math.max(0, insertAt - toAdd.length));
        saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger(), copy));
        rebuildWidgets();
    }

    private void updateSelectedCard(ActionCard updated) {
        LightingShortcut cur = currentShortcut();
        List<ActionCard> copy = new ArrayList<>(cur.cards());
        if (selectedCardIndex >= 0 && selectedCardIndex < copy.size()) {
            copy.set(selectedCardIndex, updated.sanitized());
            saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger(), copy));
            rebuildWidgets();
        }
    }

    private void duplicateCard(int index) {
        LightingShortcut cur = currentShortcut();
        List<ActionCard> copy = new ArrayList<>(cur.cards());
        if (index >= 0 && index < copy.size() && copy.size() < LightingShortcut.MAX_CARDS) {
            copy.add(index + 1, copy.get(index));
            selectedCardIndex = index + 1;
            saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger(), copy));
            rebuildWidgets();
        }
    }

    private void deleteCard(int index) {
        LightingShortcut cur = currentShortcut();
        List<ActionCard> copy = new ArrayList<>(cur.cards());
        if (index >= 0 && index < copy.size()) {
            copy.remove(index);
            selectedCardIndex = copy.isEmpty() ? -1 : Math.min(index, copy.size() - 1);
            saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger(), copy));
            rebuildWidgets();
        }
    }

    private void moveCard(int from, int to) {
        LightingShortcut cur = currentShortcut();
        List<ActionCard> copy = new ArrayList<>(cur.cards());
        if (from < 0 || from >= copy.size() || to < 0 || to >= copy.size() || from == to) {
            return;
        }
        ActionCard item = copy.remove(from);
        copy.add(to, item);
        selectedCardIndex = to;
        saveCurrentShortcut(new LightingShortcut(cur.name(), cur.trigger(), copy));
        rebuildWidgets();
    }

    private void saveCurrentShortcut(LightingShortcut updated) {
        LightingShortcut clean = updated.sanitized();
        if (editingSlot >= 0 && editingSlot < slots.size()) {
            slots.set(editingSlot, clean);
        }
        PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.saveSlot(controllerPos, editingSlot, clean));
    }

    @Override
    public void tick() {
        super.tick();
        if (running) {
            pollTicker++;
            if (pollTicker >= 6) {
                pollTicker = 0;
                PacketDistributor.sendToServer(ModNetwork.ShortcutActionPayload.simple(
                        controllerPos, ModNetwork.SHORTCUT_POLL_STATUS, editingSlot));
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int lx = leftPos + LIST_X_OFF;
        int ly = topPos + LIST_Y_OFF;
        if (mouseX >= lx && mouseX <= lx + LIST_W && mouseY >= ly && mouseY <= ly + LIST_H) {
            int count = currentShortcut().cards().size();
            double maxScroll = Math.max(0.0D, count * CARD_STRIDE - LIST_H + 8);
            scrollOffset = Mth.clamp(scrollOffset - scrollY * 18.0D, 0.0D, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int lx = leftPos + LIST_X_OFF;
            int ly = topPos + LIST_Y_OFF;
            if (mouseX >= lx && mouseX <= lx + LIST_W && mouseY >= ly && mouseY <= ly + LIST_H) {
                List<ActionCard> cards = currentShortcut().cards();
                double relY = mouseY - ly + scrollOffset - 4.0D;
                int idx = (int) Math.floor(relY / CARD_STRIDE);
                if (idx >= 0 && idx < cards.size()) {
                    double inCardY = relY - idx * CARD_STRIDE;
                    if (inCardY >= 0 && inCardY <= CARD_H) {
                        int cardRight = lx + LIST_W - 6;
                        // Inline Delete button [✕]
                        if (mouseX >= cardRight - 14 && mouseX <= cardRight - 1) {
                            deleteCard(idx);
                            return true;
                        }
                        // Inline Duplicate button [❐]
                        if (mouseX >= cardRight - 29 && mouseX <= cardRight - 16) {
                            duplicateCard(idx);
                            return true;
                        }
                        // Select & arm drag-and-drop!
                        selectedCardIndex = idx;
                        dragSourceIndex = idx;
                        dragStartY = mouseY;
                        dragMouseY = mouseY;
                        isDragging = false;
                        dragInsertIndex = idx;
                        rebuildWidgets();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && dragSourceIndex >= 0) {
            dragMouseY = mouseY;
            if (!isDragging && Math.abs(mouseY - dragStartY) > 4.0D) {
                isDragging = true;
            }
            if (isDragging) {
                int ly = topPos + LIST_Y_OFF;
                int count = currentShortcut().cards().size();
                double relY = mouseY - ly + scrollOffset - 4.0D;
                dragInsertIndex = Mth.clamp((int) Math.round(relY / CARD_STRIDE), 0, count);
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragSourceIndex >= 0) {
            if (isDragging && dragInsertIndex >= 0) {
                int src = dragSourceIndex;
                int dst = dragInsertIndex;
                if (dst > src) dst--;
                if (dst != src) {
                    moveCard(src, dst);
                }
            }
            dragSourceIndex = -1;
            isDragging = false;
            dragInsertIndex = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, this.width, this.height, 0x9005080F);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        // Main outer Apple-dark frame
        g.fill(leftPos, topPos, leftPos + PANEL_W, topPos + PANEL_H, 0xF50E131D);
        drawBorder(g, leftPos, topPos, PANEL_W, PANEL_H, 0xFF2B3D59);

        // Top Toolbar backdrop
        g.fill(leftPos + 1, topPos + 1, leftPos + PANEL_W - 1, topPos + 29, 0xFF141C2B);
        g.fill(leftPos + 1, topPos + 29, leftPos + PANEL_W - 1, topPos + 30, 0xFF26354D);

        // Left Column: Action Library Card
        g.fill(leftPos + LIB_X_OFF, topPos + 34, leftPos + LIB_X_OFF + LIB_W, topPos + PANEL_H - 8, 0xFF131A26);
        drawBorder(g, leftPos + LIB_X_OFF, topPos + 34, LIB_W, PANEL_H - 42, 0xFF243247);
        g.drawString(this.font, "§7灯光动作", leftPos + LIB_X_OFF + 6, topPos + 37, 0xFF94A3B8, false);
        g.drawString(this.font, "§7流程控制", leftPos + LIB_X_OFF + 6, topPos + 142, 0xFF94A3B8, false);

        // Center Column: Card Flow Canvas
        int lx = leftPos + LIST_X_OFF;
        int ly = topPos + LIST_Y_OFF;
        g.fill(lx, topPos + 34, lx + LIST_W, topPos + PANEL_H - 8, 0xFF0C111A);
        drawBorder(g, lx, topPos + 34, LIST_W, PANEL_H - 42, 0xFF243247);

        // Right Column: Parameter Inspector Card
        int ix = leftPos + INSP_X_OFF;
        g.fill(ix, topPos + 34, ix + INSP_W, topPos + PANEL_H - 8, 0xFF131A26);
        drawBorder(g, ix, topPos + 34, INSP_W, PANEL_H - 42, 0xFF243247);
        renderInspectorHeaderAndValues(g);

        // Render scrollable Action Cards inside scissor clip!
        renderCardList(g, lx, ly, mouseX, mouseY);

        super.render(g, mouseX, mouseY, partialTick);

        // Render floating drag ghost on top of everything
        if (isDragging && dragSourceIndex >= 0 && dragSourceIndex < currentShortcut().cards().size()) {
            ActionCard ghost = currentShortcut().cards().get(dragSourceIndex);
            int gy = (int) dragMouseY - CARD_H / 2;
            g.fill(lx + 8, gy, lx + LIST_W - 8, gy + CARD_H, 0xDD1E3A5F);
            drawBorder(g, lx + 8, gy, LIST_W - 16, CARD_H, 0xFF38BDF8);
            g.drawString(this.font, ghost.type().icon() + " " + trimStr(stripCodes(ghost.summaryText()), 18),
                    lx + 14, gy + 7, 0xFFFFFFFF, false);
        }
    }

    private void renderCardList(GuiGraphics g, int lx, int ly, int mouseX, int mouseY) {
        List<ActionCard> cards = currentShortcut().cards();
        g.enableScissor(lx + 1, ly, lx + LIST_W - 1, ly + LIST_H);

        if (cards.isEmpty()) {
            g.drawCenteredString(this.font, "§7点击左侧【动作库】添加卡片", lx + LIST_W / 2, ly + 82, 0xFF64748B);
            g.drawCenteredString(this.font, "§8支持鼠标拖动卡片自由排序", lx + LIST_W / 2, ly + 96, 0xFF475569);
        } else {
            int[] depths = computeNestingDepths(cards);
            for (int i = 0; i < cards.size(); i++) {
                int cy = (int) (ly + 4 + i * CARD_STRIDE - scrollOffset);
                if (cy + CARD_H < ly || cy > ly + LIST_H) continue;

                ActionCard card = cards.get(i);
                int indent = Math.min(3, depths[i]) * 9;
                int cx = lx + 6 + indent;
                int cw = LIST_W - 12 - indent;

                // Draw nesting guide rails on the left
                for (int d = 0; d < Math.min(3, depths[i]); d++) {
                    int rx = lx + 8 + d * 9;
                    g.fill(rx, cy - 2, rx + 2, cy + CARD_H + 2, 0x666366F1);
                }

                boolean isSel = (i == selectedCardIndex);
                boolean isLive = (running && runningSlot == editingSlot && i == Math.max(0, activeCardIndex - (waitRemaining > 0 ? 1 : 0)));
                boolean isDragSrc = (isDragging && i == dragSourceIndex);

                int bg = isDragSrc ? 0x551E293B : (isLive ? 0xFF132E24 : (isSel ? 0xFF1E2D45 : 0xFF172030));
                int border = isLive ? 0xFF22C55E : (isSel ? 0xFF38BDF8 : 0xFF283548);

                g.fill(cx, cy, cx + cw, cy + CARD_H, bg);
                drawBorder(g, cx, cy, cw, CARD_H, border);

                // Colored Apple Shortcuts icon badge
                g.fill(cx + 3, cy + 3, cx + 18, cy + CARD_H - 3, card.type().badgeColor());
                g.drawCenteredString(this.font, card.type().icon(), cx + 11, cy + 7, 0xFFFFFFFF);

                // Natural-language summary text
                String text = card.summaryText();
                int maxTextW = cw - 52;
                g.drawString(this.font, trimPixelWidth(text, maxTextW), cx + 22, cy + 7, 0xFFF1F5F9, false);

                // Inline Duplicate [❐] and Delete [✕] mini-buttons
                int cardRight = lx + LIST_W - 6;
                boolean hoverDup = mouseX >= cardRight - 29 && mouseX <= cardRight - 16 && mouseY >= cy + 4 && mouseY <= cy + CARD_H - 4;
                boolean hoverDel = mouseX >= cardRight - 14 && mouseX <= cardRight - 1 && mouseY >= cy + 4 && mouseY <= cy + CARD_H - 4;
                g.fill(cardRight - 29, cy + 4, cardRight - 16, cy + CARD_H - 4, hoverDup ? 0xFF2563EB : 0xFF223044);
                g.drawCenteredString(this.font, "❐", cardRight - 22, cy + 7, 0xFFCBD5E1);
                g.fill(cardRight - 14, cy + 4, cardRight - 1, cy + CARD_H - 4, hoverDel ? 0xFFDC2626 : 0xFF3A232B);
                g.drawCenteredString(this.font, "✕", cardRight - 7, cy + 7, 0xFFFCA5A5);

                // Live Wait progress bar at bottom of active WAIT card
                if (isLive && card.type() == ActionType.WAIT && waitTotal > 0) {
                    float progress = 1.0F - Mth.clamp((float) waitRemaining / (float) waitTotal, 0.0F, 1.0F);
                    int barW = Math.round((cw - 2) * progress);
                    g.fill(cx + 1, cy + CARD_H - 3, cx + 1 + barW, cy + CARD_H - 1, 0xFF22C55E);
                }
            }

            // Glowing Apple-Blue drop insertion bar during drag-and-drop!
            if (isDragging && dragInsertIndex >= 0) {
                int iy = (int) (ly + 2 + dragInsertIndex * CARD_STRIDE - scrollOffset);
                g.fill(lx + 6, iy, lx + LIST_W - 6, iy + 2, 0xFF38BDF8);
                g.fill(lx + 4, iy - 1, lx + 8, iy + 3, 0xFF93C5FD);
                g.fill(lx + LIST_W - 8, iy - 1, lx + LIST_W - 4, iy + 3, 0xFF93C5FD);
            }
        }
        g.disableScissor();

        // Scrollbar indicator if overflowing
        int totalH = cards.size() * CARD_STRIDE + 8;
        if (totalH > LIST_H) {
            int trackH = LIST_H - 6;
            int thumbH = Math.max(18, (int) (trackH * (LIST_H / (double) totalH)));
            int thumbY = ly + 3 + (int) ((trackH - thumbH) * (scrollOffset / (double) (totalH - LIST_H)));
            g.fill(lx + LIST_W - 3, thumbY, lx + LIST_W - 1, thumbY + thumbH, 0xAA64748B);
        }
    }

    private void renderInspectorHeaderAndValues(GuiGraphics g) {
        int ix = leftPos + INSP_X_OFF;
        List<ActionCard> cards = currentShortcut().cards();
        if (selectedCardIndex < 0 || selectedCardIndex >= cards.size()) {
            g.drawString(this.font, "§7参数配置", ix + 8, topPos + 40, 0xFF94A3B8, false);
            g.drawString(this.font, "§8选中中间任意卡片", ix + 10, topPos + 100, 0xFF64748B, false);
            g.drawString(this.font, "§8即可在此调节参数", ix + 10, topPos + 114, 0xFF64748B, false);
            g.drawString(this.font, "§7当前绑定: §e" + boundCount + " 盏", ix + 10, topPos + 248, 0xFF94A3B8, false);
            return;
        }

        ActionCard card = cards.get(selectedCardIndex);
        g.fill(ix + 1, topPos + 35, ix + INSP_W - 1, topPos + 52, 0xFF1A2436);
        g.fill(ix + 5, topPos + 38, ix + 16, topPos + 49, card.type().badgeColor());
        g.drawString(this.font, "§f" + card.type().label() + " §7#" + (selectedCardIndex + 1),
                ix + 20, topPos + 40, 0xFFFFFFFF, false);

        int px = ix + 29;
        int pw = INSP_W - 58;
        int y = topPos + 56;
        switch (card.type()) {
            case SET_BRIGHTNESS -> {
                drawMiniPill(g, px, y + 28, pw, 17, "亮度 " + Mth.clamp(card.intParam1(), 1, 15));
                drawMiniPill(g, px, y + 58, pw, 17, card.intParam2() <= 0 ? "射程 保持" : (card.intParam2() + " 格"));
            }
            case SET_COLOR -> drawMiniPill(g, px, y + 104, pw, 17, ActionCard.formatSec(Math.max(5, card.intParam2())));
            case SET_GIMBAL -> {
                drawMiniPill(g, px, y + 26, pw, 17, "水平 " + (card.intParam1() >= 0 ? "+" : "") + card.intParam1() + "°");
                drawMiniPill(g, px, y + 54, pw, 17, "俯仰 " + (card.intParam2() >= 0 ? "+" : "") + card.intParam2() + "°");
            }
            case WAIT -> drawMiniPill(g, px, y + 68, pw, 17, ActionCard.formatSec(Mth.clamp(card.intParam1(), 5, 600)));
            case REPEAT_START -> {
                if (card.intParam1() > 0) {
                    drawMiniPill(g, px, y + 28, pw, 17, card.intParam1() + " 次");
                }
            }
            case REPEAT_END, IF_ELSE, IF_END -> {
                g.drawString(this.font, "§7流程边界标记卡片", ix + 10, y + 8, 0xFF94A3B8, false);
                g.drawString(this.font, "§8可拖动位置调整范围", ix + 10, y + 22, 0xFF64748B, false);
            }
            default -> {
            }
        }
    }

    private static int[] computeNestingDepths(List<ActionCard> cards) {
        int[] depths = new int[cards.size()];
        int cur = 0;
        for (int i = 0; i < cards.size(); i++) {
            ActionType t = cards.get(i).type();
            if (t.isBlockCloser()) {
                cur = Math.max(0, cur - 1);
                depths[i] = cur;
            } else if (t == ActionType.IF_ELSE) {
                depths[i] = Math.max(0, cur - 1);
            } else {
                depths[i] = cur;
                if (t.isBlockOpener()) {
                    cur++;
                }
            }
        }
        return depths;
    }

    private String trimPixelWidth(String text, int maxPx) {
        if (this.font.width(text) <= maxPx) return text;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            sb.append(ch);
            if (ch == '§' && i + 1 < text.length()) {
                sb.append(text.charAt(++i));
                continue;
            }
            if (this.font.width(sb + "…") > maxPx) {
                sb.setLength(Math.max(0, sb.length() - 1));
                sb.append("…");
                break;
            }
        }
        return sb.toString();
    }

    private static String trimStr(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "…";
    }

    private static String stripCodes(String s) {
        return s == null ? "" : s.replaceAll("§.", "");
    }

    private void drawMiniPill(GuiGraphics g, int x, int y, int w, int h, String text) {
        g.fill(x, y, x + w, y + h, 0xFF0C111A);
        drawBorder(g, x, y, w, h, 0xFF2C3E58);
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

    private static final class PillBtn extends Button {
        private final int accentBg;

        PillBtn(int x, int y, int w, int h, Component msg, int accentBg, OnPress onPress) {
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

    private static final class ColorSwatchBtn extends Button {
        private final int swatchArgb;
        private final boolean selected;

        ColorSwatchBtn(int x, int y, int w, int h, int swatchArgb, boolean selected, OnPress onPress) {
            super(x, y, w, h, Component.empty(), onPress, DEFAULT_NARRATION);
            this.swatchArgb = swatchArgb;
            this.selected = selected;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), swatchArgb);
            int br = selected ? 0xFFFFFFFF : (isHoveredOrFocused() ? 0xFFCBD5E1 : 0xFF0F172A);
            drawBorder(g, getX(), getY(), getWidth(), getHeight(), br);
        }
    }
}
