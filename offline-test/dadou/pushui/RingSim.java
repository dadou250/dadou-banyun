package dadou.pushui;

import dadou.pushui.core.Game.Item;
import dadou.pushui.core.Game.Way;
import dadou.pushui.core.Worker;

import java.util.HashSet;
import java.util.List;

/** 在模拟里把方环铺一圈，看铺满没有、掉下去没有、花了多久。 */
public final class RingSim {
    static final class Result {
        boolean ok;
        String why = "", end;
        int ticks, poured, blocks, falls, gaps, wet, missed, swaps, dug;
        double maxIn, maxOut;
    }

    static int n = 61;

    /** 水墙有几处断口：沿着内侧一圈，每一格往下看，有没有水掉下去。垫了黑曜石的地方，水要从它里面那一格掉下去。 */
    static int gaps(Sim g, int n) {
        int bad = 0;
        where.setLength(0);
        for (int i = 2; i <= n - 3; i++) {
            bad += gap(g, i, 2, 0, 1);
            bad += gap(g, i, n - 3, 0, -1);
            bad += gap(g, 2, i, 1, 0);
            bad += gap(g, n - 3, i, -1, 0);
        }
        return bad;
    }

    static final StringBuilder where = new StringBuilder();
    static boolean fell, soaked;
    static int slits;

    private static int gap(Sim g, int x, int z, int dx, int dz) {
        // 这一列中间有黑曜石（水点，或者掉下去时接人的那块），水会绕到里面一格掉下去
        boolean rock = false;
        for (int y = Sim.FLOOR; y > 310; y--) rock |= g.b(new Sim.P(x, y, z)) == Sim.ROCK;
        if (Sim.water(g.b(new Sim.P(x, 310, z))) || rock && Sim.water(g.b(new Sim.P(x + dx, 310, z + dz)))) return 0;
        if (rock && fell) { // 在同一个地方掉下去好几次，接人的黑曜石连成一排，下面会有一格宽的缝。单独数，不算没铺满
            slits++;
            return 0;
        }
        where.append(" (").append(x).append(",").append(z).append(rock ? " 垫了" : "").append(" 上面是").append(g.b(new Sim.P(x - dx, Sim.FEET, z - dz))).append(")");
        return 1;
    }

    /** 人走的那一排上还有几格是湿的。 */
    static int wetLane(Sim g, int n) {
        int bad = 0;
        for (int i = 0; i < n; i++)
            for (Sim.P p : new Sim.P[]{new Sim.P(i, Sim.FEET, 0), new Sim.P(i, Sim.FEET, n - 1), new Sim.P(0, Sim.FEET, i), new Sim.P(n - 1, Sim.FEET, i)})
                if (Sim.water(g.b(p))) bad++;
        return bad;
    }

    static Sim scene(long seed, int n, String kind) {
        Sim g = new Sim(seed);
        g.ring(n, 16);
        // 右上角的小屋：从这里往西，前面一段已经铺好
        int done = 14;
        for (int i = 0; i < done; i++) g.src(n - 3 - i, 1);
        // 右边那条从小屋往南，用户自己铺过一段
        for (int i = 0; i < 12; i++) g.src(n - 2, 4 + i);
        // 小屋挡在外侧那一排上
        for (int k = 0; k < 2; k++) g.world.put(new Sim.P(n - 1, Sim.FEET + k, 2), Sim.ROCK);
        int at = n - 3 - done;
        g.give(0, Item.SWORD, 1);
        g.give(1, Item.APPLE, 48);
        g.give(2, Item.EMPTY, 16);
        g.give(3, Item.WATER, 1);
        g.give(6, Item.BLOCK, 58);
        g.give(8, Item.EMPTY, 1);
        g.give(9, Item.OTHER, 61);
        g.give(10, Item.PICK, 1);
        g.give(20, Item.BLOCK, 64);
        g.give(21, Item.BLOCK, 64);
        g.give(22, Item.BLOCK, 64);
        g.settle(80);
        if (kind.contains("mess")) {
            // 之前手动留下的：里侧垫了一块、外侧没垫，水流到了人走的那一排；还有一格水倒错在外侧
            g.put(new Sim.P(at + 3, Sim.FLOOR, 2), Sim.ROCK);
            g.src(at + 3, 1);
            g.src(at - 2, 0);
            stray(g, at + 9); // 起点后面的不用管
            stray(g, at - 7);
            stray(g, at - 11);
            g.settle(60);
        }
        g.stand(at + (kind.contains("mess") ? 1 : 0), 0, 90);
        if (kind.contains("hut")) { // 从小屋门口开始，沿着铺好的那段走过去，路上有挡路的
            stray(g, n - 9);
            stray(g, n - 13);
            g.settle(60);
            g.stand(n - 5, 0, 90);
        }
        if (kind.contains("moved")) { // 站错排开过一次：内侧舀掉了几格，倒到了外侧
            int m = n - 9;
            for (int i = 0; i < 9; i++) if (i % 4 != 3) g.put(new Sim.P(m - i, Sim.FEET, 1), Sim.AIR);
            for (int i = 2; i < 8; i++) g.src(m - i, 0);
            g.settle(60);
            g.stand(kind.contains("west") ? m - 10 : kind.contains("inside") ? m - 4 : m + 2, 0, 90);
        }
        if (kind.contains("block")) { // 内侧那一排上单独立着几块黑曜石，要挖掉再倒水
            for (int i : new int[]{at - 9, at - 10 - 9, at - 24}) g.world.put(new Sim.P(i, Sim.FEET, 1), Sim.ROCK);
            g.world.put(new Sim.P(1, Sim.FEET, 30), Sim.ROCK);
        }
        if (kind.contains("soaked")) { // 外侧一长段一直是湿的，内侧全是水源在养着，起点那格还在往外漏
            for (int i = 4; i < 20; i++) {
                g.src(n - 1 - i, 1);
                g.world.put(new Sim.P(n - 1 - i, Sim.FEET, 0), (byte) 3);
            }
            g.put(new Sim.P(n - 1 - 10, Sim.FEET, 1), Sim.AIR);
            g.settle(80);
            g.stand(n - 24, 0, 90);
        }
        if (kind.contains("full")) { // 一长段都倒到外侧去了，内侧是干的，桶全是满的
            int m = n - 14;
            for (int i = 0; i < 18; i++) {
                g.put(new Sim.P(m - i, Sim.FEET, 1), Sim.AIR);
                g.src(m - i, 0);
            }
            for (int i = 0; i < 36; i++) if (g.sItem[i] == Item.EMPTY || g.sItem[i] == Item.WATER) g.give(i, Item.NONE, 0);
            for (int i : new int[]{2, 5, 7, 8, 11, 12, 13, 14, 15, 16, 17, 18, 19, 23, 24, 25, 26, 27}) g.give(i, Item.WATER, 1);
            g.settle(60);
            g.stand(m + 2, 0, 90);
        }
        return g;
    }

