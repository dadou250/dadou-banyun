package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 挂机那几样的离线测试：受伤的记录、一趟的小结、走之前的检查。 */
public final class NightTest {
    private static int bad, all;

    private static void check(boolean ok, String what) {
        all++;
        if (!ok && ++bad <= 20) System.out.println("  不对：" + what);
    }

    private static void eq(Object got, Object want, String what) {
        check(String.valueOf(got).equals(String.valueOf(want)), what + "：该是 " + want + "，得到 " + got);
    }

    public static void main(String[] a) {
        int n = a.length > 0 ? Integer.parseInt(a[0]) : 2000;
        wounds();
        stories(new Random(5), n);
        names();
        trip();
        ready();
        System.out.println(bad == 0 ? "全部通过，一共查了 " + all + " 处" : "有 " + bad + " 处不对，一共查了 " + all + " 处");
        System.exit(bad == 0 ? 0 : 1);
    }

    private static Wounds.Hurt go(Wounds w, float hp, float gold, String hit, long now) {
        return w.tick(hp, gold, hit, () -> "正在落地补烟花", () -> "身边有火或者岩浆", now);
    }

    private static void wounds() {
        // 站在火里：半秒一下，烧六下，每下晚一刻才看到血少了
        Wounds w = new Wounds();
        long t = 1000;
        go(w, 20, 0, "", t);
        float hp = 20;
        for (int i = 0; i < 6; i++) {
            check(go(w, hp, 0, "火", t += 50) == null, "还在挨打就说完了");
            hp -= 1.4f;
            for (int k = 0; k < 9; k++) check(go(w, hp, 0, "", t += 50) == null, "还在挨打就说完了");
        }
        Wounds.Hurt h = null;
        int more = 0;
        while (h == null && more++ < 200) h = go(w, Math.min(20, hp += 0.02f), 0, "", t += 50);
        check(h != null, "挨完打了却没有结果");
        if (h != null) {
            check(Math.abs(h.lost() - 8.4) < 0.01, "掉血算错了：" + h.lost());
            check(Math.abs(h.low() - 11.6) < 0.05, "最低血算错了：" + h.low());
            eq(h.say(), "火 6 下，一共掉了 8.4 点，血 20 → 11.6，前后 2.5 秒。那时候正在落地补烟花，身边有火或者岩浆", "写成的话");
            check(more < 70, "过了太久才说完");
        }
        check(w.recent(10_000, t) != null && w.recent(1000, t + 60_000) == null, "最近受过的伤");
        // 金苹果的黄血到点没掉：没挨打，什么都不该记
        w = new Wounds();
        for (int i = 0; i < 400; i++) check(go(w, 20, i < 100 ? 16 : 0, "", i * 50L) == null, "黄血到点了，当成受伤");
        // 挨了一下，掉的是黄血；两秒后黄血到点全没了，只能算那一下
        w = new Wounds();
        h = null;
        for (int i = 0; i < 200; i++) {
            Wounds.Hurt q = go(w, 20, i < 20 ? 16 : i < 60 ? 13 : 0, i == 20 ? "撞墙" : "", 1000 + i * 50L);
            if (q != null) h = q;
        }
        check(h != null && Math.abs(h.lost() - 3) < 0.01, "黄血挨了一下，算成 " + (h == null ? "没有" : h.lost()));
        // 擦破一点皮不写
        w = new Wounds();
        for (int i = 0; i < 200; i++) check(go(w, i < 20 ? 20 : 19.6f, 0, i == 20 ? "撞墙" : "", i * 50L) == null, "擦破一点皮也写了");
        // 正挨着打就掉线了
        w = new Wounds();
        go(w, 20, 0, "", 0);
        go(w, 20, 0, "火", 50);
        go(w, 14, 0, "", 100);
        h = w.leave();
        check(h != null && h.low() == 14 && Math.abs(h.lost() - 6) < 0.01, "掉线的时候没有把伤算完");
        check(w.leave() == null, "同一回伤说了两遍");
        for (int i = 0; i < 100; i++) check(go(w, 8, 0, "", 10_000 + i * 50L) == null, "回来的时候血不一样，当成又挨打了");
    }

    /** 随便挨打，掉的总数要对得上。 */
    private static void stories(Random g, int n) {
        for (int s = 0; s < n; s++) {
            Wounds w = new Wounds();
            double hp = 20, gold = g.nextInt(3) == 0 ? 16 : 0, sum = 0, got = 0;
            long t = 0;
            go(w, (float) hp, (float) gold, "", t);
            int wait = 0;
            double due = 0;
            for (int i = 0; i < 1200; i++) {
                String hit = "";
                if (wait-- <= 0 && i < 1000 && g.nextInt(12) == 0) {
                    hit = g.nextBoolean() ? "火" : "被猪灵打";
                    due = 1 + g.nextInt(3);
                    wait = 10;
                }
                Wounds.Hurt h = null;
                if (hit.isEmpty() && due > 0) { // 晚一刻才看到血少了
                    double d = Math.min(gold, due);
                    gold -= d;
                    hp -= due - d;
                    sum += due;
                    due = 0;
                } else if (hit.isEmpty() && hp < 6) hp = 20; // 吃了东西，血又满了
                h = go(w, (float) hp, (float) gold, hit, t += 50);
                if (h != null) got += h.lost();
            }
            check(Math.abs(got - sum) < 0.01, "一共掉了 " + sum + "，记下来的是 " + got);
        }
    }

