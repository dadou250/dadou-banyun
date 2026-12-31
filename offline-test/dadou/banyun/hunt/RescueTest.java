package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;

/** 飞行自救的离线测试：一个假的地狱、一个会用各种办法卡住的假 navigator，随便编几千个故事，看救得对不对。 */
public final class RescueTest {
    private static int bad, all;
    private static final TreeMap<String, Integer> ends = new TreeMap<>();

    private static void check(boolean ok, String what, World w) {
        all++;
        if (ok) return;
        if (++bad <= 4) {
            System.out.println("  不对：" + what + "（种子 " + w.seed + "）");
            for (String s : w.said.subList(Math.max(0, w.said.size() - 45), w.said.size())) System.out.println("      " + s);
        }
    }

    /** 卡的办法。 */
    enum How {
        /** 说在算路线，关掉再开就好。 */
        ROUTE,
        /** 关掉再开没用，要走开。 */
        TIGHT,
        /** 站着不动，也不说为什么。 */
        SILENT,
        /** 旁边有打不到的怪，别的功能一直暂停它。 */
        MOB,
        /** 没烟花了。 */
        DRY,
        /** 停在岩浆上面的空中。 */
        LAVA,
        /** 没停下，一直在打转。 */
        SPIN,
        /** 在空中贴着顶，头卡在方块里，一秒掉一点血。 */
        CEIL,
        /** 顶着天花板停在半空，不掉血，也不说为什么。 */
        HANG,
        /** 停在半空的时候不掉血；关掉再开，它就一直往墙上撞，一秒掉三点。只能先落地。 */
        BANG,
        /** 在天花板下面的小缝里上下左右弹，一直在动，就是出不去。偶尔蹭一下地，有时候还撞得掉血。照 2b2t 上真的那次学的。 */
        BOUNCE,
        /** 飞进了死胡同：它自己把目的地换成旁边，过几秒说到了，关掉自己。 */
        DEAD_END,
        /** 它自己不飞了，直接关掉。 */
        QUIT
    }

    /** 假的世界。人在平面上，走路一秒 4.3 格，飞一秒 30 格。 */
    static class World implements Rescue.Hands {
        final long seed;
        final Random g;
        final List<String> said = new ArrayList<>();
        long now = 1_000_000;
        double x, y = 70, z;
        final int tx, tz;
        boolean on, held, dead, gone, user;
        How how;
        /** 这次卡住还要关开几次才好；在这一圈里面都飞不走。 */
        int need;
        double sx, sz, tight;
        boolean air, walking;
        Launch.Spot to;
        long scanning = -1, landing = -1;
        double[] mob;
        boolean mobHolds, routing;
        double okay;
        int offs, ons, rings, frees, walks, scans, stalls;
        int lavaOffs;
        long offAt = -1;
        boolean explorer;
        int lost;
        boolean there;
        /** 快到目的地的时候才卡住。 */
        final boolean brink;
        double turn, hp = 20, gold;
        /** 上一次挨打；这次卡住是什么时候开始的。 */
        long hurtAt = -10_000, froze;
        /** 金苹果的黄血到什么时候为止。 */
        long apple = -1;
        /** 开着箱子补给，到什么时候为止。 */
        long restock = -1, filled;
        /** 刚连回来，到这时候为止看到的位置是假的。 */
        long blur;
        /** 它自己换了目的地；它自己停的；什么时候停。 */
        boolean swapped, quit;
        long quitAt = -1, quitNow = -1;
        /** 往墙上撞的那几次，血最少的时候剩多少；这次卡住以前一共关过几次。 */
        double low = 20;
        int before;
        /** 弹来弹去的时候，三个方向各弹多远、弹到哪了；撞不撞得疼。 */
        double bx, by, bz, sway, sore = 20;
        boolean rough;
        long back = -1;

        World(long seed) {
            this.seed = seed;
            g = new Random(seed);
            tx = g.nextInt(2) == 0 ? 40_000 : -40_000;
            tz = g.nextInt(2) == 0 ? 40_000 : -40_000;
            okay = 0.35 + g.nextDouble() * 0.65; // 走到的地方有几成真的飞得走
            explorer = g.nextInt(4) == 0;
            brink = g.nextInt(6) == 0;
        }

        void say(String s) {
            said.add((now - 1_000_000) / 1000 + "s " + s);
        }

        boolean paused() {
            return held || mobHolds;
        }

        boolean filling() {
            return on && now < restock;
        }

        boolean frozen() {
            return how != null && Math.hypot(x - sx, z - sz) < tight;
        }