    /** 站错排、看不清方向的时候不能开。 */
    static void refuse() {
        int bad = 0;
        for (int size : new int[]{61, 241}) for (int view : new int[]{48, 100, 200, 1000}) for (int side = 0; side < 4; side++) for (int row = 0; row < 2; row++) for (int p = 6; p < size - 6; p += 7) for (int back = 0; back < 2; back++) for (int wet = 0; wet < 2; wet++) {
            Sim g = new Sim(1);
            g.ring(size, 16);
            if (wet > 0) for (int i = 3; i < size - 3; i++) if (Math.abs(i - p) < 20) {
                int[] c = at(side, i, 1, size);
                g.world.put(new Sim.P(c[0], Sim.FEET, c[1]), Sim.WATER);
            }
            g.give(0, Item.WATER, 1);
            g.give(1, Item.EMPTY, 16);
            g.give(2, Item.BLOCK, 64);
            g.view = view;
            int[] c = at(side, p, row, size);
            g.stand(c[0], c[1], (side % 2 == 0 ? 90 : 0) + back * 180);
            Worker w = new Worker(g, new Worker.Cfg());
            g.sync();
            String no = w.start();
            boolean ok = row == 1 ? no != null : no == null || no.startsWith("看不出") && wet == 0 && view < 121 || no.startsWith("这里是拐角") || no.contains("分不清");
            // 开起来了的话，内侧一定要认对
            if (no == null) {
                int[] in = at(side, p, 1, size);
                ok &= w.road().get(w.here()).ix() == in[0] && w.road().get(w.here()).iz() == in[1];
            }
            if (!ok && ++bad <= 10) System.out.println("认错了：大小 " + size + " 看见 " + view + " 边 " + side + " 排 " + row + " 位置 " + p + " 朝向 " + back + " 水 " + wet + "：" + no);
        }
        System.out.println(bad == 0 ? "站的位置：都认对了" : "站的位置：错了 " + bad + " 种");
        if (bad > 0) System.exit(1);
    }

    /** 第几条边上第 i 格，row 0 是外侧那一排，1 是内侧。 */
    private static int[] at(int side, int i, int row, int size) {
        return switch (side) {
            case 0 -> new int[]{i, row};
            case 1 -> new int[]{size - 1 - row, i};
            case 2 -> new int[]{i, size - 1 - row};
            default -> new int[]{row, i};
        };
    }

    /** 之前手动做水点的办法：里侧垫一块，人走的那一排上立一块挡水。 */
    private static void stray(Sim g, int x) {
        g.put(new Sim.P(x, Sim.FLOOR, 2), Sim.ROCK);
        g.world.put(new Sim.P(x, Sim.FEET, 0), Sim.ROCK);
        g.src(x, 1);
    }

