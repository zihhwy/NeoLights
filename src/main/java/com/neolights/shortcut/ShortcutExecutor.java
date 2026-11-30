package com.neolights.shortcut;

import com.neolights.block.LightFixtureBlockEntity;
import com.neolights.block.WallControllerBlockEntity;
import com.neolights.data.FixtureCategory;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Lightweight, deterministic Action Card Virtual Machine for Apple Shortcuts-style lighting programs.
 * Supports sequential actions, waits, nested loops, if/else conditions, and event triggers with zero lag.
 */
public final class ShortcutExecutor {
    private static final int MAX_OPS_PER_TICK = 16;

    private boolean running = false;
    private int activeSlot = 0;
    private int pc = 0;
    private int waitRemaining = 0;
    private int waitTotal = 0;
    private final Deque<LoopFrame> loopStack = new ArrayDeque<>();

    // Edge-detection state for world event triggers
    private boolean lastWasNight = false;
    private boolean initializedDayState = false;
    private int triggerPollCooldown = 0;

    private record LoopFrame(int startPc, int remainingIterations) {
    }

    public boolean isRunning() {
        return running;
    }

    public int getActiveSlot() {
        return activeSlot;
    }

    public int getActiveCardIndex() {
        return pc;
    }

    public int getWaitRemaining() {
        return waitRemaining;
    }

    public int getWaitTotal() {
        return waitTotal;
    }

    public void startSlot(int slotIdx) {
        this.activeSlot = Math.floorMod(slotIdx, LightingShortcut.SLOT_COUNT);
        this.running = true;
        this.pc = 0;
        this.waitRemaining = 0;
        this.waitTotal = 0;
        this.loopStack.clear();
    }

    public void stop() {
        this.running = false;
        this.pc = 0;
        this.waitRemaining = 0;
        this.waitTotal = 0;
        this.loopStack.clear();
    }

    /**
     * Called when redstone rises (0 -> 1) on the Wall Controller.
     * Returns true if a REDSTONE_RISING shortcut consumed the event!
     */
    public boolean onRedstoneRising(List<LightingShortcut> slots) {
        for (int i = 0; i < slots.size(); i++) {
            LightingShortcut sc = slots.get(i);
            if (sc.trigger() == ShortcutTrigger.REDSTONE_RISING && !sc.cards().isEmpty()) {
                startSlot(i);
                return true;
            }
        }
        return false;
    }

    public void tick(ServerLevel level, WallControllerBlockEntity ctrl, List<LightingShortcut> slots) {
        if (!ctrl.isMasterOn() || slots == null || slots.isEmpty()) {
            return;
        }

        // Poll passive event triggers every 10 ticks (0.5s)
        triggerPollCooldown++;
        if (triggerPollCooldown >= 10) {
            triggerPollCooldown = 0;
            pollEventTriggers(level, ctrl, slots);
        }

        if (!running) {
            return;
        }
        if (activeSlot < 0 || activeSlot >= slots.size()) {
            stop();
            return;
        }

        LightingShortcut active = slots.get(activeSlot);
        List<ActionCard> cards = active.cards();
        if (cards.isEmpty()) {
            stop();
            return;
        }

        // If REDSTONE_HIGH trigger lost power, stop cleanly
        if (active.trigger() == ShortcutTrigger.REDSTONE_HIGH && !level.hasNeighborSignal(ctrl.getBlockPos())) {
            stop();
            return;
        }

        // Handle active WAIT countdown
        if (waitRemaining > 0) {
            waitRemaining--;
            return;
        }

        int ops = 0;
        while (ops < MAX_OPS_PER_TICK && running) {
            if (pc < 0 || pc >= cards.size()) {
                if (active.trigger() == ShortcutTrigger.ALWAYS_LOOP
                        || (active.trigger() == ShortcutTrigger.REDSTONE_HIGH && level.hasNeighborSignal(ctrl.getBlockPos()))) {
                    pc = 0;
                    loopStack.clear();
                    ops++;
                    continue;
                } else {
                    stop();
                    return;
                }
            }

            ActionCard card = cards.get(pc);
            ops++;

            switch (card.type()) {
                case SET_POWER -> {
                    for (LightFixtureBlockEntity fbe : ctrl.getLoadedBoundFixtures(level)) {
                        if (card.target().matches(fbe)) {
                            fbe.applyShortcutPower(level, card.intParam1());
                        }
                    }
                    pc++;
                }
                case SET_BRIGHTNESS -> {
                    for (LightFixtureBlockEntity fbe : ctrl.getLoadedBoundFixtures(level)) {
                        if (card.target().matches(fbe)) {
                            fbe.applyShortcutBrightness(level, card.intParam1(), card.intParam2());
                        }
                    }
                    pc++;
                }
                case SET_COLOR -> {
                    int dur = Math.max(5, card.intParam2());
                    for (LightFixtureBlockEntity fbe : ctrl.getLoadedBoundFixtures(level)) {
                        if (card.target().matches(fbe)) {
                            fbe.applyShortcutColor(level, card.intParam1(), card.color(), card.flag1(), dur);
                        }
                    }
                    pc++;
                }
                case SET_GIMBAL -> {
                    int dur = 20;
                    for (LightFixtureBlockEntity fbe : ctrl.getLoadedBoundFixtures(level)) {
                        if (card.target().matches(fbe) && fbe.isGimbalMount()) {
                            float sign = (card.flag2() && (fbe.getGroupId() == 1 || fbe.getGroupId() == 3)) ? -1.0F : 1.0F;
                            fbe.applyShortcutGimbal(level, card.intParam1() * sign, card.intParam2(), card.flag1(), dur);
                        }
                    }
                    pc++;
                }
                case APPLY_SCENE -> {
                    ctrl.applySceneFromShortcut(level, card.scene());
                    pc++;
                }
                case WAIT -> {
                    int ticks = Math.max(1, card.intParam1());
                    this.waitTotal = ticks;
                    this.waitRemaining = ticks - 1;
                    pc++;
                    return;
                }
                case REPEAT_START -> {
                    int count = card.intParam1(); // 0 = infinite
                    loopStack.push(new LoopFrame(pc, count <= 0 ? -1 : count));
                    pc++;
                }
                case REPEAT_END -> {
                    if (!loopStack.isEmpty()) {
                        LoopFrame top = loopStack.pop();
                        if (top.remainingIterations < 0) {
                            // Infinite loop
                            loopStack.push(top);
                            pc = top.startPc + 1;
                        } else if (top.remainingIterations > 1) {
                            loopStack.push(new LoopFrame(top.startPc, top.remainingIterations - 1));
                            pc = top.startPc + 1;
                        } else {
                            pc++;
                        }
                    } else {
                        pc++;
                    }
                }
                case IF_START -> {
                    boolean condMet = evaluateCondition(level, ctrl, card.condition());
                    if (condMet) {
                        pc++;
                    } else {
                        // Jump to matching IF_ELSE + 1, or IF_END + 1
                        pc = findMatchingElseOrEnd(cards, pc);
                    }
                }
                case IF_ELSE -> {
                    // We reached ELSE after finishing the TRUE branch -> jump past matching IF_END
                    pc = findMatchingIfEnd(cards, pc);
                }
                case IF_END -> pc++;
            }
        }
    }