        void freeze(How h) {
            how = h;
            sx = x;
            sz = z;
            froze = now;
            stalls++;
            need = h == How.ROUTE ? 1 : h == How.LAVA ? 1 + g.nextInt(3) : h == How.SILENT || h == How.SPIN ? 1 + g.nextInt(2) : h == How.CEIL ? new int[]{1, 1, 2, 99}[g.nextInt(4)] : h == How.HANG ? new int[]{1, 1, 1, 2, 3, 99}[g.nextInt(6)] : h == How.QUIT && g.nextBoolean() ? 1 : 99;
            if (h == How.BOUNCE) {
                need = new int[]{1, 1, 1, 2, 99}[g.nextInt(5)];
                bx = 1 + g.nextDouble() * 6.5;
                by = g.nextDouble() * 5;
                bz = 1 + g.nextDouble() * 6.5;
                sway = g.nextDouble() * 6;
                rough = g.nextInt(3) == 0;
            }
            tight = h == How.BOUNCE ? 14 : h == How.TIGHT || h == How.DEAD_END || h == How.QUIT || h == How.SILENT && need > 1 ? 10 + g.nextInt(30) : h == How.SPIN ? 34 : 6;
            air = h == How.LAVA || h == How.CEIL || h == How.HANG || h == How.BANG || h == How.BOUNCE || h == How.ROUTE && g.nextBoolean();
            before = offs;
            if (h == How.BANG) hp = 20;
            routing = h == How.ROUTE || h == How.LAVA || h == How.CEIL || h == How.TIGHT && g.nextBoolean();
            mob = h == How.MOB ? new double[]{x + 2, z + 1} : null;
            say("世界：卡住 " + h + (air ? "，在空中" : "") + "，要关开 " + need + " 次，圈 " + tight);
        }

        /** 过 200 毫秒。 */
        void step() {
            now += 200;
            if (gone) return; // 掉线了，这个世界就停在那儿
            // 时不时吃一个金苹果，多十六点黄血，两分钟以后自己没掉
            if (gold == 0 && g.nextInt(1500) == 0) {
                gold = 16;
                apple = now + 120_000;
            } else if (now > apple) gold = 0;
            if (how == How.CEIL && on && air && frozen()) {
                double d = Math.min(gold, 0.19);
                gold -= d;
                hp -= 0.19 - d;
                hurtAt = now;
            } else if (how == How.BANG && on && air && frozen() && offs > before && !paused()) {
                double d = Math.min(gold, 0.6);
                gold -= d;
                hp -= 0.6 - d;
                hurtAt = now;
                low = Math.min(low, hp);
            } else hp = Math.min(20, hp + 0.05);
            if (hp <= 0 && !dead) {
                dead = true;
                say("世界：头卡在方块里，闷死了");
            }
            // 死胡同里：换掉目的地，过几秒关掉自己。直接不飞的：过几秒关掉自己
            if ((how == How.DEAD_END || how == How.QUIT) && on && !paused() && frozen()) {
                if (quitAt < 0) {
                    quitAt = now + 1000 + g.nextInt(6000);
                    swapped = how == How.DEAD_END;
                    if (swapped) say("世界：它把目的地换成了旁边");
                } else if (now > quitAt) {
                    on = false;
                    air = false;
                    quit = true;
                    quitAt = -1;
                    say("世界：它自己关了");
                    quitNow = now;
                }
            } else quitAt = -1;
            if (!frozen()) swapped = false;
            mobHolds = mob != null && Math.hypot(x - mob[0], z - mob[1]) < 5;
            if (!on && air && how == How.LAVA) { // 关着、下面是岩浆：掉下去
                if (offAt >= 0 && now - offAt > 400) {
                    dead = true;
                    say("世界：掉进岩浆死了");
                }
            } else if (!on && air) air = false;
            if (walking) {
                double d = Math.hypot(to.x() + 0.5 - x, to.z() + 0.5 - z);
                if (d < 0.9) walking = false;
                else {
                    x += (to.x() + 0.5 - x) / d * 0.86;
                    z += (to.z() + 0.5 - z) / d * 0.86;
                }
                if (lost > 0 && --lost == 0) walking = false; // 寻路半路停了
            }
            if (on && !paused() && !filling() && how != How.DRY && !frozen()) {
                if (how != null) how = null;
                double d = Math.hypot(tx - x, tz - z);
                if (d < 20) { // 到了，它自己会关
                    quit = true;
                    on = false;
                    air = false;
                    there = true;
                    return;
                }
                x += (tx - x) / d * 6;
                z += (tz - z) / d * 6;
                air = true;
            }
            y = 70;
            if (how == How.BOUNCE && on && !paused() && !filling() && frozen()) {
                sway += 0.2;
                x = sx + bx * Math.sin(sway * 1.1);
                z = sz + bz * Math.sin(sway * 0.7 + 1);
                y = 70 + by * Math.abs(Math.sin(sway * 2));
                air = true;
                if (rough && g.nextInt(12) == 0) {
                    double d = Math.min(gold, 1.6);
                    gold -= d;
                    hp -= 1.6 - d;
                    hurtAt = now;
                    sore = Math.min(sore, hp);
                }
            }
            if (how == How.SPIN && on && !paused() && frozen()) { // 绕着圈飞
                turn += 0.25;
                x = sx + 18 * Math.cos(turn);
                z = sz + 18 * Math.sin(turn);
                air = true;
            }
            // 别的功能替你把它打开
            if (explorer && !on && !user && !there && !gone && g.nextInt(60) == 0) {
                on = true;
                quit = swapped = false;
                quitAt = -1;
                if (how != null && !paused() && --need <= 0) how = null; // 它也是重新开了一趟
                say("世界：探索功能把 navigator 打开了");
            }
        }