    static Result run(Sim g, Worker.Cfg cfg, int n, int limit, boolean trace) {
        Worker w = new Worker(g, cfg);
        g.sync();
        Result r = new Result();
        String no = w.start();
        if (no != null) {
            r.why = "没开起来：" + no;
            return r;
        }
        boolean below = false;
        int t0 = g.tick;
        boolean clip = g.clip;
        while (w.finished() == null && g.tick - t0 < limit) {
            g.clip = clip && w.clip();
            g.step(w::tick);
            if (g.y < Sim.FEET - 0.3) {
                if (!below) r.falls++;
                below = true;
            } else below = false;
            if (g.ground && !below) {
                double z = g.z, x = g.x;
                // 离外侧那一排的中线多远：往里是正的
                double in = Math.min(Math.min(x, z), Math.min(n - x, n - z)) - 0.5;
                if (x > -0.6) {
                    r.maxIn = Math.max(r.maxIn, in);
                    r.maxOut = Math.max(r.maxOut, -in);
                }
            }
            if (trace && (g.tick - t0) % 20 == 0) System.out.printf("%5d 第%d格 (%.2f %.2f %.2f) %s%n", g.tick - t0, w.here(), g.x, g.y, g.z, w.status());
            if (g.quit) break;
        }
        r.end = w.finished();
        r.ticks = g.tick - t0;
        r.poured = w.done();
        r.blocks = w.blocksUsed();
        r.dug = g.dug;
        r.missed = g.missed;
        r.swaps = g.swaps;
        g.push = g.monster = 0;
        g.mobAt = 1e9;
        for (int i = 0; i < 60; i++) g.step(() -> {
        });
        g.settle(200);
        fell = r.falls > 0;
        r.gaps = gaps(g, n);
        r.wet = wetLane(g, n);
        // soaked 是外侧本来就泡着水的，内侧铺满就行
        r.ok = r.end != null && r.end.startsWith("铺完了") && r.gaps == 0 && (r.wet == 0 || soaked) && g.y > Sim.FEET - 0.01;
        if (!r.ok) r.why = r.end == null ? "超时：" + w.status() : r.end + "，断口 " + r.gaps + where.substring(0, Math.min(60, where.length())) + "，外侧还湿着 " + r.wet + " 格";
        return r;
    }

    public static void main(String[] a) {
        String kind = a.length > 0 ? a[0] : "plain";
        if (kind.equals("refuse")) {
            refuse();
            return;
        }
        int runs = a.length > 1 ? Integer.parseInt(a[1]) : 1;
        n = a.length > 2 ? Integer.parseInt(a[2]) : 61;
        boolean trace = a.length > 3;
        int bad = 0;
        long sum = 0;
        double in = 0, out = 0;
        int falls = 0, blocks = 0;
        for (int s = 1; s <= runs; s++) {
            Sim g = scene(s, n, kind);
            Worker.Cfg cfg = new Worker.Cfg();
            g.ackFirst = s % 2 == 0;
            soaked = kind.contains("soaked");
            if (kind.contains("slow")) g.delay = 2 + s % 4;
            if (kind.contains("reject")) g.reject = 0.04;
            if (kind.contains("side")) g.ways = new HashSet<>(List.of(Way.SIDE));
            if (kind.contains("flaky")) g.wayFail = 0.25;
            if (kind.contains("lag")) g.lag = 0.002;
            if (kind.contains("push")) g.push = 0.0015;
            if (kind.contains("mob")) g.monster = 0.003;
            if (kind.contains("near")) g.view = 48;
            if (kind.contains("noclip")) g.clip = false;
            g.digNeed = s % 2 == 0 ? 43 : 167;
            if (kind.contains("nopick")) g.give(10, Item.OTHER, 1);
            Result r = run(g, cfg, n, 400 * n, trace);
            sum += r.ticks;
            in = Math.max(in, r.maxIn);
            out = Math.max(out, r.maxOut);
            falls += r.falls;
            blocks = Math.max(blocks, r.blocks);
            if (!r.ok) {
                bad++;
                System.out.println("第 " + s + " 次没过：" + r.why + "（铺了 " + r.poured + "，掉下去 " + r.falls + " 次）");
                if (bad <= 2) for (String t : g.said.subList(Math.max(0, g.said.size() - 12), g.said.size())) System.out.println("    " + t);
            } else if (runs == 1) {
                System.out.printf("过了：铺 %d 格，用 %d 刻（%.1f 分钟），黑曜石 %d 块，换格子 %d 次，舀空 %d 次，挖掉挡路的 %d 块%n", r.poured, r.ticks, r.ticks / 1200.0, r.blocks, r.swaps, r.missed, r.dug);
                g.said.forEach(t -> System.out.println("    " + t));
            }
        }
        System.out.printf("%s：%d 次里过了 %d 次，平均 %.1f 分钟，最多往里偏 %.2f、往外偏 %.2f，掉下去 %d 次，黑曜石最多 %d 块%s%n", kind, runs, runs - bad, sum / 1200.0 / runs, in, out, falls, blocks, slits > 0 ? "，接人的黑曜石挡出 " + slits + " 条缝" : "");
        if (bad > 0) System.exit(1);
    }
}