    private static void names() {
        eq(Wounds.name("in_fire", "", false), "火", "火");
        eq(Wounds.name("mob_attack", "猪灵", false), "被猪灵打", "怪打的");
        eq(Wounds.name("player_attack", "abc", true), "被玩家 abc打", "人打的");
        eq(Wounds.name("fireball", "恶魂", false), "恶魂的火球", "火球");
        eq(Wounds.name("fireball", "", false), "火球", "不知道谁的火球");
        eq(Wounds.name("arrow", "骷髅", false), "被骷髅射中", "箭");
        eq(Wounds.name("something_new", "", false), "something_new", "没见过的");
    }

    private static void trip() {
        Trip t = new Trip();
        long now = 1_000_000;
        t.start(now, 2, 2);
        check(t.say(now + 5000).isEmpty(), "刚走开就要说");
        double x = 0;
        int rockets = 1200, stuck = 2, saved = 2;
        for (int i = 0; i < 25_020; i++) { // 快七个小时，一秒 20 格
            now += 1000;
            x += 20;
            if (i % 3 == 0) rockets--;
            if (rockets < 20) rockets += 1200;
            if (i == 5000 || i == 9000) {
                stuck++;
                saved++;
            }
            if (i == 12_000) {
                t.left("Proxy shutting down.", now);
                now += 300_000;
                x += 0;
                t.back(now);
            }
            t.second(true, x, 0, rockets, stuck, saved, now);
        }
        t.found(false);
        t.hurt(new Wounds.Hurt(0, 0, java.util.Map.of("火", 6), 8.7, 20, 11.3f, "正在落地补烟花", ""));
        t.hurt(new Wounds.Hurt(0, 0, java.util.Map.of("撞墙", 1), 2, 20, 18f, "正在飞", ""));
        t.left("血少，自己下线了", now);
        now += 8_160_000;
        List<String> l = t.say(now);
        eq(l.size(), 4, "几句话");
        if (l.size() == 4) {
            eq(l.get(0), "你走开的 9 小时 18 分钟里，飞了 6 小时 57 分钟，50.0 万格，用了 8332 个烟花，补了 6 次。", "第一句");
            eq(l.get(1), "卡住 2 次，都自己救回来了。掉线 2 次，一共在外面 2 小时 21 分钟，最后一次是因为：血少，自己下线了。", "第二句");
            eq(l.get(2), "伤得最重的一次：火 6 下，一共掉了 8.7 点，血 20 → 11.3。那时候正在落地补烟花。", "第三句");
            eq(l.get(3), "找到 1 个可疑的地方，都在本子里。", "第四句");
        }
        for (String s : l) check(!s.matches(".*-?\\d{4,}\\s*[,，]\\s*-?\\d{4,}.*"), "小结里写了坐标");
        // 你一碰键盘就从头数。这时候还没连回来，外面的时间从这会儿算起
        t.start(now, stuck, saved);
        check(t.say(now + 700_000).isEmpty(), "没怎么飞也要说");
        t.back(now + 60_000);
        for (int i = 0; i < 700; i++) t.second(true, x += 20, 0, 500, stuck, saved, now + 60_000 + i * 1000L);
        l = t.say(now + 760_000);
        check(l.size() == 3 && l.get(1).equals("没有卡住过。"), "第二趟的小结：" + l);
        // 传送、穿门不算路程；站着不飞的时间不算
        t = new Trip();
        t.start(0, 0, 0);
        for (int i = 0; i < 1000; i++) t.second(i < 400, i < 200 ? i * 10 : 100_000 + i * 10, 0, 10, 0, 0, i * 1000L);
        check(t.flew() <= 401_000 && t.flew() >= 398_000, "飞的时间不对：" + t.flew());
        check(t.say(1_000_000).getFirst().contains("3980 格"), "传送的那一下算进路程了：" + t.say(1_000_000));
    }

    private static void ready() {
        List<Ready.Item> l = Ready.look(new Ready.State(true, true, true, 11.5f, true, true, true, true));
        check(l.size() == 6 && l.stream().allMatch(Ready.Item::ok), "都开着却说有没开的");
        check(l.get(1).say().contains("11.5"), "没写血少到多少");
        l = Ready.look(new Ready.State(true, false, false, 0, false, false, false, false));
        check(l.size() == 6 && l.stream().noneMatch(Ready.Item::ok), "都没开却说开着");
        eq(l.stream().filter(Ready.Item::must).count(), 4, "要提醒的有几样");
        l = Ready.look(new Ready.State(true, true, true, Ready.SOME, false, true, true, true));
        check(l.size() == 6 && l.stream().allMatch(Ready.Item::ok) && l.stream().noneMatch(i -> i.say().contains("1000")), "别的功能会下线，却写了一个假的数字");
        l = Ready.look(new Ready.State(false, true, null, -1, false, null, null, null));
        eq(l.size(), 1, "都不知道的时候只说手机");
        l = Ready.look(new Ready.State(false, true, false, -1, false, null, null, null));
        check(l.getFirst().say().contains("Meteor") && !l.getFirst().say().contains("RusherHack"), "没装 RusherHack 却叫人去开它");
        List<String> no = new ArrayList<>();
        for (Ready.Item i : l) no.add(i.say());
        for (String s : no) check(s.endsWith("。"), "少了句号：" + s);
    }
}