        @Override
        public Rescue.Look look() {
            if (gone) return null;
            if (now < blur) return new Rescue.Look(on, false, List.of(), false, "", false, tx, tz, false, false, 0.5, 64, 0.5, 6, 20, 0, false, false, false, false, false); // 刚连上，位置还是假的
            // 弹来弹去的时候偶尔蹭到地，偶尔旁边少一个区块，一眨眼就好
            boolean fly = on && air && !paused() && !filling() && !(how == How.BOUNCE && g.nextInt(40) == 0), touch = how == How.BOUNCE && g.nextInt(9) == 0;
            return new Rescue.Look(on, paused(), mobHolds ? List.of("KillAura") : List.of(), on && routing && frozen(), how == How.DRY && !filling() ? "没有烟花了" : "", filling(), tx, tz, on && swapped, !on && quit, x, y, z, air ? how == How.LAVA ? -1 : 6 : 0, (float) (hp + gold), (float) gold, now - hurtAt < 600, fly, fly && !touch, false, dead);
        }

        @Override
        public void off() {
            say("关");
            check(!filling() || restock - now > 100_000_000 || now - filled > 295_000, "补给到一半把它关了，盒子丢在地上", this);
            if (on && air && how == How.LAVA) offAt = now;
            if (on) quit = false; // 被人关的，不是自己停的
            on = false;
            swapped = false;
            quitAt = -1;
            offs++;
        }

        @Override
        public void on(int x, int z) {
            say("开");
            check(x == tx && z == tz, "开起来的时候目的地变了", this);
            check(!user, "你自己关掉的，它又给打开了", this);
            check(!gone, "人都不在了还去开 navigator", this);
            if (!on && how != null && !paused()) {
                need--;
                if (need <= 0) how = null;
                // 从宽敞的地方起飞也不一定行
            }
            on = true;
            quit = swapped = false;
            quitAt = -1;
            offAt = -1;
            ons++;
        }

        @Override
        public void hold() {
            held = true;
        }

        @Override
        public void release() {
            held = false;
        }

        @Override
        public List<String> free() {
            frees++;
            say("放开");
            if (mobHolds) return List.of("KillAura");
            return List.of();
        }

        @Override
        public void scan(int a, int b, List<int[]> no) {
            check(!on || held, "找地方的时候 navigator 还能自己动", this);
            scans++;
            scanning = now + 400 + g.nextInt(1500);
            avoid = no;
        }

        List<int[]> avoid;

        @Override
        public Rescue.Found found() {
            if (scanning < 0 || now < scanning) return null;
            scanning = -1;
            List<Launch.Spot> l = new ArrayList<>();
            int n = g.nextInt(10) == 0 ? 0 : 1 + g.nextInt(5);
            for (int i = 0; i < n; i++) {
                double a = g.nextDouble() * 7, d = 15 + g.nextInt(60);
                int px = (int) (x + Math.cos(a) * d), pz = (int) (z + Math.sin(a) * d);
                boolean no = false;
                for (int[] b : avoid) if (Math.hypot(b[0] - px, b[2] - pz) < b[3]) no = true;
                if (!no) l.add(new Launch.Spot(px, 70, pz, 9, 20, 2, 5, (int) d, 0, 50 - i));
            }
            boolean dig = l.isEmpty() && g.nextBoolean();
            return new Rescue.Found(l, dig ? List.of(new Launch.Spot((int) x + 12, 70, (int) z, 7, 9, 1, 0, 12, 0, 1)) : List.of(), "找到 " + l.size() + " 个");
        }

