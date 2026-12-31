package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 阶段飞行的离线测试：一个假的 navigator，会到、会半路自己停、会被你关掉、会掉线，看路线接得对不对。 */
public final class RouteTest {
    private static int bad, all;

    private static void check(boolean ok, String what, Sim s) {
        all++;
        if (ok) return;
        if (++bad <= 6) {
            System.out.println("  不对：" + what + "（" + s.tag + "）");
            for (String l : s.said.subList(Math.max(0, s.said.size() - 30), s.said.size())) System.out.println("      " + l);
        }
    }

    /** 假的世界：人、navigator、自救。一秒走一步。 */
    static final class Sim implements Route.Wheel {
        final String tag;
        final Route route = new Route(this);
        final List<String> said = new ArrayList<>(), rings = new ArrayList<>();
        final List<String> seen = new ArrayList<>();
        long now = 1_000_000;
        double x, z;
        String dim = Gate.NETHER;
        boolean here = true, alive = true, nav = true, on, quit, hauling, rescuing, waiting;
        int gx, gz;
        long gen;
        int[] close;
        int stumped;
        /** 飞得多快；这个点飞不到（一直在原地打转）；飞到离目标这么远就自己停，说到了。 */
        double speed = 30;
        final List<int[]> blocked = new ArrayList<>();
        double shy;
        /** 这一秒里叫了几次开、几次关；关了没马上开的次数。 */
        int ons, offs, dropped, quits, yields, saves, lands, aims;
        /** 能不能在半空换目标；叫了以后它换不换。 */
        boolean canAim = true, obeysAim = true;
        boolean offNow, bare, snappy = true;
        String quitWhy;

        Sim(String tag) {
            this.tag = tag;
        }

        @Override
        public void on(int px, int pz) {
            ons++;
            offNow = false;
            check(here && alive && !hauling, "这时候不该开 navigator", this);
            check(!rescuing || yields > 0, "自救正在动手，不该抢着开", this);
            on = true;
            quit = false;
            gx = px;
            gz = pz;
            gen++;
            said.add(t() + " [开] 去 " + px + ", " + pz);
            // 真的 navigator：人就在那个点上的话，不到一秒它就说到了、自己关了
            if (snappy && Math.hypot(px - x, pz - z) <= 3) {
                on = false;
                quit = true;
            }
        }

        @Override
        public boolean aim(int px, int pz) {
            check(on, "navigator 关着的时候不该叫它换目标", this);
            if (!canAim) return false;
            aims++;
            said.add(t() + " [换目标] 去 " + px + ", " + pz);
            if (obeysAim) {
                gx = px;
                gz = pz;
                gen++;
            }
            return true;
        }

        @Override
        public void off() {
            offs++;
            offNow = true;
            on = false;
            quit = false;
            said.add(t() + " [关]");
        }

        @Override
        public void say(String text, boolean b) {
            said.add(t() + (b ? " ！" : " ") + text);
        }

        @Override
        public void ring(String title, String text) {
            rings.add(title + "　" + text);
            said.add(t() + " [手机] " + title + "　" + text);
            check(!(title + text).matches(".*-?\\d{3,}\\s*[,，]\\s*-?\\d{3,}.*"), "手机上的话里有坐标：" + title + text, this);
        }

        @Override
        public void log(String text) {
            said.add(t() + " [日志] " + text);
        }

        @Override
        public void save() {
            saves++;
        }

        @Override
        public void quit(String why) {
            quits++;
            quitWhy = why;
        }

        @Override
        public void visited(String site) {
            seen.add(site);
        }

        @Override
        public void yield(String why) {
            yields++;
            rescuing = false;
            said.add(t() + " [请自救停手] " + why);
        }

        String t() {
            return String.format("%5d", (now - 1_000_000) / 1000);
        }

        Route.Look look() {
            return here ? new Route.Look(true, alive, dim, x, z, nav, on, quit, gx, gz, rescuing, hauling, close, stumped, waiting) : null;
        }