    private void pollEventTriggers(ServerLevel level, WallControllerBlockEntity ctrl, List<LightingShortcut> slots) {
        long dayTime = level.getDayTime() % 24000L;
        boolean isNight = dayTime >= 12500L && dayTime < 23500L;
        if (!initializedDayState) {
            initializedDayState = true;
            lastWasNight = isNight;
        } else if (isNight != lastWasNight) {
            lastWasNight = isNight;
            ShortcutTrigger desired = isNight ? ShortcutTrigger.NIGHT_FALL : ShortcutTrigger.DAWN_BREAK;
            for (int i = 0; i < slots.size(); i++) {
                if (slots.get(i).trigger() == desired && !slots.get(i).cards().isEmpty()) {
                    startSlot(i);
                    return;
                }
            }
        }

        if (!running) {
            boolean powered = level.hasNeighborSignal(ctrl.getBlockPos());
            for (int i = 0; i < slots.size(); i++) {
                ShortcutTrigger tr = slots.get(i).trigger();
                if (slots.get(i).cards().isEmpty()) continue;
                if (tr == ShortcutTrigger.ALWAYS_LOOP) {
                    startSlot(i);
                    return;
                }
                if (tr == ShortcutTrigger.REDSTONE_HIGH && powered) {
                    startSlot(i);
                    return;
                }
            }
        }
    }

    private boolean evaluateCondition(ServerLevel level, WallControllerBlockEntity ctrl, ShortcutCondition cond) {
        BlockPos pos = ctrl.getBlockPos();
        return switch (cond) {
            case REDSTONE_POWERED -> level.hasNeighborSignal(pos);
            case IS_NIGHT -> {
                long t = level.getDayTime() % 24000L;
                yield t >= 12500L && t < 23500L;
            }
            case IS_RAINING -> level.isRaining();
            case MAIN_LIGHT_ON -> {
                for (LightFixtureBlockEntity fbe : ctrl.getLoadedBoundFixtures(level)) {
                    if (fbe.getKind().category() == FixtureCategory.MAIN_LIGHT && fbe.isEnabled()) {
                        yield true;
                    }
                }
                yield false;
            }
            case SPOT_LIGHT_ON -> {
                for (LightFixtureBlockEntity fbe : ctrl.getLoadedBoundFixtures(level)) {
                    if (fbe.getKind().category() == FixtureCategory.SPOTLIGHT && fbe.isEnabled()) {
                        yield true;
                    }
                }
                yield false;
            }
            case PLAYER_NEARBY -> {
                if (ctrl.hasBoundSensors()) {
                    yield ctrl.hasBoundSensorTriggered(level);
                }
                Player nearest = level.getNearestPlayer(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 16.0D, false);
                yield nearest != null && !nearest.isSpectator();
            }
        };
    }

    private static int findMatchingElseOrEnd(List<ActionCard> cards, int ifStartIdx) {
        int depth = 0;
        for (int i = ifStartIdx + 1; i < cards.size(); i++) {
            ActionType t = cards.get(i).type();
            if (t == ActionType.IF_START) {
                depth++;
            } else if (t == ActionType.IF_ELSE && depth == 0) {
                return i + 1;
            } else if (t == ActionType.IF_END) {
                if (depth == 0) {
                    return i + 1;
                }
                depth--;
            }
        }
        return cards.size();
    }

    private static int findMatchingIfEnd(List<ActionCard> cards, int elseIdx) {
        int depth = 0;
        for (int i = elseIdx + 1; i < cards.size(); i++) {
            ActionType t = cards.get(i).type();
            if (t == ActionType.IF_START) {
                depth++;
            } else if (t == ActionType.IF_END) {
                if (depth == 0) {
                    return i + 1;
                }
                depth--;
            }
        }
        return cards.size();
    }
}