        @Override
        public void walk(Launch.Spot s, boolean dig) {
            check(!on || held, "走路的时候 navigator 还能自己动", this);
            check(!air, "人还在空中就开始走", this);
            say("走去 " + s.x() + "," + s.z());
            walks++;
            to = s;
            walking = true;
            // 有时候走一半寻路就停了，有时候根本走不动
            lost = g.nextInt(5) == 0 ? 1 + g.nextInt(40) : 0;
        }

        @Override
        public boolean walking() {
            return walking;
        }

        @Override
        public void stop() {
            walking = false;
        }

        @Override
        public String chased() {
            return mob != null && Math.hypot(x - mob[0], z - mob[1]) < 9 ? "猪灵" : "";
        }

        @Override
        public void report(String title) {
            say("==== " + title);
        }

        @Override
        public void log(String text) {
            say(text);
        }

        @Override
        public void say(String text, boolean bad) {
            say("屏幕：" + text);
        }

        @Override
        public void ring(String title, String text) {
            rings++;
            say("手机：" + title + "　" + text);
            check(!text.matches(".*-?\\d{3,}.*"), "手机上写了坐标一样的数字", this);
        }
    }

    private static final int[] lows = new int[21], sores = new int[21], hangs = new int[40], bounces = new int[40];

    /** 「从什么时候起没离开过这么大一块地方」和笨办法从头数的比；正常飞的时候绝不能说停住了。 */
    private static void den(Random g, int n) {
        for (int i = 0; i < Math.min(n, 400); i++) {
            double wide = 4 + g.nextInt(30), high = g.nextBoolean() ? Double.MAX_VALUE : 4 + g.nextInt(20);
            Den d = new Den(wide, high);
            List<double[]> all = new ArrayList<>();
            double x = 0, y = 70, z = 0, v = g.nextInt(3) == 0 ? 8 : 1.2, dx = 0, dz = 0;
            long t = 1_000_000;
            for (int k = 0; k < 500; k++) {
                t += 200;
                if (g.nextInt(15) == 0) {
                    dx = (g.nextDouble() - 0.5) * v;
                    dz = (g.nextDouble() - 0.5) * v;
                }
                x += dx;
                z += dz;
                y += (g.nextDouble() - 0.5) * v;
                all.add(new double[]{t, x, y, z});
                double x0 = x, x1 = x, y0 = y, y1 = y, z0 = z, z1 = z;
                long want = t;
                for (int q = all.size() - 1; q >= 0; q--) {
                    double[] p = all.get(q);
                    x0 = Math.min(x0, p[1]); x1 = Math.max(x1, p[1]);
                    y0 = Math.min(y0, p[2]); y1 = Math.max(y1, p[2]);
                    z0 = Math.min(z0, p[3]); z1 = Math.max(z1, p[3]);
                    if (x1 - x0 > wide || z1 - z0 > wide || y1 - y0 > high) break;
                    want = (long) p[0];
                }
                long got = d.at(x, y, z, t);
                check(got == want, "从什么时候起没离开过，数错了：" + got + " " + want, new World(1));
            }
        }
        // 待得很久：记得越来越稀，可是开头那一刻不能丢
        Den d = new Den(16, 16);
        for (long t = 0; t < 36_000_000; t += 1000) check(d.at(7 * Math.sin(t / 900.0), 70, 7 * Math.cos(t / 700.0), t) == 0, "待了很久以后，把开头忘了", new World(1));
    }

    public static void main(String[] a) {
        int n = a.length > 0 ? Integer.parseInt(a[0]) : 3000;
        long seed = a.length > 1 ? Long.parseLong(a[1]) : 1;
        long t = System.nanoTime();
        for (int i = 0; i < n; i++) story(seed + i);
        for (int i = 0; i < n / 10 + 1; i++) hands(seed + 1_000_000 + i);
        quiet(seed);
        den(new Random(seed), n);
        System.out.println(ends);
        System.out.println("停在半空的，过几秒动手：" + java.util.Arrays.toString(hangs));
        System.out.println("弹来弹去的，过几秒动手：" + java.util.Arrays.toString(bounces));
        System.out.println("往墙上撞的，血最少剩多少：" + java.util.Arrays.toString(lows));
        System.out.println("弹来弹去的，血最少剩多少：" + java.util.Arrays.toString(sores));
        System.out.printf("%s，%d 个故事，查了 %d 处，%.1f 秒%n", bad == 0 ? "全部通过" : "有 " + bad + " 处不对", n + n / 10 + 1, all, (System.nanoTime() - t) / 1e9);
        System.exit(bad == 0 ? 0 : 1);
    }