        /** navigator 自己飞一秒。 */
        void fly() {
            if (!on || !here || !alive || waiting) return;
            for (int[] b : blocked) if (b[0] == gx && b[1] == gz) return; // 飞不过去，在原地打转
            double far = Math.hypot(gx - x, gz - z);
            if (far <= Math.max(3, shy)) {
                on = false;
                quit = true;
                lands++;
                return;
            }
            double step = Math.min(speed, far - Math.max(0, shy) + 1);
            x += (gx - x) / far * step;
            z += (gz - z) / far * step;
        }

        void step() {
            offNow = false;
            route.tick(look(), now);
            if (offNow) {
                dropped++;
                bare = true;
            }
            fly();
            now += 1000;
        }

        void run(int seconds) {
            for (int i = 0; i < seconds; i++) step();
        }

        /** 跑到路线不飞了为止，最多这么多秒。 */
        boolean until(int most) {
            for (int i = 0; i < most && route.on(); i++) step();
            return !route.on();
        }

        Sim stops(int... xz) {
            for (int i = 0; i + 1 < xz.length; i += 2) route.add(xz[i], xz[i + 1], 0, "", "");
            return this;
        }

        int reached() {
            int n = 0;
            for (Route.Stop s : route.data().stops) if (s.at > 0) n++;
            return n;
        }
    }

    private static Sim plain(String tag) {
        return new Sim(tag).stops(600, 0, 600, 900, -300, 900, -300, -200, 0, 0);
    }

