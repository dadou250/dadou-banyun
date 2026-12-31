package dadou.banyun;

import dadou.banyun.core.PearlSim;
import dadou.banyun.core.PearlSim.Box;
import dadou.banyun.core.ThrowPlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 照着真实基地的截图搭的珍珠点：
 *   凸起方块在北边，牌子插在它上面；盖子贴在它南面；水里还有一块触发门，竖着贴在北边；
 *   气泡柱只到触发门下面那一格，隔一格就是左右邻居的珍珠点，正前方可能紧挨着前一排的凸起方块。
 *
 * 用另外写的一份物理（和插件里的模拟器不是同一份代码）检查：
 *   1. 三个方向扔进去都不会蹭到任何东西，之后一直稳稳浮着
 *   2. 关触发门一定砸得到珍珠，要多久
 *   3. 盖子怎么开关都碰不到珍珠
 *   4. 插件“哪块活板门碰得到珍珠”的判断和物理结果一致
 */
public final class BaseTest {
    static final double T = 3 / 16.0;
    static final Box LID_SHUT = new Box(0, 65, 0, 1, 65 + T, 1), LID_OPEN = new Box(0, 65, 0, 1, 66, T);
    static final Box TRIGGER_OPEN = new Box(0, 64, 0, 1, 65, T), TRIGGER_SHUT = new Box(0, 64, 0, 1, 64 + T, 1), TRIGGER_TOP = new Box(0, 65 - T, 0, 1, 65, 1);

    static List<Box> walls(int depth, boolean corridor) {
        List<Box> b = new ArrayList<>();
        int low = 64 - depth;
        for (int y = low - 1; y <= 64; y++)
            for (int x = -3; x <= 3; x++)
                for (int z = -2; z <= 3; z++) {
                    if ((x == 0 || x == 2 || x == -2) && z == 0) continue; // 自己和左右邻居的水柱
                    b.add(new Box(x, y, z, x + 1, y + 1, z + 1));
                }
        b.add(new Box(0, low - 1, 0, 1, low - 0.125, 1));
        // 珍珠出不了这根柱子，只留挨着它的方块，算得快
        b.removeIf(q -> q.x1() > 1.5 || q.x2() < -0.5 || q.z1() > 1.5 || q.z2() < -0.5);
        List<Box> tall = new ArrayList<>();
        for (Box q : b) if (q.y1() == low) tall.add(new Box(q.x1(), low - 1, q.z1(), q.x2(), 65, q.z2())); // 上下叠着的并成一根
        b.removeIf(q -> q.y2() - q.y1() == 1);
        b.addAll(tall);
        for (int x = -2; x <= 2; x += 2) b.add(new Box(x, 65, -1, x + 1, 66, 0)); // 凸起方块
        if (corridor) for (int x = -2; x <= 2; x += 2) b.add(new Box(x, 65, 2, x + 1, 66, 3)); // 前一排的
        return b;
    }

    /** 一颗珍珠，用照 1.21.4 服务器抄的物理（Ref1214）走。 */
    static final class Ball {
        final Ref1214 ref;
        final double[] p = new double[3];
        double low = 99, high = -99;

        Ball(PearlSim.World w, double x, double y, double z, double yaw, double pitch, Random r) {
            ref = new Ref1214(Ref1214.of(w), List.of(), x, y, z, Ref1214.shoot(yaw, pitch, r));
        }

        /** 走一刻，撞到东西返回 true。boxes: 这一刻周围的碰撞箱（活板门开着还是关着会变）。 */
        boolean tick(List<Box> boxes) {
            ref.boxes = boxes;
            boolean hit = ref.tick();
            p[0] = ref.x;
            p[1] = ref.y;
            p[2] = ref.z;
            low = Math.min(low, p[1]);
            high = Math.max(high, p[1]);
            return hit;
        }
    }

    /** 水柱这一列：最底下灵魂沙，往上全是气泡柱，y=64 是泡着触发门的水（不冒泡），y=65 是盖子那一格。 */
    static byte[] column(int depth) {
        byte[] c = new byte[depth + 10];
        c[0] = PearlSim.OTHER;
        for (int i = 1; i <= depth; i++) c[i] = PearlSim.UP;
        c[depth + 1] = PearlSim.STILL;
        c[depth + 2] = PearlSim.OTHER;
        return c;
    }