    /** 飞着飞着卡住，看它救不救得回来。 */
    private static void story(long seed) {
        World w = new World(seed);
        Random g = w.g;
        Rescue r = new Rescue(w);
        w.on = true;
        int left = 1 + g.nextInt(3); // 一路上卡几次
        long next = w.now + 5000 + g.nextInt(20_000), end = w.now + 3_600_000;
        boolean wild = g.nextInt(4) == 0; // 中途出别的事
        long event = wild ? w.now + g.nextInt(600_000) : Long.MAX_VALUE;
        int kind = g.nextInt(4);
        String over = "";
        double mx = 0;
        int stuck = 0;
        long dry = -1;
        int opened = 0;
        boolean nearly = false;
        int rang = 0;
        long reborn = -1;
        long came = -1;
        while (w.now < end) {
            w.step();
            if (!w.gone && w.how == null && w.on && !w.paused() && !w.filling() && w.now > next && left > 0) {
                left--;
                stuck++;
                How h = How.values()[g.nextInt(How.values().length)];
                w.freeze(h);
                if (h == How.DRY) dry = r.working() ? w.now - 400_000 : w.now; // 正在救的时候才没了烟花的话，不查
                next = w.now + 5000 + g.nextInt(400_000);
            }
            double far = Math.hypot(w.x - w.tx, w.z - w.tz);
            if (w.brink && w.how == null && !w.filling() && w.on && !w.paused() && far < 44 && far > 21 && !nearly && w.now < end - 400_000) {
                nearly = true;
                rang = w.rings;
                stuck++;
                w.freeze(g.nextBoolean() ? How.TIGHT : How.ROUTE);
                if (w.how == How.TIGHT) w.tight = 5;
            }
            // 走到新地方以后，这里飞不飞得走
            if (w.how != null && w.how != How.DRY && !w.frozen() && w.walks > 0 && w.on && !w.paused() && g.nextDouble() > w.okay) {
                w.sx = w.x;
                w.sz = w.z;
                w.tight = 10;
                w.say("世界：这里也飞不走");
            }
            opened = w.on ? opened + 1 : 0;
            if (w.how == null && w.on && !w.paused() && !w.gone && !w.filling() && w.now > w.restock + 60_000 && g.nextInt(3000) == 0) {
                w.filled = w.now;
                w.restock = w.now + 5000 + g.nextInt(200_000);
                w.say("世界：停下来开箱子补给 " + (w.restock - w.now) / 1000 + " 秒");
            }
            // 它自己停了和掉线正好在同一刻的不演：那一刻谁也来不及看见。晚一刻再掉
            boolean blink = kind == 2 && !w.on && w.quit && w.quitNow == w.now;
            if (w.now > event && !blink && (kind != 0 || opened > 10)) {
                event = Long.MAX_VALUE;
                switch (kind) {
                    case 0 -> {
                        w.say("世界：你自己关掉了 navigator");
                        w.user = true;
                        w.on = false;
                        w.quit = false;
                        w.air = false;
                        w.explorer = false;
                    }
                    case 1 -> {
                        w.say("世界：人死了");
                        w.dead = true;
                        w.on = false;
                        w.quit = true;
                        w.air = w.walking = w.explorer = false;
                        reborn = w.now + 8000;
                    }
                    case 2 -> {
                        w.say("世界：掉线");
                        w.gone = true;
                        w.walking = false;
                        if (g.nextInt(3) > 0) w.back = w.now + 2000 + g.nextInt(300_000);
                    }
                    default -> {
                        w.say("世界：你关掉了自救");
                        r.drop("你关掉了自救", true);
                        over = "关掉自救";
                    }
                }
                if (kind < 3 && w.back < 0) over = kind == 0 ? "自己关掉" : kind == 1 ? "死了" : "掉线";
                mx = w.x;
            }
            if (reborn > 0 && w.now > reborn) { // 在很远的地方活过来，身上什么都没有：不能替他又飞起来
                reborn = -1;
                w.dead = false;
                w.user = true;
                w.how = null;
                w.x += 5000;
                w.say("世界：在别的地方复活了");
            }
            if (w.gone && w.back > 0 && w.now > w.back) {
                w.gone = false;
                w.back = -1;
                w.say("世界：又连上了，navigator " + (w.on ? "还开着" : "是关着的"));
                came = dry = w.now;
                w.blur = w.now + g.nextInt(2500);
            }
            if (over.equals("关掉自救") || w.there) break;
            if (w.gone) r.away("掉线了");
            r.tick(2, w.now);
            if (came > 0 && w.now - came > 4000 && w.now - came < 4400) check(w.on || w.there || r.working() || !over.isEmpty(), "连回来以后没有把 navigator 开回去", w);
            // 不该有的样子
            boolean mine = r.step() == Rescue.Step.SCAN || r.step() == Rescue.Step.WALK || r.step() == Rescue.Step.LAND || r.step() == Rescue.Step.READY;
            if (!mine) check(!w.held, "没在走路却还按着 navigator 不放，" + r.step(), w);
            if (!mine) check(!w.walking, "没在自救却还在走路，" + r.step(), w);
            if (over.isEmpty() && !w.gone && w.how == How.DRY && w.now - dry > 185_000 && w.now - dry < 185_400) check(w.rings > 0 && w.offs == offsBefore(w), "没烟花了应该喊人，不该关开", w);
            if (w.dead && !over.equals("死了")) {
                check(false, "把人弄死了", w);
                break;
            }
            if (bad > 40) return;
            if (!over.isEmpty() && w.now > event - 1 && r.step() == Rescue.Step.WATCH && reborn < 0 && w.now % 60_000 < 200) break;
        }
        check(w.rings <= 4 * Math.max(1, stuck), "手机响太多次：" + w.rings, w);
        if (over.isEmpty()) {
            boolean fly = (w.on || w.there) && w.how == null;
            if (w.how == How.DRY) over = "缺烟花，喊了人";
            else if (w.how == How.TIGHT && nearly) {
                over = "差一点点，喊了人";
                check(w.rings - rang == 1, "卡在目的地跟前，喊了 " + (w.rings - rang) + " 次", w);
                check(w.on, "卡在目的地跟前，最后把它关着了", w);
            }
            else {
                over = fly ? w.there ? "到目的地了" : "都救回来了" : "一小时后还卡着 " + w.how;
                check(fly, "一个小时都没救回来", w);
                check(came > 0 || r.saved() >= Math.min(1, r.stuck()), "救回来了却没有记", w);
            }
        }
        hang(w);
        lows[(int) Math.max(0, Math.min(20, w.low))]++;
        sores[(int) Math.max(0, Math.min(20, w.sore))]++;
        // 刚连回来的头几秒人的位置还没对上，不能动手，那种不算
        if (came < 0) check(w.low >= 7, "关掉再开就往墙上撞，血掉到 " + w.low + " 才落地", w);
        ends.merge(over, 1, Integer::sum);
        for (String l : w.said) for (How h : How.values()) if (l.contains("世界：卡住 " + h)) ends.merge("卡过 " + h, 1, Integer::sum);
        if (System.getProperty("show") != null && w.said.stream().anyMatch(l -> l.contains("卡住 " + System.getProperty("show")))) {
            for (String l : w.said) System.out.println("      " + l);
            System.exit(0);
        }
    }