    public static void main(String[] args) {
        long t = System.nanoTime();
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 2000;

        // ---- 一路顺利
        Sim s = plain("顺利");
        check(s.route.start(s.look(), s.now, false) == null, "应该飞得起来", s);
        check(s.until(600), "该飞完了", s);
        check(s.reached() == 5 && s.ons + s.aims == 5 && s.quits == 0, "五个点各叫一次：开 " + s.ons + " 换目标 " + s.aims, s);
        check(s.lands == 1 && s.dropped == 0 && s.offs == 0 && s.aims == 4 && s.ons == 1, "中间四个点不落地、路过就换目标，不用关 navigator，只在最后一个点落地：落地 " + s.lands + " 次，关 " + s.offs + " 次，换目标 " + s.aims + " 次", s);
        // 这一版 navigator 不会在半空换目标：那就关掉马上再开
        s = plain("不会换目标");
        s.canAim = false;
        s.route.start(s.look(), s.now, false);
        check(s.until(600) && s.reached() == 5 && s.lands == 1 && s.dropped == 0 && s.offs == 4 && s.ons == 5, "不会换目标的话，关掉马上再开：关 " + s.offs + " 开 " + s.ons, s);
        // 叫它换目标，它没理：等几秒，关掉再开
        s = plain("换目标没换成");
        s.obeysAim = false;
        s.route.start(s.look(), s.now, false);
        check(s.until(900) && s.reached() == 5 && s.dropped == 0 && s.said.stream().noneMatch(l -> l.contains("你改了")), "换目标没换成，该关掉再开，也不能说是你改的", s);
        check(s.rings.size() == 1 && s.rings.get(0).startsWith("路线飞完了"), "飞完只发一条手机", s);
        check(!s.route.held() && s.route.data().next == 5, "飞完以后不是停住的样子", s);
        // 再点一次开始：从头飞
        check(s.route.start(s.look(), s.now, false) == null && s.route.data().next == 0 && s.reached() == 0, "飞完再点开始，应该从头飞", s);

        // ---- 没有点、没有 navigator、人不在
        s = new Sim("空的");
        check(s.route.start(s.look(), s.now, false) != null, "没有点不该飞", s);
        s = plain("没装");
        s.nav = false;
        check(s.route.start(s.look(), s.now, false) != null && s.ons == 0, "没有 navigator 不该飞", s);
        s = plain("正在搬");
        s.hauling = true;
        check(s.route.start(s.look(), s.now, false) != null && s.ons == 0, "正在搬运不该飞", s);

        // ---- 你自己先开了 navigator：等它到了再接着飞
        s = plain("先开了");
        s.on(100, -100);
        s.ons = 0;
        check(s.route.start(s.look(), s.now, false) == null && s.ons == 0, "它正在飞你定的地方，不该抢", s);
        check(s.until(700) && s.reached() == 5 && s.ons + s.aims == 5, "你定的地方到了以后，接着飞完五个点：开 " + s.ons + " 换目标 " + s.aims, s);

        // ---- 你半路关了 navigator：停住，不替你开；点接着飞才继续
        s = plain("你关的");
        s.route.start(s.look(), s.now, false);
        s.run(30);
        s.on = false;
        s.quit = false;
        int was = s.ons;
        s.run(60);
        check(!s.route.on() && s.route.held() && s.ons == was, "你关了 navigator，路线该停住，不能替你开", s);
        check(s.route.data().why.contains("你关了"), "要写明是你关的：" + s.route.data().why, s);
        check(s.route.start(s.look(), s.now, false) == null && s.until(600) && s.reached() == 5, "点接着飞，该飞完", s);

        // ---- 半路你改了目的地：等那边到了，接着飞原来这一段
        s = plain("改目的地");
        s.route.start(s.look(), s.now, false);
        s.run(5);
        s.on(-500, -500);
        was = s.ons;
        s.run(15);
        check(s.route.on() && s.ons == was && s.gx == -500, "你改了目的地，不能改回去", s);
        check(s.until(900) && s.reached() == 5, "那边到了以后该接着飞完", s);

        // ---- 那个点落不下去，它自己换到旁边（路线的编号没变）：到了就算到了，不能当成你改的，更不能再往原来那个点硬飞
        s = plain("它自己换的");
        s.route.start(s.look(), s.now, false);
        s.run(7);
        s.gx = 601;
        s.gz = -1;
        s.gen += 3;
        was = s.ons;
        s.run(40);
        check(s.route.data().stops.get(0).at > 0 && s.said.stream().noneMatch(l -> l.contains("你改了")), "它自己把目的地挪了一格，到了该算到了", s);
        check(s.said.stream().filter(l -> l.contains("[开] 去 600, 0")).count() == 1, "不能再往原来那个点硬飞一次", s);
        check(s.until(700) && s.reached() == 5, "后面照常飞完", s);
        // 飞进死胡同，它把目的地换到人旁边：不是你改的，不说话，等它停了再接着飞原来的点
        s = new Sim("死胡同").stops(5000, 0, 5000, 900);
        s.dim = Gate.WORLD;
        s.route.start(s.look(), s.now, false);
        s.run(20);
        s.gx = (int) s.x + 60;
        s.gz = 40;
        s.run(30);
        check(s.said.stream().noneMatch(l -> l.contains("你改了")) && s.route.on(), "它自己换到旁边的，不能说是你改的", s);
        check(s.until(900) && s.reached() == 2, "它在旁边停了以后，该接着飞原来的点，飞完", s);
        // 人本来就站在点上：一开就说到了
        s = new Sim("就在点上").stops(3, -2, 400, 0);
        s.route.start(s.look(), s.now, false);
        check(s.until(200) && s.reached() == 2 && s.said.stream().noneMatch(l -> l.contains("叫不动")), "人就在第一个点上，该直接算到了，接着飞第二个", s);

        // ---- 它自己停在半路（不在地狱，没有自救）：再开，开三次不行就停住
        s = new Sim("半路停").stops(3000, 0);
        s.dim = Gate.WORLD;
        s.route.start(s.look(), s.now, false);
        s.run(20);
        s.on = false;
        s.quit = true;
        was = s.ons;
        s.run(5);
        check(s.ons == was, "刚停下先等一等，看自救接不接手", s);
        s.run(10);
        check(s.ons == was + 1 && s.on, "十秒没人接手，该自己再开", s);
        check(s.until(400) && s.reached() == 1, "再开以后该飞到", s);
        s = new Sim("老是停").stops(3000, 0);
        s.dim = Gate.WORLD;
        s.blocked.add(new int[]{3000, 0});
        s.route.start(s.look(), s.now, false);
        for (int i = 0; i < 400 && s.route.on(); i++) {
            s.step();
            if (s.on && i % 7 == 6) {
                s.on = false;
                s.quit = true;
            }
        }
        check(!s.route.on() && s.route.held() && s.ons == 1 + Route.TRIES, "最后一个点老是自己停：试 " + Route.TRIES + " 次就停住叫人，开了 " + s.ons + " 次", s);
        check(s.rings.size() == 1, "停住要发一条手机", s);

        // ---- 自救正在动手：不抢
        s = plain("自救");
        s.route.start(s.look(), s.now, false);
        s.run(10);
        s.on = false;
        s.quit = true;
        s.rescuing = true;
        was = s.ons;
        s.run(300);
        check(s.ons == was && s.route.on(), "自救在动手，五分钟里都不该碰 navigator", s);
        s.rescuing = false;
        s.on(600, 0);
        check(s.until(700) && s.reached() == 5, "自救弄好以后该飞完", s);

        // ---- 自救说只差一点点飞不过去：算到了
        s = plain("差一点");
        s.route.start(s.look(), s.now, false);
        s.run(18);
        s.blocked.add(new int[]{600, 0});
        s.close = new int[]{601, 0}; // 自救记的是它挪过一格以后的那个点
        s.run(3);
        check(s.route.data().next == 1 && s.route.data().stops.get(0).at > 0, "自救说差一点点飞不过去，该算到了", s);
        check(s.on && s.gx == 600 && s.gz == 900, "那时候它还开着，要马上换成下一个点", s);
        check(s.dropped == 0, "换下一段的时候，不能关了不开", s);
        s.close = null;
        check(s.until(700) && s.reached() == 5, "后面该飞完", s);

        // ---- 掉线：回来以后它没自己飞起来，替它开；自己飞起来了就不管
        for (int auto = 0; auto < 2; auto++) {
            s = plain(auto == 0 ? "掉线" : "掉线，它自己接着飞");
            s.route.start(s.look(), s.now, false);
            s.run(12);
            s.here = false;
            s.on = false;
            s.quit = false;
            was = s.ons;
            s.run(200);
            check(s.ons == was && s.route.on(), "人不在的时候不该动", s);
            s.here = true;
            if (auto == 1) {
                s.on = true;
                s.run(6);
                check(s.ons == was, "它自己飞起来了，不用再开", s);
            } else {
                s.run(5);
                check(s.ons == was, "刚连回来，先等它十秒", s);
                s.run(10);
                check(s.ons == was + 1 && s.on, "十秒没飞起来，该替它开", s);
            }
            check(s.until(700) && s.reached() == 5, "连回来以后该飞完", s);
        }

        // ---- 死了、换了世界、开始搬运：停住
        for (int k = 0; k < 3; k++) {
            s = plain(k == 0 ? "死了" : k == 1 ? "换世界" : "搬运");
            s.route.start(s.look(), s.now, false);
            s.run(10);
            if (k == 0) {
                s.alive = false;
                s.on = false;
            } else if (k == 1) s.dim = Gate.WORLD;
            else s.hauling = true;
            was = s.ons;
            s.run(120);
            check(!s.route.on() && s.route.held() && s.ons == was, "该停住，不能再开", s);
            check((k == 0) == (s.rings.size() == 1), "死了要发手机，别的不用：" + s.rings.size(), s);
        }

        // ---- 飞不到就跳过；最后一个点不跳；在等烟花不算
        s = plain("飞不到");
        s.blocked.add(new int[]{600, 900});
        s.route.start(s.look(), s.now, false);
        check(s.until(3000) && s.reached() == 4 && s.route.data().stops.get(1).skipped, "第二个点飞不到，该跳过，别的照飞：到了 " + s.reached(), s);
        check(s.dropped == 0, "跳过的时候人在天上，不能关了不开", s);
        check(s.rings.stream().anyMatch(r -> r.startsWith("跳过了一段")), "跳过要发手机", s);
        s = plain("最后一个飞不到");
        s.blocked.add(new int[]{0, 0});
        s.route.start(s.look(), s.now, false);
        s.run(4000);
        check(s.route.on() && s.reached() == 4 && !s.route.data().stops.get(4).skipped, "最后一个点不跳，一直试", s);
        s = plain("等烟花");
        s.route.start(s.look(), s.now, false);
        s.run(25);
        s.waiting = true;
        s.run(3000);
        check(s.route.on() && s.route.data().next == 1 && s.reached() == 1, "在等你补烟花，不能把点跳过去", s);
        s.waiting = false;
        check(s.until(700) && s.reached() == 5, "补好以后该飞完", s);
        s = plain("不让跳");
        s.route.data().skip = false;
        s.blocked.add(new int[]{600, 900});
        s.route.start(s.look(), s.now, false);
        s.run(4000);
        check(s.route.on() && s.route.data().next == 1, "关了「飞不到就跳过」，就该一直试", s);
        // 自救说「老是自己停，不再管」：后面还有点就跳
        s = plain("不再管");
        s.route.start(s.look(), s.now, false);
        s.run(5);
        s.stumped++;
        s.run(3);
        check(s.route.data().next == 1 && s.route.data().stops.get(0).skipped && s.dropped == 0, "自救说不再管，后面还有点，该跳过", s);

        // ---- 救了很久没靠近：请自救停手，再去下一个
        s = plain("救不动");
        s.route.start(s.look(), s.now, false);
        s.run(5);
        s.on = false;
        s.rescuing = true;
        s.run((int) (Route.SLOW / 1000) + 30);
        check(s.yields == 1 && s.route.data().next == 1 && s.on, "救了二十分钟没靠近：请自救停手，飞下一个", s);

        // ---- 最后一个点到了以后
        s = plain("关游戏");
        s.route.data().end = Route.QUIT;
        s.route.start(s.look(), s.now, false);
        check(s.until(700) && s.quits == 1 && s.reached() == 5, "飞完该关一次游戏", s);
        s = plain("飞回去");
        s.x = 50;
        s.z = -70;
        s.route.data().end = Route.HOME;
        s.route.start(s.look(), s.now, false);
        check(s.until(900) && Math.hypot(s.x - 50, s.z + 70) < 5 && s.reached() == 5 && s.ons + s.aims == 6, "飞完该回到出发的地方：" + (int) s.x + ", " + (int) s.z, s);
        check(!s.route.held() && !s.route.data().back, "回来以后就结束了", s);
        s = plain("转圈");
        s.route.data().end = Route.LOOP;
        s.route.start(s.look(), s.now, false);
        s.run(1500);
        check(s.route.on() && s.route.data().laps >= 2 && s.rings.isEmpty(), "再飞一圈：该一直转，转了 " + s.route.data().laps + " 圈", s);
        int offs = s.offs;
        s.route.stop("你点了「停下路线」");
        check(!s.route.on() && s.offs == offs, "停下路线不替你关 navigator", s);
        // 歇着的时候、刚飞完还站在终点的时候，不动不算卡住
        s = new Sim("歇着").stops(300, 0, 600, 0);
        s.route.data().wait = 30;
        s.route.start(s.look(), s.now, false);
        boolean rest = false;
        for (int i = 0; i < 25; i++) {
            s.step();
            rest |= s.route.resting(s.x, s.z);
        }
        check(rest && s.route.on(), "在第一个点上歇着的时候，该说是歇着", s);
        check(s.until(300) && s.route.resting(s.x, s.z), "刚飞完、人还在终点，该说是歇着", s);
        check(!s.route.resting(s.x + 40, s.z) && !s.route.resting(s.x, s.z), "走开了就不算了，再回来也不算", s);
        // 清空以后摆一条新路线：用了多久要从头算，不能把上一条的也算进去
        s = plain("用时");
        s.route.start(s.look(), s.now, false);
        s.until(600);
        s.now += 3_600_000;
        s.route.clear();
        s.stops(300, 300, 600, 300);
        long t0 = s.now;
        s.route.start(s.look(), s.now, false);
        check(s.until(300) && s.route.data().spent <= s.now - t0 && s.route.data().spent >= (s.now - t0) / 2, "新路线的用时从头算：" + s.route.data().spent / 1000 + " 秒，实际 " + (s.now - t0) / 1000 + " 秒", s);
        // 每个点都要停一下：那就每个点都落地，一次都不用关
        s = plain("每个点都停");
        s.route.data().wait = 5;
        s.route.start(s.look(), s.now, false);
        check(s.until(900) && s.reached() == 5 && s.lands == 5 && s.offs == 0 && s.ons == 5, "每个点停 5 秒：该每个点都落地，落地 " + s.lands + " 次，关 " + s.offs + " 次", s);
        // 路过的时候离点有多远
        s = new Sim("路过多近").stops(900, 0, 900, 900, 0, 900);
        s.route.start(s.look(), s.now, false);
        double nearest = 1e9;
        for (int i = 0; i < 400 && s.route.on(); i++) {
            s.step();
            if (s.route.data().next == 0) nearest = Math.min(nearest, Math.hypot(s.x - 900, s.z));
        }
        check(nearest <= 64, "路过第一个点的时候，离它不能超过 64 格：" + (int) nearest, s);
        // 飞回出发点、转圈：最后一个点后面还要飞，也不落地
        s = plain("飞回去不落地");
        s.x = 50;
        s.z = -70;
        s.route.data().end = Route.HOME;
        s.route.start(s.look(), s.now, false);
        check(s.until(900) && s.lands == 1 && s.dropped == 0, "飞回出发点：只在出发点落地一次，落地 " + s.lands + " 次", s);
        s = new Sim("挤在一起转圈").stops(2, 0, 4, 0, 1, 3);
        s.route.data().end = Route.LOOP;
        s.route.start(s.look(), s.now, false);
        check(s.until(300) && s.said.size() < 60, "几个点挤在一起，转圈没意思，飞完一圈就算完：" + s.said.size() + " 句", s);
        s = new Sim("一个点转圈").stops(100, 0);
        s.route.data().end = Route.LOOP;
        s.route.start(s.look(), s.now, false);
        check(s.until(300), "只有一个点，转圈没意思，到了就算完", s);

        // ---- 手动下一段、删点、上移、排近路
        s = plain("下一段");
        s.route.start(s.look(), s.now, false);
        s.run(5);
        check(s.route.skip(s.look(), s.now) == null && s.route.data().next == 1 && s.gx == 600 && s.gz == 900 && s.dropped == 0, "点下一段：马上去第二个点", s);
        s.route.data().next = 4;
        check(s.route.skip(s.look(), s.now) != null, "最后一段不能再下一段", s);
        s = plain("删点");
        s.route.start(s.look(), s.now, false);
        s.run(5);
        s.route.remove(0, s.look(), s.now);
        check(s.route.data().stops.size() == 4 && s.gx == 600 && s.gz == 900 && s.route.data().next == 0, "删掉正在飞的点：马上飞后面那个", s);
        s.route.up(3);
        check(s.route.data().stops.get(2).x == 0 && s.route.data().stops.get(3).x == -300, "上移", s);
        s.route.up(1);
        check(s.route.data().stops.get(1).x == -300 || s.route.data().stops.get(1).z == 900, "正在飞的那个后面第一个不能再往上挪", s);
        s = new Sim("近路").stops(900, 0, 100, 0, 500, 0, 300, 0);
        s.route.tidy(0, 0, Gate.NETHER);
        check(s.route.data().stops.get(0).x == 100 && s.route.data().stops.get(1).x == 300 && s.route.data().stops.get(2).x == 500 && s.route.data().stops.get(3).x == 900, "排成近路", s);

        // ---- 换算
        Route.Stop q = new Route.Stop();
        q.x = -17;
        q.z = 80_001;
        q.w = 1;
        check(Route.spot(q, Gate.NETHER)[0] == -3 && Route.spot(q, Gate.NETHER)[1] == 10_000 && Route.spot(q, Gate.WORLD)[0] == -17, "主世界的点在地狱里除以 8，负数往下取", s);
        q.w = 2;
        check(Route.spot(q, Gate.WORLD)[0] == -136 && Route.spot(q, Gate.NETHER)[0] == -17, "地狱的点在主世界乘 8", s);

        // ---- 重开游戏：不自己飞
        s = plain("重开");
        s.route.start(s.look(), s.now, false);
        s.run(30);
        Route.Data d = s.route.data();
        Sim s2 = new Sim("重开以后");
        s2.route.load(d);
        s2.run(60);
        check(!s2.route.on() && s2.route.held() && s2.ons == 0 && s2.route.data().next == 1, "重开游戏以后不该自己飞起来", s2);
        check(s2.route.start(s2.look(), s2.now, false) == null && s2.until(900) && s2.reached() == 5, "点接着飞，从第二个点飞完", s2);

        // ---- 从本子里加的点，到了要标成去过
        s = new Sim("本子");
        s.route.add(300, 0, 2, "老基地", "site-7");
        s.route.start(s.look(), s.now, false);
        check(s.until(200) && s.seen.equals(List.of("site-7")), "从本子加的点到了，要标成去过", s);

        // ---- 随便折腾：各种事随机发生，看有没有做出不该做的事
        int done = 0, held = 0;
        for (int i = 0; i < n; i++) {
            Random r = new Random(i * 7919L + 13);
            Sim w = new Sim("随机 " + i);
            int k = 2 + r.nextInt(6);
            for (int j = 0; j < k; j++) w.route.add(r.nextInt(4000) - 2000, r.nextInt(4000) - 2000, r.nextInt(3) == 0 ? 2 : 0, "", "");
            w.route.data().end = r.nextInt(4) == 0 ? Route.HOME : Route.STOP;
            w.route.data().wait = r.nextInt(3) * 5;
            w.dim = r.nextBoolean() ? Gate.NETHER : Gate.WORLD;
            w.speed = 20 + r.nextInt(30);
            w.canAim = r.nextInt(4) != 0;
            w.obeysAim = r.nextInt(6) != 0;
            if (r.nextInt(4) == 0) w.shy = r.nextInt(200);
            w.route.start(w.look(), w.now, false);
            int rescue = 0, away = 0, say = 0;
            for (int sec = 0; sec < 20000 && w.route.on(); sec++) {
                double p = r.nextDouble();
                if (rescue > 0 && --rescue == 0) {
                    w.rescuing = false;
                    w.on = true; // 自救把它开回来了
                } else if (away > 0 && --away == 0) w.here = true;
                else if (rescue == 0 && away == 0 && w.on) {
                    if (p < 0.004) {
                        // 自己停在半路
                        w.on = false;
                        w.quit = true;
                        if (w.dim.equals(Gate.NETHER) && r.nextBoolean()) {
                            w.rescuing = true;
                            rescue = 5 + r.nextInt(120);
                        }
                    } else if (p < 0.006) {
                        w.here = false;
                        w.on = r.nextBoolean();
                        w.quit = false;
                        away = 20 + r.nextInt(200);
                    } else if (p < 0.0065) {
                        w.on = false;
                        w.quit = false; // 你关的
                    } else if (p < 0.007) w.on(r.nextInt(2000) - 1000, r.nextInt(2000) - 1000); // 你改了目的地
                    else if (p < 0.0073) {
                        w.alive = false;
                        w.on = false;
                    }
                }
                w.step();
            }
            say = w.said.size();
            check(w.dropped == 0, "把 navigator 关了却没马上开", w);
            check(say < 900, "话太多了：" + say + " 句", w);
            int reached = w.reached(), skipped = 0;
            for (Route.Stop st : w.route.data().stops) if (st.skipped) skipped++;
            if (w.route.on()) check(false, "两万秒还没有结果", w);
            else if (w.route.held()) {
                held++;
                check(w.route.data().next == reached + skipped || w.route.data().back, "停住的时候，飞到第几个要对得上：" + w.route.data().next + " / " + reached + " + " + skipped, w);
            } else {
                done++;
                check(reached + skipped == k, "飞完的时候每个点都该有着落：" + reached + " + " + skipped + " / " + k, w);
                check(w.rings.stream().filter(x -> x.startsWith("路线飞完了") || x.startsWith("飞回出发的地方了")).count() == 1, "飞完只发一条", w);
            }
        }
        System.out.printf("随机 %d 次：飞完 %d，停住等人 %d%n", n, done, held);
        System.out.printf("%s，查了 %d 处，%.1f 秒%n", bad == 0 ? "全部通过" : "有 " + bad + " 处不对", all, (System.nanoTime() - t) / 1e9);
        System.exit(bad == 0 ? 0 : 1);
    }
}
