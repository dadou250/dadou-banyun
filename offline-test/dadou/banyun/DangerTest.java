package dadou.banyun;

import dadou.banyun.FlowTest.Client;
import dadou.banyun.FlowTest.Fault;
import dadou.banyun.FlowTest.Server;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.flow.Game;
import dadou.banyun.flow.MoverFlow.Phase;
import dadou.banyun.flow.Session.State;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * 狩猎别人的基地时会遇到的突发情况，一种一种地演，而且从头到尾没人管：没人补珍珠，没人点继续。
 * 除了 FlowTest 那几条底线，还要看：
 *   1. 被人打了，多久才走
 *   2. 人死着的时候有没有把珍珠拉掉（拉掉了就再也回不了家）
 *   3. 床没了还自杀的有没有
 *   4. 该自己接着跑的，有没有自己接着跑
 *   5. 停下来的时候，手机上有没有收到
 */
public final class DangerTest {
    interface Set {
        void set(Fault f, Random r);
    }

    static final class Out {
        boolean done;
        String why = "";
        long ticks;
        /** 放满了停下来的；停之前跑完过至少一趟的，和这里面提前说过的；说过、结果还是全放下了的。 */
        int full, could, told, wrong;
        int spawned, bites, swatted;
        int trips, moved, total, lost, stolen, wasted, strays, slain, slainHome, longest, crashes, phones, behind;
    }

    /** 正在跑的这一遍的日志，出错时好打出来。 */
    static List<String> log = List.of();