    /** 顶在半空的那几次，关开一次就好的，都要在半分钟里动手。 */
    private static void hang(World w) {
        for (int i = 0; i < w.said.size(); i++) {
            String s = w.said.get(i);
            boolean bounce = s.contains("世界：卡住 BOUNCE");
            if (!bounce && (!s.contains("世界：卡住 HANG") || !s.contains("关开 1 次"))) continue;
            int at = Integer.parseInt(s.substring(0, s.indexOf('s'))), to = -1;
            for (int k = i + 1; k < w.said.size() && to < 0; k++) if (w.said.get(k).contains("卡住了，第")) to = Integer.parseInt(w.said.get(k).substring(0, w.said.get(k).indexOf('s')));
                else if (w.said.get(k).contains("世界：") || w.said.get(k).contains("暂停") || w.said.get(k).contains("救回来了")) break; // 上一次还没救完就又卡住的，不算
            if (to >= 0) check(to - at <= (bounce ? 23 : 30), (bounce ? "弹来弹去" : "停在半空") + "，过了 " + (to - at) + " 秒才动手", w);
            if (to >= 0) (bounce ? bounces : hangs)[Math.min(39, to - at)]++;
        }
    }

    private static int offsBefore(World w) {
        // 上一次「世界：卡住 DRY」以后不该有「关」
        int i = w.said.size() - 1;
        while (i > 0 && !w.said.get(i).contains("世界：卡住 DRY")) i--;
        for (int k = i; k < w.said.size(); k++) if (w.said.get(k).endsWith("s 关")) return -1;
        return w.offs;
    }

