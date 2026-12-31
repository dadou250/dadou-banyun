package dadou.banyun;

import dadou.banyun.core.PearlSim;
import dadou.banyun.core.PearlSim.Box;
import dadou.banyun.core.ThrowPlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 拿「照 1.21.4 服务器一步一步抄的物理」（Ref1214）给插件里的模拟器对答案：
 *   1. 竖直方向每一刻的高度，两边要一模一样
 *   2. 水柱多深会砸到底，两边说法要一致；插件说太浅的，照抄的物理里真的会砸到底
 *   3. 插件敢扔的，在照抄的物理里带着随机散布扔几万次，一次都不能碰到东西
 */
public final class PearlTest {
    /**
     * 一根水柱。地面方块顶面是 y=65（脚底 65），最上面一格水是 y=64。
     *
     * @param water 水一共几格
     * @param still 最上面几格不冒泡（比如泡在水里的活板门那一格）
     * @param above 水面上面那一格是什么：EMPTY 空气，OTHER 别的方块（比如掀开的盖子）
     * @param extra 额外的碰撞箱（竖着的活板门等）
     */
    static PearlSim.World world(int water, int still, byte above, boolean down, List<Box> extra) {
        int low = 65 - water;
        List<Box> b = new ArrayList<>(extra);
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) if (x != 0 || z != 0) b.add(new Box(x, low - 1, z, x + 1, 65, z + 1));
        b.add(new Box(0, low - 1, 0, 1, low - 0.125, 1)); // 灵魂沙
        byte[] c = new byte[water + 9];
        c[0] = PearlSim.OTHER;
        for (int i = 1; i <= water; i++) c[i] = i > water - still ? PearlSim.STILL : down ? PearlSim.DOWN : PearlSim.UP;
        c[water + 1] = above;
        return new PearlSim.World(b, 0, 0, 64 + 8 / 9.0, low - 0.125, low - 1, c, false);
    }

    static int checks;

    /** 竖直方向一刻一刻对。 */
    static void paths() {
        double worst = 0;
        for (int water = 2; water <= 14; water++)
            for (int still = 0; still <= 2 && still < water; still++)
                for (byte above : new byte[]{PearlSim.EMPTY, PearlSim.OTHER})
                    for (double start = 65.4; start < 69.3; start += 0.13)
                        for (double vy : new double[]{-1.5, -1.5 * (1 + PearlSim.SPREAD), -1.5 * (1 - PearlSim.SPREAD), -1.455, -0.4, 0.3}) {
                            PearlSim.World w = world(water, still, above, false, List.of());
                            int n = 500;
                            double[] mine = PearlSim.path(w, start, vy, n);
                            // 照抄的那份：不放任何碰撞箱，这样砸不到底，可以一直比下去
                            Ref1214 r = new Ref1214(Ref1214.of(w), List.of(), 0.5, start, 0.5, new double[]{0, vy, 0});
                            for (int t = 0; t < n; t++) {
                                r.tick();
                                double d = Math.abs(r.y - mine[t]);
                                worst = Math.max(worst, d);
                                if (d > 1e-6) throw new AssertionError("第 " + t + " 刻高度对不上：水 " + water + " 格，不冒泡 " + still + " 格，上面 " + above + "，出手 " + start + "，速度 " + vy
                                    + "，照抄的 " + r.y + "，插件的 " + mine[t]);
                                if (r.y < w.waterLow() - 3) break;
                            }
                            checks++;
                        }
        System.out.printf("竖直方向对了 %d 种情况，每一刻的高度最多差 %.1e 格%n", checks, worst);
    }

    /** 照抄的物理：从这个高度直着往下扔，会不会砸到底；不会的话最低离水底多远、之后在哪上下晃。 */
    static double[] drop(PearlSim.World w, double start, double vy) {
        Ref1214 r = new Ref1214(Ref1214.of(w), w.boxes(), 0.5, start, 0.5, new double[]{0, vy, 0});
        double lowest = 1e9, lo = 1e9, hi = -1e9;
        for (int t = 0; t < 600; t++) {
            if (r.tick()) return new double[]{-1, 0, 0};
            lowest = Math.min(lowest, r.y);
            if (t > 400) {
                lo = Math.min(lo, r.y);
                hi = Math.max(hi, r.y);
            }
        }
        return new double[]{lowest - w.waterLow(), lo, hi};
    }

    /** 多深会砸到底。 */
    static void depths() {
        int n = 0, flawed = 0;
        StringBuilder table = new StringBuilder();
        for (int still = 0; still <= 1; still++)
            for (byte above : new byte[]{PearlSim.EMPTY, PearlSim.OTHER})
                for (double feet : new double[]{65, 66, 67}) {
                    StringBuilder row = new StringBuilder();
                    int need = -1;
                    for (int water = 2; water <= 12; water++) {
                        if (still >= water) continue;
                        PearlSim.World w = world(water, still, above, false, List.of());
                        double start = feet + ThrowPlanner.SNEAK_EYE - ThrowPlanner.START_BELOW_EYE;
                        // 最坏的散布：往下偏到头
                        double[] real = drop(w, start, -1.5 * (1 + PearlSim.SPREAD));
                        PearlSim.Dive d = w.dive(feet);
                        if (d.hit() != (real[0] < 0)) throw new AssertionError("砸不砸底说法不一样：水 " + water + " 不冒泡 " + still + " 上面 " + above + " 脚底 " + feet);
                        if (!d.hit() && Math.abs(d.lowest() - w.waterLow() - real[0]) > 1e-6) throw new AssertionError("最低点对不上");
                        String flaw = ThrowPlanner.flaw(w, List.of(new ThrowPlanner.Side(1, 0, feet)));
                        boolean tight = real[0] < ThrowPlanner.MIN_FLOOR - 0.05;
                        if ((flaw != null) != tight) throw new AssertionError("该不该拦说法不一样：" + flaw + " 实际离底 " + real[0]);
                        if (flaw != null) flawed++;
                        else if (need < 0) need = water;
                        row.append(real[0] < 0 ? " 砸底" : String.format(" %.2f", real[0]));
                        n++;
                    }
                    table.append(String.format("  %s，水面上是%s，站在高出水面 %.0f 格的地方：水深 %d 格起才能扔。水深 2 到 12 格时离水底：%s%n",
                        still == 0 ? "整根都是气泡柱" : "最上面一格是泡着活板门的水", above == PearlSim.EMPTY ? "空气" : "别的方块", feet - 65, need, row));
                }
        System.out.print(table);
        System.out.printf("水柱深浅对了 %d 种，其中 %d 种太浅、插件会拦下来%n", n, flawed);
    }

    /** 往下吸的气泡柱、没有气泡的水柱，都要说得出毛病。 */
    static void broken() {
        PearlSim.World suck = world(8, 0, PearlSim.EMPTY, true, List.of());
        if (ThrowPlanner.flaw(suck, List.of()) == null || !suck.sucks()) throw new AssertionError("往下吸的气泡柱没认出来");
        if (ThrowPlanner.plan(suck, new ThrowPlanner.Side(1, 0, 65)) != null) throw new AssertionError("往下吸的气泡柱不该敢扔");
        PearlSim.World flat = world(8, 8, PearlSim.EMPTY, false, List.of());
        if (ThrowPlanner.flaw(flat, List.of()) == null) throw new AssertionError("没有气泡的水柱没认出来");
        if (ThrowPlanner.plan(flat, new ThrowPlanner.Side(1, 0, 65)) != null) throw new AssertionError("没有气泡的水柱不该敢扔");
        System.out.println("往下吸的气泡柱、没有气泡的水柱：都认出来了，都没敢扔");
    }

    /** 插件敢扔的，在照抄的物理里真扔。 */
    static void throwsOk() {
        Random r = new Random(5);
        double t = 3 / 16.0;
        int plans = 0, none = 0, thrown = 0, bad = 0, slowest = 0;
        double gap = 9, room = 9, ms = 0;
        // 泡在水里竖着的触发门，贴在北、南、西、东；或者没有
        Box[] doors = {null, new Box(0, 64, 0, 1, 65, t), new Box(0, 64, 1 - t, 1, 65, 1), new Box(0, 64, 0, t, 65, 1), new Box(1 - t, 64, 0, 1, 65, 1)};
        for (int water = 4; water <= 13; water += 1)
            for (int still = 0; still <= 1; still++)
                for (Box door : doors) {
                    if ((door != null) != (still == 1)) continue;
                    for (byte above : new byte[]{PearlSim.EMPTY, PearlSim.OTHER}) {
                        List<Box> extra = new ArrayList<>();
                        if (door != null) extra.add(door);
                        // 水面上方掀开的盖子，贴在北边
                        if (above == PearlSim.OTHER) extra.add(new Box(0, 65, 0, 1, 66, t));
                        PearlSim.World w = world(water, still, above, false, extra);
                        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            ThrowPlanner.Side s = new ThrowPlanner.Side(d[0], d[1], 65);
                            long t0 = System.nanoTime();
                            ThrowPlanner.Plan plan = ThrowPlanner.plan(w, s);
                            if (plans + none > 30) ms = Math.max(ms, (System.nanoTime() - t0) / 1e6);
                            if (plan == null) {
                                none++;
                                continue;
                            }
                            if (ThrowPlanner.flaw(w, List.of(s)) != null) throw new AssertionError("开始前会拦下来，其实却敢扔：水 " + water + " 不冒泡 " + still + " 上面 " + above);
                            plans++;
                            gap = Math.min(gap, plan.aim().gap());
                            room = Math.min(room, plan.aim().floor());
                            for (int i = 0; i < 400; i++) {
                                // 站位有 ±0.03 的误差，每 50 次按实际站位重新算角度，和真实流程一样
                                if (i % 50 == 0) {
                                    px = s.throwX(w, plan.overhang()) + (r.nextDouble() - 0.5) * 0.06;
                                    pz = s.throwZ(w, plan.overhang()) + (r.nextDouble() - 0.5) * 0.06;
                                    aim = ThrowPlanner.aim(w, px, 65, pz, ThrowPlanner.SNEAK_EYE);
                                }
                                if (aim == null || aim.gap() < ThrowPlanner.MIN_GAP) continue;
                                Ref1214 p = new Ref1214(Ref1214.of(w), w.boxes(), px, 65 + 1.27f - 0.1f, pz, Ref1214.shoot(aim.yaw(), aim.pitch(), r));
                                thrown++;
                                int n = 0;
                                boolean hit = false;
                                while (n < 700 && !(hit = p.tick())) n++;
                                if (hit) {
                                    bad++;
                                    if (bad < 6) System.out.printf("  失手：水 %d 格 不冒泡 %d 上面 %d 站位 %d,%d 探出 %.2f 角度 %.1f/%.1f 间隙 %.3f 离底 %.2f，第 %d 刻碰到 %s%n",
                                        water, still, above, d[0], d[1], plan.overhang(), aim.yaw(), aim.pitch(), aim.gap(), aim.floor(), n, p.hit);
                                }
                                slowest = Math.max(slowest, n);
                            }
                        }
                    }
                }
        System.out.printf("敢扔的站位 %d 个（不敢扔的 %d 个），照抄的物理里真扔 %d 次，碰到东西 %d 次；离墙最近 %.3f 格，离水底最近 %.2f 格；算一边最慢 %.0f 毫秒%n",
            plans, none, thrown, bad, gap, room, ms);
        if (bad > 0) throw new AssertionError("有失手");
        if (plans < 100) throw new AssertionError("敢扔的太少，测试没测到东西");
    }

    private static double px, pz;
    private static ThrowPlanner.Aim aim;

    public static void main(String[] a) {
        paths();
        depths();
        broken();
        throwsOk();
        System.out.println("合格");
    }
}
