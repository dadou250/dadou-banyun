package dadou.banyun;

import dadou.banyun.FlowTest.Client;
import dadou.banyun.FlowTest.Fault;
import dadou.banyun.FlowTest.Foe;
import dadou.banyun.FlowTest.Server;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.flow.Game;
import dadou.banyun.flow.MoverFlow.Phase;
import dadou.banyun.flow.Session;
import dadou.banyun.flow.Session.State;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * 2.1.4 新加的几样：搬完两个号都退出、来了不认识的人就退出、关掉重开以后接着搬、
 * 换一个号来搬也知道哪些箱子满了、一片箱子走不过去、地上的盒子马上捡。
 */
public final class TripTest {
    static int bad, shown;

    static void check(boolean ok, String what, Server s) {
        if (ok) return;
        bad++;
        if (shown++ < 4) {
            System.out.println("✘ " + what + "：" + s.mover.session.doing() + " | " + s.bot.session.doing());
            if (shown == 1) for (String l : s.log.subList(Math.max(0, s.log.size() - 60), s.log.size())) System.out.println("     " + l);
        }
    }

    static boolean said(Server s, String t) {
        return s.log.stream().anyMatch(l -> l.contains(t));
    }

    static void go(Server s, long ticks) {
        for (long end = s.now + ticks; s.now < end; ) FlowTest.step(s);
    }

    static void done(String what, int from) {
        System.out.println((bad == from ? "✔ " : "✘ ") + what);
        shown = 0;
    }

    /** 把自己基地的箱子都清空：测的是别的事，不要因为放不下停下来。 */
    static Server roomy(Server s) {
        for (Chest c : s.home) for (int j = 0; j < 54; j++) s.boxes.get(c.a()).put(j, Game.Kind.EMPTY, 0);
        return s;
    }