    static List<Box> with(List<Box> w, Box... more) {
        List<Box> l = new ArrayList<>(w);
        l.addAll(List.of(more));
        return l;
    }

    public static void main(String[] a) {
        Random r = new Random(11);
        int thrown = 0, missed = 0, dead = 0, slow = 0, lidHit = 0, wrong = 0, sides = 0;
        double low = 99, high = -99, gap = 9;
        for (int depth : new int[]{7, 9, 12, 18})
            for (boolean corridor : new boolean[]{false, true}) {
                List<Box> walls = walls(depth, corridor);
                PearlSim.World w = new PearlSim.World(with(walls, LID_OPEN, TRIGGER_OPEN), 0, 0, 64 + 8 / 9.0, 64 - depth - 0.125, 64 - depth - 1, column(depth), false);
                for (int[] d : new int[][]{{0, 1}, {1, 0}, {-1, 0}}) {
                    var s = new ThrowPlanner.Side(d[0], d[1], 65);
                    var plan = ThrowPlanner.plan(w, s);
                    if (plan == null) throw new AssertionError("这一边应该能扔：" + d[0] + "," + d[1]);
                    sides++;
                    for (int i = 0; i < 1500; i++) {
                        double px = s.throwX(w, plan.overhang()) + (r.nextDouble() - 0.5) * 0.06, pz = s.throwZ(w, plan.overhang()) + (r.nextDouble() - 0.5) * 0.06;
                        // 每 100 次换一个站位重新算角度，和真实流程一样
                        var aim = i % 100 == 0 ? ThrowPlanner.aim(w, px, 65, pz, ThrowPlanner.SNEAK_EYE) : last;
                        if (i % 100 == 0) { lx = px; lz = pz; }
                        last = aim;
                        if (aim == null) throw new AssertionError("误差内应该仍能扔");
                        gap = Math.min(gap, aim.gap());
                        Ball b = new Ball(w, lx, 66.17, lz, aim.yaw(), aim.pitch(), r);
                        thrown++;
                        boolean hit = false;
                        List<Box> armed = with(walls, LID_OPEN, TRIGGER_OPEN);
                        for (int t = 0; t < 200 && !hit; t++) hit = b.tick(armed);
                        if (hit) {
                            missed++;
                            continue;
                        }
                        b.low = 99;
                        b.high = -99;
                        for (int t = 0; t < 40 + r.nextInt(30) && !hit; t++) hit = b.tick(armed); // 插件检测的那两秒
                        low = Math.min(low, b.low);
                        high = Math.max(high, b.high);
                        // 判断对不对：触发门碰得到，盖子碰不到，装反的触发门（门板在上半格）碰不到
                        if (!TRIGGER_SHUT.blocks(b.p[0], b.p[2], b.low, b.high, 0.12)) wrong++;
                        if (LID_SHUT.blocks(b.p[0], b.p[2], b.low, b.high, 0.12)) wrong++;
                        if (TRIGGER_TOP.blocks(b.p[0], b.p[2], b.low, b.high, 0.12)) wrong++;
                        // 盖子盖上，再等十秒
                        List<Box> covered = with(walls, LID_SHUT, TRIGGER_OPEN);
                        for (int t = 0; t < 200 && !hit; t++) hit = b.tick(covered);
                        if (hit) {
                            lidHit++;
                            continue;
                        }
                        // 关触发门
                        List<Box> shut = with(walls, LID_OPEN, TRIGGER_SHUT);
                        int t = 0;
                        while (t < 200 && !b.tick(shut)) t++;
                        if (t >= 200) dead++;
                        slow = Math.max(slow, t);
                    }
                }
            }
        System.out.printf("照截图搭的珍珠点：试了 %d 个站位，扔 %d 次，蹭到东西 %d 次，离边沿最近 %.2f 格%n", sides, thrown, missed, gap);
        System.out.printf("珍珠上下浮动 Y %.2f 到 %.2f（触发门那一格从 64 到 65）%n", low, high);
        System.out.printf("盖上盖子后被碰到 %d 次；关触发门没砸到 %d 次，最慢 %d 刻砸到；判断错 %d 次%n", lidHit, dead, slow, wrong);
        if (missed + lidHit + dead + wrong > 0 || slow > 30) throw new AssertionError("不合格");
        System.out.println("合格");
    }

    private static ThrowPlanner.Aim last;
    private static double lx, lz;
}