    static Out run(long seed, Fault f, int chests, boolean print) {
        Random r = new Random(seed * 31 + 7);
        Server s = FlowTest.make(new Random(seed), f, chests);
        log = s.log;
        s.strictDeath = f.throwFail == 0;
        s.mover.cfg.hide = 1;
        s.mover.cfg.pearlFirst = s.bot.cfg.pearlFirst = seed % 6 != 5;
        if (f.odd) {
            var c = s.mover.cfg;
            c.blood = r.nextInt(4) == 0 ? 0 : r.nextInt(19);
            c.hide = 1 + r.nextInt(3);
            c.tries = 1 + r.nextInt(6);
            c.bed = r.nextBoolean();
            c.stay = r.nextBoolean();
            c.fetch = r.nextBoolean();
            c.stock = r.nextInt(20);
            c.rejoin = r.nextInt(4) != 0;
            s.bot.cfg.rejoin = r.nextInt(4) != 0;
            c.useEnder = r.nextInt(4) != 0;
            c.stayAtEnd = r.nextBoolean();
            c.recheck = r.nextInt(4) != 0;
            c.swat = r.nextInt(4) != 0;
            c.inOrder = r.nextInt(4) != 0;
        }
        Out o = new Out();
        o.total = s.all();
        s.mover.session.order(Order.START);
        Map<Client, Long> back = new LinkedHashMap<>();
        long max = 20L * 3600 * 5;
        int still = 0, stay = 0;
        while (s.now < max) {
            FlowTest.step(s);
            if (s.all() != o.total) throw new AssertionError("潜影盒数量不对 " + o.total + " → " + s.all());
            State a = s.mover.session.state(), b = s.bot.session.state();
            // 掉线、崩掉
            for (Client c : List.of(s.mover, s.bot)) {
                if (back.containsKey(c)) {
                    if (s.now < back.get(c)) continue;
                    back.remove(c);
                    if (!c.up) {
                        c.reboot();
                        // 重开的那个要自己按一下 F8；珍珠号不用
                        if (c == s.mover) c.press = 60;
                    } else {
                        c.online = true;
                        c.busyUntil = s.now + 20 + r.nextInt(60);
                    }
                } else if (a == State.RUNNING && r.nextDouble() < f.crash) {
                    o.crashes++;
                    c.session.left();
                    c.shut();
                    c.online = false;
                    back.put(c, s.now + 100 + r.nextInt(r.nextInt(3) == 0 ? 6000 : 600));
                } else if (a == State.RUNNING && r.nextDouble() < f.dead) {
                    o.crashes++;
                    c.crash();
                    back.put(c, s.now + 600 + r.nextInt(3000));
                }
                if (c.press > 0 && --c.press == 0) {
                    c.session.order(Order.RESUME);
                    if (c.session.state() == State.PAUSED) c.press = 200; // 另一个号还没好，过一会儿再按
                }
            }
            // 停着等的时候要隔一阵挥一下手，不然会因为挂机被踢
            for (Client c : List.of(s.mover, s.bot)) {
                c.parked = c.session.state() == State.PAUSED && c.online && c.up && c.alive && s.now >= c.busyUntil ? c.parked + 1 : 0;
                if (c.parked > 1300 && s.now - c.waved > 1300) throw new AssertionError(c.name + " 停着等了 " + c.parked + " 刻，一下手都没挥");
            }
            if (a == State.IDLE && b == State.IDLE && back.isEmpty()) {
                if (s.log.stream().anyMatch(l -> l.contains("共搬"))) {
                    o.done = true;
                    break;
                }
                o.why = "两边都没在跑";
                if (++still > 400) break;
                continue;
            }
            // 床没了，站在原地等人来弄：过两分钟人来了，在旁边放一张新的
            stay = s.mover.session.mover.phase() == Phase.STAY ? stay + 1 : 0;
            if (stay == 2400) {
                if (f.alone) {
                    o.why = "在原地等床";
                    break;
                }
                FlowTest.Rest n = new FlowTest.Rest(new Pos(100_004, 64, 9 + s.beds.size() * 3));
                if (f.anchor) n.charge = 4;
                s.beds.add(n);
            }
            boolean waiting = s.mover.session.returning() || !back.isEmpty() || s.mover.press > 0 || s.bot.press > 0;
            still = (a == State.PAUSED || b == State.PAUSED) && !waiting ? still + 1 : 0;
            if (still > 1200) {
                o.why = s.mover.session.reason().isEmpty() ? s.bot.session.reason() : s.mover.session.reason();
                break;
            }
        }
        o.ticks = s.now;
        o.trips = s.mover.session.mover.trips();
        o.moved = s.mover.session.mover.moved();
        o.lost = s.lost;
        o.stolen = s.stolen;
        o.wasted = s.wasted;
        o.spawned = s.spawned;
        o.bites = s.bites;
        o.swatted = s.swatted;
        o.strays = s.strays;
        o.slain = s.slain;
        o.slainHome = s.slainHome;
        o.longest = s.longest;
        o.behind = o.done && s.mover.cfg.fetch ? (int) s.ground.stream().filter(i -> i.at().x() > 50_000).count() : 0;
        o.phones = s.mover.phone.size() + s.bot.phone.size();
        boolean told = s.mover.phone.stream().anyMatch(l -> l.contains("快放满"));
        if (o.why.contains("都满了")) {
            o.full = 1;
            if (o.trips > 0) {
                o.could = 1;
                o.told = told ? 1 : 0;
            }
        } else if (o.done && told) o.wrong = 1;
        if (!o.done && o.why.isEmpty()) o.why = "超时：" + s.mover.session.doing() + " | " + s.bot.session.doing();
        // 停下来的话，手机上一定要有。两个号的游戏一起崩了，那谁也发不出来
        if (o.phones == 0 && o.crashes < 2) throw new AssertionError("停了或者搬完了，手机上什么都没收到：" + o.why);
        if (print) for (String l : s.log.subList(Math.max(0, s.log.size() - 260), s.log.size())) System.out.println("   " + l);
        return o;
    }

    /**
     * 床没了，自杀或者被打死以后复活到了别处，正好在这前后有一个号掉线：回来以后要能自己把人拉回家，再停下来说床没了，
     * 不能一直傻等。掉线的时刻从死之前一点点挪到拉回家以后。
     */
    static int limbo(int runs) {
        int bad = 0;
        for (int i = 0; i < runs; i++) {
            Fault f = new Fault();
            f.direct = i % 3 != 0;
            Server s = FlowTest.make(new Random(9000 + i), f, 4);
            boolean killed = i % 2 == 0;
            Client who = i / 2 % 2 == 0 ? s.bot : s.mover;
            s.mover.session.order(Order.START);
            while (s.mover.session.mover.phase() != (killed ? Phase.LOAD : Phase.KILL) && s.now < 20_000) FlowTest.step(s);
            for (int t = 0; t < 40; t++) if (killed) FlowTest.step(s);
            for (FlowTest.Rest b : s.beds) b.gone = true;
            if (killed) s.mover.hit(100, "", "被末地水晶炸了");
            for (int t = i / 4 % 130; t > 0; t--) FlowTest.step(s);
            who.session.left();
            who.shut();
            who.online = false;
            for (int t = 100 + i % 7 * 100; t > 0; t--) FlowTest.step(s);
            who.online = true;
            who.busyUntil = s.now + 30;
            long end = s.now + 12_000;
            Client m = s.mover;
            while (s.now < end && !(m.session.state() == State.PAUSED && !m.session.returning())) FlowTest.step(s);
            if (m.session.state() != State.PAUSED || m.session.returning() || Server.away(m) || !m.session.reason().contains("床") || s.wasted > 0) {
                bad++;
                System.out.println("床没了又掉线，第 " + i + " 次：" + m.session.doing() + "，人在" + (Server.away(m) ? "外面" : "家") + "，白拉 " + s.wasted);
                if (bad == 1) s.log.forEach(l -> System.out.println("   " + l));
            }
        }
        System.out.println("床没了又掉线：试了 " + runs + " 次，" + (bad == 0 ? "都自己回到了家，停下来说清楚" : bad + " 次不对"));
        return bad;
    }