    /** 全部搬完以后两个号都关掉游戏。开关在哪个号上打开都算；你喊停就不关。 */
    static void finish(int runs) {
        int was = bad;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            f.localUp = i % 4 != 3;
            Server s = FlowTest.make(new Random(i), f, 1 + i % 3);
            int on = i % 3, all = s.all();
            s.mover.cfg.quit = on != 1;
            s.bot.cfg.quit = on != 0;
            boolean stop = i % 5 == 4;
            (i % 2 == 0 ? s.mover : s.bot).session.order(Order.START);
            while (s.now < 40_000 && !said(s, "。共搬 ")) FlowTest.step(s);
            check(said(s, "。共搬 "), "没搬完", s);
            long end = s.now;
            if (stop) {
                go(s, f.localUp ? 60 : 200);
                Client who = i % 10 == 4 && s.bot.session.parting() != null ? s.bot : s.mover;
                who.session.order(i % 20 < 10 ? Order.STOP : Order.PAUSE);
            }
            go(s, 6000);
            if (stop) check(s.mover.up && (s.bot.up || !f.localUp), "喊了先不退，还是关了 " + i, s);
            else {
                check(!s.mover.up && !s.bot.up, "搬完了没有都关掉 " + i, s);
                check(s.mover.quitAt - end >= 280, "关得太急，来不及喊停 " + (s.mover.quitAt - end), s);
                check(s.mover.quitAt - end < 1200 && (s.bot.quitAt - end < 1200 || !f.localUp), "关得太晚 " + (s.bot.quitAt - end), s);
            }
            check(!s.lidOpen, "关掉以前盖子没盖回去 " + i, s);
            check(s.all() == all && s.pearls.size() == 1 && s.doorOpen, "关掉以后东西不对 " + i, s);
            check(s.mover.phone.stream().anyMatch(l -> l.contains("全部搬完了")), "手机上没说搬完了 " + i, s);
        }
        done("搬完以后两个号都关掉游戏，喊停就不关（" + runs + " 次）", was);
        // 没打开的话，搬完就留着
        for (int i = 0; i < 10; i++) {
            Server s = FlowTest.make(new Random(i), new Fault(), 1);
            s.mover.session.order(Order.START);
            go(s, 12_000);
            check(said(s, "。共搬 ") && s.mover.up && s.bot.up, "没让它退，它自己退了", s);
        }
        done("没打开的话，搬完就留在游戏里", was);
    }

    /** 目标基地来了不认识的人。mode 1：回家、放好货和珍珠再退；2：马上退。 */
    static void visitor(int runs, int mode, boolean hostile) {
        int was = bad, slain = 0, spot = 0;
        long most = 0;
        Map<String, Integer> when = new TreeMap<>();
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            f.direct = i % 2 == 0;
            Random r = new Random(i * 7L + mode);
            Server s = roomy(FlowTest.make(r, f, 4 + i / 60)); // 来得越晚，要搬的就得越多，不然人来的时候已经搬完了
            s.mover.cfg.foe = mode;
            s.bot.cfg.foe = mode;
            int all = s.all();
            s.mover.session.order(Order.START);
            go(s, 100 + i * 9L);
            while (!(Server.away(s.mover) && s.mover.alive) && s.now < 60_000) FlowTest.step(s);
            if (said(s, "。共搬 ")) continue;
            when.merge(s.mover.session.mover.phase().label, 1, Integer::sum);
            s.foe = new Foe("Stranger1", hostile, s.now, s.now + 1_000_000, 100_000, 0);
            s.foe.damage = 6;
            s.foe.next = s.now + 30;
            long at = s.now;
            int pulls = s.pulls;
            while (s.now < at + 6000 && (s.mover.up || s.bot.up)) FlowTest.step(s);
            check(!s.mover.up && !s.bot.up, "来了人，没有都退出 " + i, s);
            check(s.all() == all, "盒数不对 " + i, s);
            slain += s.slain;
            // 看到不满一秒、正好被拉回家的，等下次过去再看到才退
            if (mode == 2) check(s.now - at < 60 || s.pulls > pulls, "说好马上退，却过了 " + (s.now - at) + " 刻", s);
            boolean home = !Server.away(s.mover), weak = said(s, "血不够撑到家");
            if (weak) spot++;
            check(!weak || hostile, "没人动手，却说血不够 " + i, s);
            if (mode == 1 && s.slain == 0 && !weak) {
                check(home, "没回家就退了 " + i, s);
                check(s.mover.inv.boxes() == 0 && s.ender.boxes() == 0, "货没放好就退了：身上 " + s.mover.inv.boxes() + "，末影箱 " + s.ender.boxes(), s);
                check(s.pearls.size() == 1 && s.now - s.born.getOrDefault(s.pearls.get(0), -9999L) >= 0, "没放好新珍珠就退了 " + s.pearls, s);
            }
            check(s.doorOpen, "活板门没恢复就退了", s);
            check(s.mover.phone.stream().anyMatch(l -> l.contains("两个号都退出了") && l.contains("Stranger1")), "手机上没说为什么退 " + s.mover.phone, s);
            most = Math.max(most, s.now - at);
            // 关掉重开，接着搬
            s.foe = null;
            s.mover.reboot();
            s.bot.reboot();
            check(s.mover.session.state() == State.PAUSED, "重开以后没记着没搬完", s);
            go(s, 200);
            if (!s.mover.alive) {
                s.mover.doRespawn();
                go(s, 100);
            }
            s.mover.session.order(Order.RESUME);
            while (s.now < at + 90_000 && !said(s, "。共搬 ")) {
                FlowTest.step(s);
                if (s.now % 600 == 0 && s.mover.session.state() == State.PAUSED && s.mover.session.reason().contains("重开")) s.mover.session.order(Order.RESUME);
            }
            check(said(s, "。共搬 ") && s.all() == all && s.src.stream().allMatch(c -> s.boxes.get(c.a()).boxes() == 0), "重开以后没搬完 " + i, s);
        }
        done((mode == 1 ? "来了人" + (hostile ? "还动手" : "") + "：先回家放好货和珍珠，再两个号都退" : "来了人就马上两个号都退") + "，重开以后接着搬完（" + runs + " 次，最久 " + most / 20.0 + " 秒退完"
            + (slain > 0 ? "，路上被打死 " + slain + " 次" : "") + (spot > 0 ? "，血不够就在原地退的 " + spot + " 次" : "") + "）" + when, was);
    }

    /** 最后一趟正要走的时候来了人：货搬完了也一样要退，不能留在游戏里。 */
    static void lastTrip(int runs) {
        int was = bad, seen = 0;
        for (int i = 0; i < runs; i++) {
            Server s = FlowTest.make(new Random(i), new Fault(), 1);
            for (int j = 20; j < 54; j++) s.boxes.get(s.src.get(0).a()).put(j, Game.Kind.EMPTY, 0); // 一趟就搬完
            s.mover.cfg.foe = s.bot.cfg.foe = 1;
            s.mover.session.order(Order.START);
            while (s.mover.session.mover.phase() != Phase.LOAD && s.now < 5000) FlowTest.step(s);
            go(s, i % 60);
            s.foe = new Foe("Stranger3", false, s.now, s.now + 1_000_000, 100_000, 0);
            long at = s.now;
            while (s.now < at + 3000 && (s.mover.up || s.bot.up) && !(said(s, "。共搬 ") && s.now > at + 1500)) FlowTest.step(s);
            boolean noticed = said(s, "Stranger3");
            if (noticed) seen++;
            check(!noticed || !s.mover.up && !s.bot.up, "最后一趟看到了人，搬完却没退 " + i, s);
            check(s.mover.inv.boxes() == 0 || !Server.away(s.mover), "货没带回来", s);
        }
        done("最后一趟来了人：搬完一样两个号都退（" + runs + " 次，看到了 " + seen + " 次）", was);
    }

    /** 自己家里来了不认识的人：两个号都马上退，不能把搬运号拉回来。 */
    static void guest(int runs) {
        int was = bad, away = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            Server s = roomy(FlowTest.make(new Random(i), f, 4 + i / 40));
            s.mover.cfg.foe = s.bot.cfg.foe = 1 + i % 2;
            int all = s.all();
            s.mover.session.order(Order.START);
            go(s, 100 + i * 13L);
            if (said(s, "。共搬 ")) continue;
            int pulls = s.pulls;
            boolean out = Server.away(s.mover);
            s.guest = "Stranger2";
            long at = s.now;
            while (s.now < at + 2000 && (s.mover.up || s.bot.up)) FlowTest.step(s);
            check(!s.mover.up && !s.bot.up && s.now - at < 400, "家里来了人，没有马上都退出 " + i + "，过了 " + (s.now - at), s);
            if (out && s.pulls == pulls) away++;
            check(s.all() == all && s.doorOpen, "东西不对 " + i, s);
        }
        done("自己家里来了人：两个号都马上退（" + runs + " 次，其中 " + away + " 次搬运号就留在外面）", was);
    }

    /** 服务器重启，没断开就被送去排队：停下来，那里的人不算，回来以后自己接着搬完。 */
    static void lobby(int runs) {
        int was = bad, stops = 0;
        Map<String, Integer> when = new TreeMap<>();
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            f.direct = i % 2 == 0;
            f.late = i % 60;
            Random r = new Random(i * 5L + 3);
            Server s = roomy(FlowTest.make(new Random(i), f, 4 + i / 60));
            s.mover.cfg.foe = s.bot.cfg.foe = 1 + i % 2;
            int all = s.all();
            s.mover.session.order(Order.START);
            go(s, 60 + i * 7L);
            if (said(s, "。共搬 ")) continue;
            when.merge(s.mover.session.mover.phase().label, 1, Integer::sum);
            int who = r.nextInt(4); // 0 只有搬运号，1 只有珍珠号，别的两个都去
            if (who != 1) s.mover.queue(true);
            if (who != 0) s.bot.queue(true);
            int a = 200 + r.nextInt(2500), b = 200 + r.nextInt(2500);
            for (int j = 0; j < 2800; j++) {
                FlowTest.step(s);
                if (j == a) s.mover.queue(false);
                if (j == b) s.bot.queue(false);
                if (j == 100) {
                    check(s.mover.session.state() == State.PAUSED && s.bot.session.state() == State.PAUSED, "去排队了却没停下来 " + i, s);
                    stops++;
                }
            }
            while (s.now < 200_000 && !said(s, "。共搬 ")) {
                FlowTest.step(s);
                if (s.mover.session.state() == State.PAUSED && !s.mover.session.returning()) break;
            }
            check(said(s, "。共搬 "), "排队回来以后没有自己接着搬完 " + i + "（" + who + "）：" + s.mover.session.reason(), s);
            check(s.mover.up && s.bot.up && !said(s, "Lobby_Guy"), "把排队那里的人也算上了 " + i, s);
            check(s.all() == all && s.pearls.size() == 1 && s.wasted == 0, "东西不对 " + i, s);
        }
        done("服务器重启、没断开就被送去排队：停下来，回来自己接着搬完（" + stops + " 次）" + when, was);
    }

    /** 一个号掉线了，另一个号正等着它回来，这时来了人：一样两个号都退。 */
    static void waiting(int runs) {
        int was = bad, seen = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            f.direct = i % 3 != 0;
            Server s = roomy(FlowTest.make(new Random(i), f, 4 + i / 60));
            s.mover.cfg.foe = s.bot.cfg.foe = 1 + i % 2;
            int all = s.all();
            s.mover.session.order(Order.START);
            go(s, 60 + i * 11L);
            if (said(s, "。共搬 ")) continue;
            Client c = i % 2 == 0 ? s.mover : s.bot, stay = c.other;
            boolean dead = f.direct && i % 5 == 0; // 有时候是整个游戏没了
            c.session.left();
            c.shut();
            c.online = false;
            if (dead) c.up = false;
            go(s, dead ? 300 : 100);
            check(stay.session.returning() && stay.up, "一个掉线了，另一个没在等 " + i, s);
            if (!stay.alive) continue;
            boolean out = Server.away(stay);
            if (out) s.foe = new Foe("Stranger4", false, s.now, s.now + 1_000_000, 100_000, 0);
            else s.guest = "Stranger4";
            long at = s.now;
            while (s.now < at + 1000 && (s.mover.up || s.bot.up)) FlowTest.step(s);
            check(!s.mover.up && !s.bot.up && s.now - at < (dead ? 60 : 400), "等另一个号的时候来了人，没有马上都退 " + i + (out ? "（在外面）" : "（在家里）") + "，过了 " + (s.now - at), s);
            check(s.all() == all, "盒数不对 " + i, s);
            seen++;
        }
        done("一个号掉线、另一个正等着它的时候来了人：两个号都退（" + seen + " 次）", was);
    }

    /** 半夜出了问题停在那里，这时来了人：两个号都退。你正在用其中一个，或者你自己按的暂停，就都不退；喊过先别退也不再退。 */
    static void standing(int runs) {
        int was = bad, seen = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            f.smallHome = i % 2 == 0;
            f.direct = i % 3 != 0;
            Server s = FlowTest.make(new Random(i), f, 4);
            s.mover.cfg.foe = s.bot.cfg.foe = 1 + i % 2;
            s.mover.session.order(Order.START);
            if (f.smallHome) while (s.now < 30_000 && s.mover.session.state() != State.PAUSED) FlowTest.step(s); // 家里放满了，停在那里
            else {
                go(s, 100 + i * 5L);
                if (said(s, "。共搬 ")) continue;
                s.mover.session.order(Order.PAUSE); // 你自己按的
            }
            go(s, 200);
            check(s.mover.session.state() == State.PAUSED && s.bot.session.state() == State.PAUSED, "该停着 " + i, s);
            if (!s.mover.alive) continue;
            boolean out = Server.away(s.mover);
            int who = i % 8 / 2; // 0 没人在；1 你在用搬运号；2 你在用珍珠号；3 没人在，但一说要退你就喊停
            s.mover.used = who == 1;
            s.bot.used = who == 2;
            if (out) s.foe = new Foe("Stranger6", false, s.now, s.now + 1_000_000, 100_000, 0);
            else s.guest = "Stranger6";
            long at = s.now;
            boolean stopped = false;
            while (s.now < at + 1500 && (s.mover.up || s.bot.up)) {
                FlowTest.step(s);
                if (who == 3 && !stopped && s.mover.session.parting() != null) {
                    stopped = true;
                    s.mover.session.order(Order.STOP);
                }
            }
            boolean go = f.smallHome && who == 0;
            check(go ? !s.mover.up && !s.bot.up : s.mover.up && s.bot.up, (go ? "停着的时候来了人，没有都退 " : "不该退却退了 ") + i + "（" + who + (out ? "，在外面）" : "，在家里）"), s);
            check(s.log.stream().filter(l -> l.contains("退出游戏")).count() <= 6, "来来回回说个没完 " + i, s);
            if (f.smallHome) seen++;
        }
        done("出了问题停着的时候来了人：没人在就两个号都退，你正在用就不退（" + runs + " 次，其中 " + seen + " 次是出了问题停的）", was);
    }

    /** 正要回家放好再退，你按了暂停：不退了。之后点继续、刚好又掉线，也不能把游戏关掉。 */
    static void regret(int runs) {
        int was = bad;
        for (int i = 0; i < runs; i++) {
            Server s = roomy(FlowTest.make(new Random(i), new Fault(), 4 + i / 60));
            s.mover.cfg.foe = s.bot.cfg.foe = 1;
            s.mover.session.order(Order.START);
            go(s, 100 + i * 9L);
            while (!(Server.away(s.mover) && s.mover.alive && s.mover.session.running()) && s.now < 60_000 && !said(s, "。共搬 ")) FlowTest.step(s);
            if (said(s, "。共搬 ")) continue;
            s.foe = new Foe("Stranger5", false, s.now, s.now + 1_000_000, 100_000, 0);
            for (int j = 0; j < 200 && s.mover.session.mover.leaving().isEmpty(); j++) FlowTest.step(s);
            if (s.mover.session.mover.leaving().isEmpty() || s.mover.session.state() != State.RUNNING) continue;
            (i % 2 == 0 ? s.mover : s.bot).session.order(Order.PAUSE);
            s.foe = null;
            go(s, 300);
            check(s.mover.up && s.bot.up && s.mover.session.state() == State.PAUSED, "按了暂停还是退了 " + i, s);
            s.mover.session.order(Order.RESUME);
            if (i % 3 == 0) {
                s.mover.session.left();
                s.mover.online = false;
                go(s, 200);
                check(s.mover.up && s.bot.up, "取消以后又掉线，把游戏关了 " + i, s);
                s.mover.online = true;
                s.mover.session.order(Order.RESUME);
            }
            while (s.now < 100_000 && !said(s, "。共搬 ")) {
                FlowTest.step(s);
                if (s.now % 2000 == 0 && s.mover.session.state() == State.PAUSED) {
                    FlowTest.fix(s);
                    s.mover.session.order(Order.RESUME);
                }
            }
            check(said(s, "。共搬 ") && s.mover.up && s.bot.up, "取消以后没接着搬完 " + i, s);
        }
        done("正要退的时候你按了暂停：不退了，点继续接着搬完（" + runs + " 次）", was);
    }

    /** 搬到一半关掉重开：已经搬空的箱子不再打开。 */
    static void again(int runs) {
        int was = bad, extra = 0, empty = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            Server s = FlowTest.make(new Random(i), f, 6);
            s.mover.session.order(Order.START);
            while (s.mover.session.mover.trips() < 3 && s.now < 60_000) FlowTest.step(s);
            go(s, i * 11L);
            List<Chest> gone = s.mover.session.mover.emptied();
            for (Chest c : gone) check(s.boxes.get(c.a()).boxes() == 0, "说搬空了，其实还有", s);
            s.mover.crash();
            go(s, 300);
            s.mover.reboot();
            s.opened.clear();
            go(s, 200);
            s.mover.session.order(Order.RESUME);
            while (s.now < 120_000 && !said(s, "。共搬 ")) FlowTest.step(s);
            check(said(s, "。共搬 "), "重开以后没搬完", s);
            for (Chest c : gone) extra += s.opened.getOrDefault(c.a(), 0);
            empty += gone.size();
        }
        check(empty > runs && extra == 0, "搬空的 " + empty + " 个里又打开了 " + extra + " 次", FlowTest.make(new Random(1), new Fault(), 1));
        done("关掉重开以后，已经搬空的 " + empty + " 个箱子一个都没再开", was);
    }

    /** 收工前不用再把搬空的箱子全部重开一遍；有对不上数的才重开。 */
    static void recheck(int runs) {
        int was = bad, open = 0, chests = 0, trips = 0;
        for (int i = 0; i < runs; i++) {
            Server s = FlowTest.make(new Random(i), new Fault(), 6);
            s.mover.session.order(Order.START);
            while (s.now < 60_000 && !said(s, "。共搬 ")) FlowTest.step(s);
            check(said(s, "。共搬 ") && s.src.stream().allMatch(c -> s.boxes.get(c.a()).boxes() == 0), "没搬完", s);
            for (Chest c : s.src) open += s.opened.getOrDefault(c.a(), 0);
            chests += s.src.size();
            trips += s.mover.session.mover.trips();
        }
        // 每个箱子至少开一次，每趟会多开一两次（末影箱前后各一次、一箱没拿完），最后一个箱子再看一次
        check(open <= chests + trips * 2 + runs, "箱子开得太多：" + open + " 次，" + chests + " 个箱子，" + trips + " 趟", FlowTest.make(new Random(1), new Fault(), 1));
        done("收工前不再全部重开：" + chests + " 个箱子、" + trips + " 趟，一共开了 " + open + " 次", was);
    }

    /** 换一个号来搬：珍珠号记着哪些箱子放满了，新来的号不用挨个打开看。 */
    static void full(int runs) {
        int was = bad, useless = 0, marked = 0, stale = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            Server s = FlowTest.make(new Random(i), f, 6);
            s.pick(s.home);
            Chamber c = s.chamber;
            s.mover.session.order(Order.START);
            while (s.mover.session.mover.trips() < 3 && s.now < 60_000) {
                FlowTest.step(s);
                String q = s.mover.session.mover.full();
                if (s.now % 40 == 0 && q != null) c.fill(Chamber.mark(c.outputs), q);
            }
            go(s, 100);
            check(!c.fill(Chamber.mark(c.outputs) + 1, "1".repeat(c.outputs.size())) && !c.fill(Chamber.mark(c.outputs), "1"), "对不上的也认了", s);
            for (Chest x : c.full) check(s.boxes.get(x.a()).free() == 0, "说满了，其实没满", s);
            marked += c.full.size();
            // 你把其中一个满的清空了：别的都放满以后，还是会再去看它
            Chest clear = i % 3 == 0 && !c.full.isEmpty() ? c.full.get(0) : null;
            if (clear != null) {
                stale++;
                int n = s.boxes.get(clear.a()).boxes();
                for (int j = 0; j < 54; j++) s.boxes.get(clear.a()).put(j, Game.Kind.EMPTY, 0);
                s.lost += n;
            }
            s.mover.session.order(Order.STOP);
            go(s, 100);
            // 换号：什么都不记得的一个
            Session old = s.mover.session;
            s.mover.boot(Session.Role.MOVER);
            s.mover.session.mover.sourceDim = old.mover.sourceDim;
            s.mover.session.mover.sources.addAll(old.mover.sources);
            s.opened.clear();
            List<Chest> full = List.copyOf(c.full);
            s.mover.session.order(Order.START);
            int seen = s.log.size();
            while (s.now < 120_000 && s.log.subList(seen, s.log.size()).stream().noneMatch(l -> l.contains("。共搬 ")) && s.mover.session.state() != State.PAUSED) FlowTest.step(s);
            for (Chest x : full) if (!x.equals(clear)) useless += s.opened.getOrDefault(x.a(), 0);
            if (clear != null && s.mover.session.state() == State.PAUSED) check(s.opened.getOrDefault(clear.a(), 0) > 0, "别的都满了，也没去看清空过的那个", s);
        }
        check(marked > runs && useless * 10 < marked, "满的 " + marked + " 个里又打开了 " + useless + " 次", FlowTest.make(new Random(1), new Fault(), 1));
        done("换一个号来搬：记着放满了的 " + marked + " 个，新来的号只白开了 " + useless + " 次（" + stale + " 次中间清空过一个）", was);
    }

    /** 一片箱子走不过去：不能一个个去撞。路通了要接着搬；一直不通，最后要挨个试过、说清楚。 */
    static void wall(int runs) {
        int was = bad;
        long tries = 0, trips = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            boolean opens = i % 2 == 0;
            f.wallFrom = 4;
            f.wallTo = 24;
            f.wallUntil = opens ? 6000 + i * 100L : Long.MAX_VALUE;
            Server s = FlowTest.make(new Random(i), f, 30);
            for (Chest c : s.src) for (int j = 24; j < 54; j++) s.boxes.get(c.a()).put(j, Game.Kind.EMPTY, 0); // 少放一点，家里放得下
            s.pick(s.home);
            s.mover.session.order(Order.START);
            while (s.now < 400_000 && !said(s, "。共搬 ")) {
                FlowTest.step(s);
                if (s.now == f.wallUntil) {
                    tries += s.walls;
                    trips += s.mover.session.mover.trips() + 1;
                }
            }
            check(said(s, "。共搬 "), "没搬完", s);
            int left = s.src.stream().mapToInt(c -> s.boxes.get(c.a()).boxes()).sum();
            if (opens) check(left == 0, "路通了，还剩 " + left + " 盒没搬", s);
            else {
                check(said(s, "有 20 个箱子一直打不开没搬到"), "没搬到的没说清楚", s);
                check(s.walls >= 40 && s.walls <= 40 + 12 + s.mover.session.mover.trips(), "撞墙 " + s.walls + " 次，" + s.mover.session.mover.trips() + " 趟", s);
            }
            check(s.mover.phone.stream().filter(l -> l.contains("走不过去")).count() == 1, "手机上该说一次 " + s.mover.phone, s);
            check(s.mover.phone.stream().noneMatch(l -> l.matches(".*100\\d{3}.*")), "手机上有坐标 " + s.mover.phone, s);
        }
        check(tries < trips * 4, "路通之前 " + trips + " 趟撞了 " + tries + " 次", FlowTest.make(new Random(1), new Fault(), 1));
        done("20 个箱子走不过去：路通之前平均每趟只多试 " + Math.round(tries * 10.0 / Math.max(1, trips)) / 10.0 + " 次，通了以后全搬完；一直不通的最后说清楚", was);
    }

    /** 地上的盒子：下一趟过来马上就捡；捡不到的试三趟就算了。 */
    static void litter(int runs) {
        int was = bad;
        long most = 0;
        for (int i = 0; i < runs; i++) {
            Server s = roomy(FlowTest.make(new Random(i), new Fault(), 8 + i / 40));
            s.mover.session.order(Order.START);
            go(s, 600 + i * 17L);
            if (said(s, "。共搬 ")) continue;
            s.ground.add(new FlowTest.Item(999_999, new Pos(100_010, 64, 3), s.now));
            s.total++;
            int trip = s.mover.session.mover.trips();
            while (!s.ground.isEmpty() && s.now < 60_000 && !said(s, "。共搬 ")) FlowTest.step(s);
            check(s.ground.isEmpty() && s.mover.session.mover.trips() <= trip + 1, "地上那盒等了 " + (s.mover.session.mover.trips() - trip) + " 趟才捡", s);
            go(s, 200);
            check(said(s, "从地上捡了 1 盒"), "捡到了没说", s);
            most = Math.max(most, s.mover.session.mover.trips() - trip);
        }
        done("地上的盒子当趟、最多下一趟就捡起来，捡到会说（" + runs + " 次）", was);
    }

    /** 一晚上什么都可能发生：来人、打人、怪、末影螨、掉线、退回、打不开、路上堵。退了就重开，一直到搬完。 */
    static int from;

    static void night(int runs) {
        Map<String, Integer> why = new TreeMap<>();
        int was = bad, quits = 0, visits = 0, slain = 0, trips = 0, wasted = 0, stolen = 0, helped = 0, restarts = 0;
        for (int i = from; i < from + runs; i++) {
            Fault f = new Fault();
            Random r = new Random(i * 13L + 5);
            f.visit = 0.0006;
            f.hostile = r.nextInt(3) * 0.5;
            f.mob = 0.0002;
            f.mite = 0.1;
            f.crash = 0;
            f.stall = r.nextInt(2) * 0.002;
            f.clickReject = r.nextInt(3) == 0 ? 0.03 : 0;
            f.ghost = 0.3;
            f.openFail = r.nextInt(3) == 0 ? 0.05 : 0;
            f.direct = r.nextBoolean();
            f.lag = r.nextInt(3) == 0;
            f.far = r.nextInt(3) == 0;
            f.see = r.nextBoolean() ? 90 : 28;
            f.late = r.nextInt(80);
            f.spare = 2;
            Server s = FlowTest.make(new Random(i), f, 3 + i % 4);
            if (f.far) s.mover.cfg.homeRadius = 64;
            int foe = 1 + i % 2, all = s.all();
            s.mover.cfg.quit = s.bot.cfg.quit = i % 3 == 0;
            s.mover.session.order(Order.START);
            long max = 20L * 3600 * 4, down = 0, held = 0;
            Map<Client, Long> waits = new java.util.HashMap<>();
            while (s.now < max) {
                s.mover.cfg.foe = s.bot.cfg.foe = foe;
                if (r.nextDouble() < 0.00003 && s.guest == null) s.guest = "Stranger0"; // 偶尔有人摸到自己家里
                if (s.guest != null && r.nextDouble() < 0.002) s.guest = null;
                if (r.nextDouble() < 0.00008 && s.mover.up && s.bot.up && s.mover.online && s.bot.online && s.mover.lobby == null && s.bot.lobby == null) {
                    // 服务器重启：有时是没断开就被送去排队，有时是断开以后自己连回来
                    int a = 200 + r.nextInt(4000), b = 200 + r.nextInt(4000);
                    boolean kick = r.nextBoolean();
                    restarts++;
                    for (Client c : r.nextInt(3) == 0 ? List.of(r.nextBoolean() ? s.mover : s.bot) : List.of(s.mover, s.bot)) {
                        long back = s.now + (c == s.mover ? a : b);
                        if (kick) {
                            c.session.left();
                            c.shut();
                            c.online = false;
                        } else c.queue(true);
                        waits.put(c, back);
                    }
                }
                waits.entrySet().removeIf(e -> {
                    if (s.now < e.getValue()) return false;
                    if (e.getKey().up) e.getKey().online = true;
                    e.getKey().queue(false);
                    return true;
                });
                FlowTest.step(s);
                check(s.all() == all, "盒数变了", s);
                if (s.all() != all) return;
                boolean fin = said(s, "。共搬 ");
                if (!s.mover.up && !s.bot.up) {
                    if (fin) break;
                    if (++down < 400 || s.foe != null) continue; // 过一阵、人走了再回来
                    down = 0;
                    quits++;
                    s.guest = null;
                    s.mover.queue(false);
                    s.bot.queue(false);
                    waits.clear();
                    s.mover.reboot();
                    s.bot.reboot();
                    s.mover.press = 60;
                } else if (fin && !s.mover.cfg.quit) break;
                else if (s.mover.up != s.bot.up) {
                    check(++down < 1500, "一个退了，另一个没退", s);
                    if (down >= 1500) return;
                }
                if (s.mover.up && !s.mover.alive && s.mover.session.state() != State.RUNNING && ++held > 200) s.mover.doRespawn();
                if (s.mover.press > 0 && --s.mover.press == 0) {
                    s.mover.session.order(Order.RESUME);
                    if (s.mover.session.state() == State.PAUSED) s.mover.press = 100;
                }
                // 别的原因停下来的：人来看一眼，弄好，点继续
                if (s.mover.up && s.bot.up && s.mover.session.state() == State.PAUSED && !s.mover.session.returning() && s.mover.press == 0 && s.mover.session.parting() == null && waits.isEmpty()) {
                    helped++;
                    if (System.getenv("SHOW") != null && s.mover.session.reason().contains("里没有珍珠")) {
                        System.out.println("---- 第 " + i + " 晚");
                        for (String l : s.log.subList(Math.max(0, s.log.size() - 34), s.log.size())) System.out.println("     " + l);
                    }
                    why.merge(s.mover.session.reason().replaceAll("Stranger\\d+", "某人").replaceAll("\\d+", "#"), 1, Integer::sum);
                    FlowTest.fix(s);
                    s.mover.press = 400;
                }
            }
            check(said(s, "。共搬 "), "一晚上没搬完 " + i, s);
            int left = s.src.stream().mapToInt(c -> s.boxes.get(c.a()).boxes()).sum();
            check(left == 0 || said(s, "没搬到"), "说搬完了，还剩 " + left, s);
            visits += s.visits;
            slain += s.slain;
            wasted += s.wasted;
            stolen += s.stolen + s.lost;
            trips += s.mover.session.mover.trips();
        }
        done("一晚上什么都来（" + runs + " 晚）：来了 " + visits + " 个人，服务器重启 " + restarts + " 次，退了 " + quits + " 次，被打死 " + slain + " 次，白拉 " + wasted + " 次，丢了 " + stolen + " 盒，要人帮忙 " + helped + " 次", was);
        why.forEach((k, v) -> System.out.println("      " + v + " 次：" + k));
    }

    public static void main(String[] args) {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 60;
        if (args.length > 1) { // 只跑一晚上什么都来的那个，从第几晚开始
            from = Integer.parseInt(args[1]);
            night(n);
            System.exit(bad > 0 ? 1 : 0);
        }
        finish(n);
        visitor(n * 2, 1, false);
        visitor(n, 1, true);
        visitor(n, 2, false);
        lastTrip(n * 2);
        guest(n * 2);
        lobby(n * 3);
        waiting(n * 3);
        standing(n * 2);
        regret(n * 2);
        again(n);
        recheck(n);
        full(n);
        wall(Math.max(6, n / 5));
        litter(n);
        night(n * 2);
        System.out.println(bad == 0 ? "全部通过" : "有 " + bad + " 处不对");
        if (bad > 0) System.exit(1);
    }
}