    /** 「现在就救」、中途关掉、马上又开。 */
    private static void hands(long seed) {
        World w = new World(seed);
        Rescue r = new Rescue(w);
        w.explorer = false;
        check(!r.now(w.now), "没开 navigator 也说能救", w);
        w.on = true;
        for (int i = 0; i < 20; i++) {
            w.step();
            r.tick(2, w.now);
        }
        w.freeze(How.TIGHT);
        w.step();
        check(r.now(w.now), "卡住了按「现在就救」没反应", w);
        check(!r.now(w.now), "正在救又按了一次，不该从头来", w);
        int stop = w.g.nextInt(300);
        for (int i = 0; i < stop; i++) {
            w.step();
            r.tick(2, w.now);
        }
        r.drop("你点了", true);
        check(!w.held && !w.walking, "停下以后还按着、还在走", w);
        check(w.on, "停下以后没有把 navigator 开回来", w);
        check(r.step() == Rescue.Step.WATCH, "停下以后没回到看着", w);
    }

    /** 没卡住就什么都别做：慢慢飞、在很大的圈里绕、开着但人在走。 */
    private static void quiet(long seed) {
        World w = new World(seed + 77);
        w.explorer = false;
        Rescue r = new Rescue(w);
        w.on = true;
        w.how = How.SILENT;
        w.tight = 1e9; // 假的 navigator 自己不动，由下面来挪
        for (int i = 0; i < 18_000; i++) {
            w.now += 200;
            w.x = 80 * Math.sin(i / 1000.0);
            w.z = 80 * Math.cos(i / 1000.0);
            r.tick(2, w.now);
        }
        check(w.offs == 0 && r.stuck() == 0, "一直在动，却说卡住了", w);
        // 只在 30 格里绕：十分钟以内不管，十分钟以后要管
        w = new World(seed + 78);
        w.explorer = false;
        r = new Rescue(w);
        w.on = true;
        w.how = How.SILENT;
        w.tight = 1e9;
        for (int i = 0; i < 3300; i++) {
            w.now += 200;
            w.x = 30 * Math.sin(i / 100.0);
            w.z = 30 * Math.cos(i / 100.0);
            r.tick(2, w.now);
            if (i == 2980) check(r.stuck() == 0, "才绕了不到十分钟就说卡住了", w);
        }
        check(r.stuck() == 1, "绕了十分钟还没发现在打转", w);
        apple(seed);
    }

    private static Rescue.Look still(World w, double hp, double gold, boolean hurt, boolean hover) {
        return still(w, hp, gold, hurt, hover, 6);
    }

    private static Rescue.Look still(World w, double hp, double gold, boolean hurt, boolean hover, int fall) {
        return new Rescue.Look(true, false, List.of(), false, "", false, w.tx, w.tz, false, false, w.x, w.y, w.z, fall, (float) (hp + gold), (float) gold, hurt, hover, hover, false, false);
    }

