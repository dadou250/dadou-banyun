package dadou.banyun.mc;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalNear;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 用 Baritone 走路。
 * 走之前先关掉它的挖方块、放方块、跑酷，只准用脚走，不会动你基地里的任何东西；一到地方就恢复你原来的设置。
 * 只有飞行自救、而且走不出去的时候，才会让它挖。
 */
public final class Walk {
    private final List<Runnable> restore = new ArrayList<>();
    private boolean going;

    private static IBaritone baritone() {
        return BaritoneAPI.getProvider().getPrimaryBaritone();
    }

    /** 走到这些格子里的任意一格。 */
    public void to(Collection<BlockPos> cells) {
        go(new GoalComposite(cells.stream().map(GoalBlock::new).toArray(Goal[]::new)));
    }

    /** 走到某个方块附近几格内。 */
    public void near(BlockPos p, int range) {
        go(new GoalNear(p, range));
    }

    /**
     * 自救用：走去这一格。
     *
     * @param dig  允许挖开挡路的
     * @param fall 一次最多往下跳几格
     */
    public void out(BlockPos p, boolean dig, int fall) {
        restore();
        gentle();
        Settings s = BaritoneAPI.getSettings();
        set(s.maxFallHeightNoWater, Math.max(3, fall));
        set(s.allowDiagonalDescend, false);
        // 绕着怪走，别踩岩浆块；不管你平时怎么设，自救的时候要跑快一点
        set(s.avoidance, true);
        set(s.mobAvoidanceRadius, 10);
        set(s.mobAvoidanceCoefficient, 2.5);
        set(s.allowWalkOnMagmaBlocks, false);
        set(s.assumeWalkOnLava, false);
        set(s.allowSprint, true);
        if (dig) {
            set(s.allowBreak, true);
            set(s.allowInventory, true);
            set(s.allowDownward, true);
        }
        go(new GoalBlock(p));
    }

    private void go(Goal goal) {
        gentle();
        baritone().getCustomGoalProcess().setGoalAndPath(goal);
        going = true;
    }

    public boolean active() {
        return going && (baritone().getCustomGoalProcess().isActive() || baritone().getPathingBehavior().isPathing());
    }

    public void stop() {
        if (!going) return;
        going = false;
        baritone().getPathingBehavior().cancelEverything();
    }

    private void gentle() {
        if (!restore.isEmpty()) return;
        Settings s = BaritoneAPI.getSettings();
        off(s.allowBreak);
        off(s.allowPlace);
        off(s.allowParkour);
        off(s.allowParkourPlace);
        off(s.allowInventory);
        off(s.allowWaterBucketFall);
        off(s.allowDownward);
        off(s.allowDiagonalAscend);
        off(s.rightClickContainerOnArrival);
        off(s.disconnectOnArrival);
        set(s.allowBreakAnyway, List.of());
    }

    private void off(Settings.Setting<Boolean> s) {
        set(s, false);
    }

    private <T> void set(Settings.Setting<T> s, T v) {
        T old = s.value;
        s.value = v;
        restore.add(() -> s.value = old);
    }

    /** 停下，并恢复你原来的 Baritone 设置。 */
    public void restore() {
        if (going) stop();
        // 同一样改过两次的话，先还后改的
        for (int i = restore.size() - 1; i >= 0; i--) restore.get(i).run();
        restore.clear();
    }
}