    public static void main(String[] args) {
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 40;
        int from = Integer.getInteger("from", 5000);
        String only = System.getProperty("only", "");
        Map<String, Set> cases = new LinkedHashMap<>();
        cases.put("什么事都没有", (f, r) -> { });
        cases.put("2 偶尔有人来打", (f, r) -> { f.visit = 0.0003; f.hostile = 1; });
        cases.put("2 老有人来打", (f, r) -> { f.visit = 0.002; f.hostile = 1; });
        cases.put("2 来的人一下就能打死", (f, r) -> { f.visit = 0.0005; f.hostile = 1; f.deadly = 1; });
        cases.put("7 床会被拆，旁边有备用的", (f, r) -> { f.bedBreak = 0.0002; f.spare = 3; });
        cases.put("7 床会被拆，没有备用的", (f, r) -> f.bedBreak = 0.0002);
        cases.put("8 一开始床边有岩浆", (f, r) -> f.trapFor = 2000 + r.nextInt(6000));
        cases.put("8 一开始床边有岩浆，有备用的", (f, r) -> { f.trapFor = 2000 + r.nextInt(6000); f.spare = 1; });
        cases.put("9 重生锚，旁边有萤石", (f, r) -> { f.anchor = true; f.charge = 1 + r.nextInt(4); f.glow = 40; });
        cases.put("9 重生锚，没有萤石", (f, r) -> { f.anchor = true; f.charge = 1 + r.nextInt(4); });
        cases.put("9 重生锚，没有萤石，有备用的", (f, r) -> { f.anchor = true; f.charge = 1; f.spare = 2; });
        cases.put("13 箱子会被炸，盒子掉一地", (f, r) -> f.blast = 0.0003);
        cases.put("15 老被怪打", (f, r) -> f.mob = 0.001);
        cases.put("15 苦力怕", (f, r) -> f.creeper = 0.0003);
        cases.put("末影螨，和真的一样多", (f, r) -> f.mite = 0.05);
        cases.put("末影螨特别多", (f, r) -> f.mite = 0.5);
        cases.put("末影螨特别多，一半打不着", (f, r) -> { f.mite = 0.5; f.shy = 0.5; });
        cases.put("末影螨、怪、退回、打不开", (f, r) -> { f.mite = 0.3; f.mob = 0.0004; f.clickReject = 0.05; f.ghost = 0.3; f.openFail = 0.1; f.lag = true; });
        cases.put("16 会突然死掉", (f, r) -> f.burst = 0.0002);
        cases.put("17 会被方块围住", (f, r) -> f.cage = 0.0002);
        cases.put("21 珍珠很少", (f, r) -> f.fewPearls = true);
        cases.put("21 家里快放满", (f, r) -> f.tight = true);
        cases.put("22 老掉线", (f, r) -> f.crash = 0.0003);
        cases.put("22 老掉线，只用直连", (f, r) -> { f.crash = 0.0003; f.direct = true; });
        cases.put("24 服务器老卡，点击常退回", (f, r) -> { f.lag = true; f.clickReject = 0.05; f.ghost = 0.3; });
        cases.put("25 游戏会崩，只用直连", (f, r) -> { f.dead = 0.0002; f.direct = true; });
        cases.put("全部一起来", (f, r) -> {
            f.visit = 0.0002; f.hostile = 0.5; f.deadly = 0.3; f.bedBreak = 0.00005; f.spare = 3; f.blast = 0.00005; f.mob = 0.0002; f.creeper = 0.00005;
            f.burst = 0.00003; f.cage = 0.00003; f.crash = 0.0001; f.dead = 0.00003; f.direct = r.nextBoolean(); f.lag = true; f.clickReject = 0.03; f.ghost = 0.3; f.openFail = 0.03;
        });
        cases.put("全部一起来，设置也乱改", (f, r) -> {
            cases.get("全部一起来").set(f, r);
            f.odd = true;
            f.mite = r.nextInt(3) * 0.2;
            f.shy = r.nextInt(2) * 0.3;
            f.bedBreak = 0.0001; f.spare = r.nextInt(3); f.anchor = r.nextInt(3) == 0; f.charge = 1 + r.nextInt(4); f.glow = r.nextInt(2) * 30;
        });
        boolean bad = (only.isEmpty() || only.equals("limbo")) && limbo(Math.max(520, runs * 4)) > 0;
        for (var e : cases.entrySet()) {
            if (!e.getKey().contains(only)) continue;
            int done = 0;
            long ticks = 0;
            Out all = new Out();
            Map<String, Integer> why = new TreeMap<>();
            for (int i = 0; i < runs; i++) {
                long seed = from + i;
                Fault f = new Fault();
                e.getValue().set(f, new Random(seed));
                Out o;
                try {
                    o = run(seed, f, 1 + i % 6, args.length > 1);
                } catch (AssertionError | RuntimeException x) {
                    System.out.println("【" + e.getKey() + "】种子 " + seed + "：" + x);
                    if (!(x instanceof AssertionError)) x.printStackTrace(System.out);
                    if (args.length > 1) for (String l : log.subList(Math.max(0, log.size() - 260), log.size())) System.out.println("   " + l);
                    bad = true;
                    continue;
                }
                if (o.done) done++;
                else why.merge(o.why.replaceAll("Stranger\\d+", "某人").replaceAll("\\d+", "#"), 1, Integer::sum);
                if (o.why.startsWith("超时")) {
                    bad = true;
                    System.out.println("【" + e.getKey() + "】种子 " + seed + "：" + o.why);
                }
                ticks += o.ticks;
                all.trips += o.trips;
                all.lost += o.lost;
                all.stolen += o.stolen;
                all.wasted += o.wasted;
                all.spawned += o.spawned;
                all.bites += o.bites;
                all.swatted += o.swatted;
                all.strays += o.strays;
                all.slain += o.slain;
                all.slainHome += o.slainHome;
                all.crashes += o.crashes;
                all.behind += o.behind;
                if (o.behind > 0) {
                    bad = true;
                    System.out.println("【" + e.getKey() + "】种子 " + seed + "：收工了，地上还有 " + o.behind + " 盒");
                }
                all.phones += o.phones;
                all.full += o.full;
                all.could += o.could;
                all.told += o.told;
                all.wrong += o.wrong;
                all.longest = Math.max(all.longest, o.longest);
            }
            System.out.printf("%s：自己搬完 %d/%d，%d 趟，每趟 %.0f 秒%s%s%s%s%s%s%s，手机 %d 条%n", e.getKey(), done, runs, all.trips, ticks / 20.0 / Math.max(1, all.trips),
                all.slain > 0 ? "，死 " + all.slain + " 次" + (all.slainHome > 0 ? "（家里 " + all.slainHome + "）" : "") : "", all.wasted > 0 ? "，白拉 " + all.wasted + " 次" : "",
                all.strays > 0 ? "，复活到别处 " + all.strays + " 次" : "", (all.lost > 0 ? "，烂在地上 " + all.lost + " 盒" : "") + (all.behind > 0 ? "，收工时地上还有 " + all.behind + " 盒" : ""), all.stolen > 0 ? "，被拿走 " + all.stolen + " 盒" : "",
                all.crashes > 0 ? "，掉线 " + all.crashes + " 次" : "", all.longest > 0 ? "，被打以后最久 " + all.longest / 20.0 + " 秒才走" : "", all.phones);
            if (all.spawned > 0) System.out.println("      末影螨冒出来 " + all.spawned + " 只，打死 " + all.swatted + " 只，被咬 " + all.bites + " 口");
            why.forEach((k, v) -> System.out.println("      停 " + v + " 次：" + k));
            if (all.full > 0) System.out.println("      放满了停下来 " + all.full + " 次，其中跑完过一趟以上的 " + all.could + " 次，提前说过的 " + all.told + " 次；说过快满了、结果全放下了的 " + all.wrong + " 次");
        }
        System.out.println(bad ? "有问题要修" : "没有卡死，盒数都对得上");
        if (bad) System.exit(1);
    }
}
