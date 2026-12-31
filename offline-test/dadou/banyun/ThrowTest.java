package dadou.banyun;

import dadou.banyun.core.PearlSim;
import dadou.banyun.core.PearlSim.Box;
import dadou.banyun.core.ThrowPlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 扔珍珠：各种机关造型下，算出来的角度用独立写的物理再扔几万次，看有没有失手。 */
public final class ThrowTest {
    /** doorSide: 0=北 1=南 2=西 3=东（打开后贴在哪一面）；doorUp: 活板门比地面高几格（0=和地面齐平那层，1=立在地面上） */
    static PearlSim.World world(int doorSide, int doorUp, int depth, int waterDrop) {
        List<Box> b = new ArrayList<>();
        int floor = 64; // 地面方块 y，脚底 = 65
        int top = floor - waterDrop; // 最上面那格水
        int low = top - depth + 1;
        for (int y = low - 1; y <= floor; y++)
            for (int x = -2; x <= 2; x++)
                for (int z = -2; z <= 2; z++) {
                    if (x == 0 && z == 0) continue;
                    b.add(new Box(x, y, z, x + 1, y + 1, z + 1));
                }
        b.add(new Box(0, low - 1, 0, 1, low - 0.125, 1)); // 灵魂沙
        double t = 3 / 16.0;
        int dy = floor + doorUp;
        switch (doorSide) {
            case 0 -> b.add(new Box(0, dy, 0, 1, dy + 1, t));
            case 1 -> b.add(new Box(0, dy, 1 - t, 1, dy + 1, 1));
            case 2 -> b.add(new Box(0, dy, 0, t, dy + 1, 1));
            case 3 -> b.add(new Box(1 - t, dy, 0, 1, dy + 1, 1));
            default -> {
            }
        }
        // 水柱这一列每一格是什么：从灵魂沙往上全是气泡柱；水面正上方那一格如果立着活板门就不是空气
        byte[] c = new byte[depth + 9];
        c[0] = PearlSim.OTHER;
        for (int i = 1; i <= depth; i++) c[i] = PearlSim.UP;
        for (int y = top + 1; y <= floor + 2; y++) if (doorSide >= 0 && y == dy) c[y - (low - 1)] = PearlSim.OTHER;
        return new PearlSim.World(b, 0, 0, top + 8 / 9.0, low - 0.125, low - 1, c, false);
    }

    /** 照 1.21.4 服务器一步一步抄的物理（Ref1214），带三角分布的随机散布真扔一次。没碰到任何东西返回 true。 */
    static boolean real(PearlSim.World w, double x, double y, double z, double yaw, double pitch, Random r) {
        Ref1214 p = new Ref1214(Ref1214.of(w), w.boxes(), x, y, z, Ref1214.shoot(yaw, pitch, r));
        for (int t = 0; t < 400; t++) if (p.tick()) return false;
        return p.wasTouchingWater || p.y < w.waterTop() + 3;
    }

    public static void main(String[] a) {
        Random r = new Random(7);
        int cases = 0, blocked = 0, shallow = 0, thrown = 0, missed = 0;
        double worst = 9, slow = 0;
        for (int side = -1; side < 4; side++)
            for (int up = 0; up <= 1; up++)
                for (int depth = 4; depth <= 10; depth += 2)
                    for (int drop = 1; drop <= 2; drop++)
                        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            PearlSim.World w = world(side, up, depth, drop);
                            var s = new ThrowPlanner.Side(d[0], d[1], 65);
                            long t0 = System.nanoTime();
                            var plan = ThrowPlanner.plan(w, s);
                            double ms = (System.nanoTime() - t0) / 1e6;
                            slow = Math.max(slow, cases > 20 ? ms : 0);
                            cases++;
                            // 门扇立在这一边脚边，人探不出去
                            boolean leafAtFeet = up == 1 && (side == 0 && d[1] < 0 || side == 1 && d[1] > 0 || side == 2 && d[0] < 0 || side == 3 && d[0] > 0);
                            String flaw = ThrowPlanner.why(w, List.of(s));
                            if (plan == null) {
                                // 不敢扔只能有两个原因：门扇挡着人探不出去，或者水柱太浅会砸到底
                                if (flaw != null) {
                                    // 太浅的：照抄的物理里直着往下扔，真的会砸到底或者离底不到 0.3 格
                                    Ref1214 q = new Ref1214(Ref1214.of(w), w.boxes(), 0.5, 66.17, 0.5, new double[]{0, -1.5 * (1 + PearlSim.SPREAD), 0});
                                    double lowest = 1e9;
                                    boolean hit = false;
                                    for (int t = 0; t < 300 && !(hit = q.tick()); t++) lowest = Math.min(lowest, q.y);
                                    if (!hit && lowest - w.waterLow() >= ThrowPlanner.MIN_FLOOR + 0.1) throw new AssertionError("说太浅，其实不浅 深=" + depth + " 水面低=" + drop);
                                    shallow++;
                                } else if (!leafAtFeet) throw new AssertionError("应该能扔却没找到方案 门面=" + side + " 门高=" + up + " 深=" + depth);
                                else blocked++;
                                continue;
                            }
                            if (ThrowPlanner.flaw(w, List.of(s)) != null) throw new AssertionError("开始前会拦下来，其实却敢扔");
                            // 站位再加上 ±0.03 的误差，角度按实际站位重算，和真实流程一样
                            double px = s.throwX(w, plan.overhang()) + (r.nextDouble() - 0.5) * 0.06, pz = s.throwZ(w, plan.overhang()) + (r.nextDouble() - 0.5) * 0.06;
                            var aim = ThrowPlanner.aim(w, px, 65, pz, ThrowPlanner.SNEAK_EYE);
                            if (aim == null) throw new AssertionError("误差内应该仍能扔");
                            int bad = 0;
                            int n = 600;
                            for (int i = 0; i < n; i++) if (!real(w, px, 66.17, pz, aim.yaw(), aim.pitch(), r)) bad++;
                            thrown += n;
                            missed += bad;
                            worst = Math.min(worst, aim.gap());
                            if (bad > 0)
                                System.out.printf("门面=%d 门高=%d 深=%d 水面低=%d 站位=%d,%d 探出=%.2f 角度=%.1f 间隙=%.3f 离底=%.2f 失手=%d%n", side, up, depth, drop, d[0], d[1], plan.overhang(), aim.pitch(), aim.gap(), aim.floor(), bad);
                        }
        System.out.printf("场景 %d 个，门扇挡着站不下的 %d 个，水柱太浅不敢扔的 %d 个，照抄的物理里真扔 %d 次，失手 %d 次，最小间隙 %.3f，单次规划最慢 %.0f 毫秒%n", cases, blocked, shallow, thrown, missed, worst, slow);
        if (missed > 0) throw new AssertionError("有失手");
    }
}