    /** 金苹果的黄血到点没掉，不是受伤；真的挨打了要算，哪怕掉的是黄血。在半空停一小会是正常的，停久了才管。 */
    private static void apple(long seed) {
        int[] starts = {0};
        for (int k = 0; k < 6; k++) {
            World w = new World(seed + 90 + k);
            w.explorer = false;
            Rescue.Look[] eye = {null};
            Rescue r = new Rescue(new World(seed + 90 + k) {
                @Override
                public Rescue.Look look() {
                    return eye[0];
                }
            });
            long t = 1_000_000;
            for (int i = 0; i < 100; i++) { // 先飞一会
                w.x += 6;
                eye[0] = still(w, 20, 16, false, true);
                r.tick(2, t += 200);
            }
            check(r.stuck() == 0, "正常飞着却说卡住了", w);
            if (k == 0) for (int i = 0; i < 35; i++) { // 停 7 秒，第 4 秒黄血到点
                eye[0] = still(w, 20, i < 20 ? 16 : 0, false, true);
                r.tick(2, t += 200);
            }
            if (k == 0) check(r.stuck() == 0, "黄血到点没掉，当成受伤了", w);
            if (k == 1) for (int i = 0; i < 35; i++) { // 停 7 秒，一直在挨打，掉的全是黄血
                eye[0] = still(w, 20, Math.max(0, 16 - (i / 3 + 1) * 1.3), true, true);
                r.tick(2, t += 200);
            }
            if (k == 1) check(r.stuck() == 1, "一直在挨打，掉的是黄血就没发现", w);
            if (k == 2) for (int i = 0; i < 35; i++) { // 停 7 秒，又走了
                eye[0] = still(w, 20, 0, false, true);
                r.tick(2, t += 200);
            }
            if (k == 2) check(r.stuck() == 0, "在半空才停 7 秒就动手了", w);
            if (k == 3) for (int i = 0; i < 300; i++) { // 地形还没到，停一分钟也不管
                eye[0] = still(w, 20, 0, false, false);
                r.tick(2, t += 200);
            }
            if (k == 3) check(r.stuck() == 0, "在等地形加载，却当成卡住了", w);
            if (k == 4) for (int i = 0; i < 25; i++) { // 吃饱了：半秒掉 0.7，马上又长回来，血看着一直是满的
                eye[0] = still(w, i % 5 == 0 ? 19.3 : i % 5 < 3 ? 19.7 : 20, 0, i % 5 < 3, true);
                r.tick(2, t += 200);
            }
            if (k == 4) check(r.stuck() == 1, "一边掉血一边长血，五秒了还没发现", w);
            if (k == 5) for (int i = 0; i < 200; i++) { // 站在地上饿着，四秒掉一点：关掉再开没有用
                eye[0] = still(w, 20 - i / 20 * 0.9, 16, i % 20 < 3, false);
                r.tick(2, t += 200);
            }
            if (k == 5) check(r.stuck() == 0, "只是饿着，却去重开 navigator", w);
            starts[0] += r.stuck();
        }
        check(starts[0] == 2, "应该动手两次，动了 " + starts[0] + " 次", new World(seed));
        // 血少、下面是岩浆：停在半空等血回来，最多半分钟。血够、或者能落地，8 秒就动手
        double[][] t = {{6, -1, 30}, {20, -1, 8}, {6, 6, 8}, {20, 6, 8}};
        for (double[] v : t) {
            World w = new World(seed + 99);
            w.explorer = false;
            Rescue.Look[] eye = {null};
            Rescue r = new Rescue(new World(seed + 99) {
                @Override
                public Rescue.Look look() {
                    return eye[0];
                }
            });
            long now = 1_000_000;
            for (int i = 0; i < 100; i++) {
                w.x += 9;
                eye[0] = still(w, v[0], 0, false, true, (int) v[1]);
                r.tick(2, now += 200);
            }
            long from = now;
            while (r.stuck() == 0 && now - from < 60_000) r.tick(2, now += 200);
            check(Math.abs((now - from) / 1000.0 - v[2]) < 1.5, "血 " + v[0] + "、往下 " + v[1] + " 的时候，停了 " + (now - from) / 1000 + " 秒才动手", w);
        }
        // 重新开了以后还在掉血：能落地的，一秒多就关掉落地；下面是岩浆的，多给它一点时间飞出去
        for (int fall : new int[]{6, -1}) {
            World w = new World(seed + 100);
            w.explorer = false;
            Rescue.Look[] eye = {null};
            int[] n = {0, 0};
            Rescue r = new Rescue(new World(seed + 100) {
                @Override
                public Rescue.Look look() {
                    return eye[0];
                }

                @Override
                public void off() {
                    n[0]++;
                }

                @Override
                public void on(int x, int z) {
                    n[1]++;
                }
            });
            long now = 1_000_000;
            for (int i = 0; i < 100; i++) {
                w.x += 9;
                eye[0] = still(w, 20, 0, false, true, fall);
                r.tick(2, now += 200);
            }
            while (n[1] == 0) r.tick(2, now += 200);
            long from = now;
            int off = n[0], on = n[1];
            for (double hp = 10; n[0] == off && hp > 0; hp -= 0.3) {
                eye[0] = still(w, hp, 0, true, true, fall);
                r.tick(2, now += 200);
            }
            double took = (now - from) / 1000.0;
            if (fall < 0) check(took >= 2.4 && took < 4 && n[1] == on + 1, "下面是岩浆，" + took + " 秒就又关开了一次，开了 " + (n[1] - on) + " 次", w);
            else check(took >= 0.9 && took < 2 && n[1] == on, "能落地，过了 " + took + " 秒才关，又开了 " + (n[1] - on) + " 次", w);
        }
    }
}
