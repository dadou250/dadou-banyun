package dadou.banyun.hunt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 狩猎这一半的离线测试：门、牌子、本子、两个窗口一起写、地形年代、手机上发什么。 */
public final class HuntTest {
    private static int bad, all;

    private static void check(boolean ok, String what) {
        all++;
        if (ok) return;
        if (++bad <= 30) System.out.println("  不对：" + what);
    }

    private static void eq(Object got, Object want, String what) {
        check(String.valueOf(got).equals(String.valueOf(want)), what + "：该是 " + want + "，得到 " + got);
    }

    public static void main(String[] a) throws Exception {
        int n = a.length > 0 ? Integer.parseInt(a[0]) : 300;
        long seed = a.length > 1 ? Long.parseLong(a[1]) : 20261229;
        run("牌子是哪年的", HuntTest::signs);
        run("牌子上的坐标", HuntTest::spots);
        run("换算和配对", () -> gates(new Random(seed), n * 50));
        run("地形是哪年的", () -> ages(new Random(seed)));
        run("新老地形挨着", () -> borders(new Random(seed), n / 3 + 1));
        run("公路", () -> roads(new Random(seed), n * 2));
        run("拆掉的门", () -> frames(new Random(seed), n * 4));
        run("跨区块的门", () -> across(new Random(seed), n));
        run("乱七八糟的洞穴里不会认出门", () -> noise(new Random(seed), n / 10 + 2));
        run("天然长得像门的", HuntTest::edges);
        run("门边上挖过的", () -> dug(new Random(seed), n));
        run("刚生成的地", () -> fresh(new Random(seed), n));
        run("新地里的零头不记，要紧的留着", HuntTest::scraps);
        run("只看到一半的门", () -> partly(new Random(seed), n));
        run("以前记错的会划掉", HuntTest::undo);
        run("等看全了再说", HuntTest::settle);
        run("两个窗口写同一本", () -> pair(new Random(seed), n));
        run("本子坏了一行也能读", () -> broken(new Random(seed)));
        run("手机上不写坐标", () -> phone(new Random(seed), n * 10));
        run("东西快用完了", HuntTest::supplies);
        run("卡住没有", () -> still(new Random(seed), n));
        run("方向和远近", HuntTest::where);
        System.out.println(bad == 0 ? "全部通过，一共查了 " + all + " 处" : "有 " + bad + " 处不对，一共查了 " + all + " 处");
        System.exit(bad == 0 ? 0 : 1);
    }

    private interface Test {
        void go() throws Exception;
    }

    private static void run(String name, Test t) throws Exception {
        int b = bad, c = all;
        long s = System.nanoTime();
        t.go();
        System.out.printf("%s %s：%d 处，%.1f 秒%n", bad == b ? "通过" : "没过", name, all - c, (System.nanoTime() - s) / 1e9);
    }

    // ------------------------------------------------------------------ 牌子

    private static Slate.Era era(String text, String back, boolean wrapped, String block, boolean painted, Age land, boolean tb) {
        return Slate.read(new Slate.Raw(List.of(text, "", "", ""), List.of(back, "", "", ""), wrapped, Slate.wood(block), painted, land, tb)).era();
    }

    private static void signs() {
        Object[][] t = {
            // 字、背面、包没包、哪种牌子、染没染、地形、是不是 2b2t、该是哪个时候的
            {"hello", "", true, "oak_sign", false, Age.FIRST, true, Slate.Era.MIDDLE},
            {"hello", "", true, "oak_wall_sign", false, Age.THIRD, true, Slate.Era.MIDDLE},
            {"hello", "", true, "oak_sign", true, Age.SECOND, true, Slate.Era.MIDDLE}, // 老牌子后来被人染了色
            {"hello", "", false, "oak_sign", false, Age.FIRST, true, Slate.Era.LIKELY},
            {"12/3/2012", "", false, "oak_sign", false, Age.FIRST, true, Slate.Era.OLD},
            {"built 2013", "", false, "oak_sign", false, Age.UNKNOWN, true, Slate.Era.OLD},
            {"built 2024", "", false, "oak_sign", false, Age.FIRST, true, Slate.Era.LATE},
            {"hello", "", false, "oak_sign", false, Age.SECOND, true, Slate.Era.LATE},
            {"hello", "", false, "oak_sign", false, Age.OLD, true, Slate.Era.UNSURE},
            {"hello", "", false, "oak_sign", false, Age.UNKNOWN, true, Slate.Era.UNSURE},
            {"hello", "", false, "oak_sign", false, Age.THIRD, true, Slate.Era.LATE},
            {"hello", "", false, "oak_sign", false, Age.FOURTH, true, Slate.Era.NEW},
            {"hello", "", false, "oak_sign", false, Age.FIFTH, true, Slate.Era.LAST},
            {"hello", "", false, "spruce_sign", false, Age.FIRST, true, Slate.Era.LATE},
            {"hello", "", false, "warped_wall_sign", false, Age.OLD, true, Slate.Era.LATE},
            {"hello", "", false, "cherry_sign", false, Age.FIRST, true, Slate.Era.NEW},
            {"hello", "", false, "oak_hanging_sign", false, Age.FIRST, true, Slate.Era.NEW},
            {"hello", "", false, "pale_oak_wall_hanging_sign", false, Age.FIRST, true, Slate.Era.LAST},
            {"hello", "", false, "pale_oak_sign", false, Age.THIRD, true, Slate.Era.LAST},
            {"hello", "背面", false, "oak_sign", false, Age.THIRD, true, Slate.Era.NEW},
            {"hello", "", false, "oak_sign", true, Age.FIRST, true, Slate.Era.LATE},
            {"", "", false, "oak_sign", false, Age.FIRST, true, Slate.Era.UNSURE},
            {"", "", false, "oak_sign", false, Age.THIRD, true, Slate.Era.LATE},
            {"hello", "", true, "oak_sign", false, Age.FIRST, false, Slate.Era.UNSURE}, // 别的服务器对不上年份
            {"2012", "", false, "oak_sign", false, Age.UNKNOWN, false, Slate.Era.OLD},
        };
        for (Object[] q : t) eq(era((String) q[0], (String) q[1], (boolean) q[2], (String) q[3], (boolean) q[4], (Age) q[5], (boolean) q[6]), q[7], Arrays.toString(q));
        int[][] y = {{2012, 1}, {0, 1}};
        eq(Slate.year("since 2011"), 2011, "年份");
        eq(Slate.year("1/2/15"), 2015, "两位数的年份");
        eq(Slate.year("05.06.2014 hi"), 2014, "点隔开的日期");
        eq(Slate.year("2011 - 2016"), 2016, "写了两个年份看晚的");
        eq(Slate.year("120120"), 0, "不是年份");
        eq(Slate.year("x 2012.5"), 0, "小数不是年份");
        eq(Slate.year("kills: 20130"), 0, "长数字里的不算");
        eq(Slate.read(new Slate.Raw(List.of("§4§lred", "  ", "line 2", ""), List.of(), false, Age.UNKNOWN, false, Age.UNKNOWN, true)).text(), "red line 2", "去掉颜色代码");
    }

    private static void spots() {
        String[][] t = {
            {"-12000 64 35000", "-12000,35000"}, {"x: 1200 z: -3400", "1200,-3400"}, {"base at 100k 200k", "100000,200000"}, {"1,250,000 -3,000", "1250000,-3000"},
            {"X:5000 Y:70 Z:9000", "5000,9000"}, {"(4000, -4000)", "4000,-4000"}, {"12/3/2012", ""}, {"2012 2013", ""}, {"5 diamonds", ""}, {"50 60", ""}, {"pop 1000 people 20", ""},
            {"1000 / 2000", "1000,2000"}, {"-800.5 700.25", "-800,700"}, {"3万 -2万", "30000,-20000"}, {"100% 200%", ""}, {"12:30 500", ""}, {"nether 1500, -900 go", "1500,-900"}, {"a1000 b2000", ""},
            {"1000 5000 2000", ""}, {"40000000 1", ""},
        };
        for (String[] q : t) {
            List<int[]> l = Slate.spots(q[0]);
            eq(l.isEmpty() ? "" : l.getFirst()[0] + "," + l.getFirst()[1], q[1], "「" + q[0] + "」");
        }
    }

    // ------------------------------------------------------------------ 门的另一边

    private static void gates(Random r, int n) {
        eq(Gate.across(Gate.WORLD, -1), -1, "负数往下取整");
        eq(Gate.across(Gate.WORLD, 15), 1, "15 除以 8");
        eq(Gate.across(Gate.NETHER, -10), -80, "乘 8");
        eq(Gate.other(Gate.END), "", "末地没有另一边");
        for (int i = 0; i < n; i++) {
            int x = r.nextInt(400_000) - 200_000, z = r.nextInt(400_000) - 200_000;
            int nx = Gate.across(Gate.WORLD, x), nz = Gate.across(Gate.WORLD, z);
            check(Gate.pair(Gate.WORLD, x, z, nx, nz) == 0, "主世界的门正好对着算出来的那个点");
            check(Gate.pair(Gate.NETHER, nx, nz, x, z) >= 0, "从地狱穿回来也对得上：" + x + "," + z);
            check(Gate.pair(Gate.WORLD, x, z, nx + 17, nz) < 0, "差 17 格就不是一对");
            check(Gate.pair(Gate.NETHER, nx, nz, x + 128 + 8, z) < 0, "差得比 128 格还多就不是一对");
        }
        // 本子里配对：近的那扇优先，自己这边的不算
        Book b = new Book(() -> "t");
        b.add(Gate.NETHER, new Clue("p100,50,100", 100, 50, 100, 1, Thing.GATE, 1, ""));
        b.add(Gate.NETHER, new Clue("p190,50,100", 190, 50, 100, 1, Thing.GATE, 1, ""));
        b.add(Gate.WORLD, new Clue("p800,50,800", 800, 60, 800, 1, Thing.GATE, 1, ""));
        Site s = Gate.match(b, Gate.WORLD, 810, 805);
        check(s != null && s.x() == 100, "配到近的那扇");
        check(Gate.match(b, Gate.WORLD, 5000, 5000) == null, "远的配不上");
        check(Gate.match(b, Gate.NETHER, 101, 99) != null, "反过来也配得上");
    }

    // ------------------------------------------------------------------ 地形

    private static void ages(Random r) {
        eq(Age.world(126, 396, 2000, 7000), Age.THIRD, "新地形");
        eq(Age.world(0, 600, 1400, 8800), Age.SECOND, "1.8 到 1.12");
        eq(Age.world(0, 600, 0, 9600), Age.FIRST, "1.7");
        eq(Age.world(0, 600, 90, 9600), Age.OLD, "分不清前后");
        eq(Age.world(0, 10, 0, 9000), Age.UNKNOWN, "被挖空了");
        eq(Age.world(3, 1, 0, 9000), Age.UNKNOWN, "全是水");
        eq(Age.world(9, 700, 0, 9000), Age.FIRST, "老地形里有人放了几块深板岩");
        eq(Age.nether(35, 0, 14000), Age.THIRD, "新地狱");
        eq(Age.nether(0, 300, 14000), Age.OLD, "老地狱里有人铺了黑石路");
        eq(Age.nether(0, 6000, 5000), Age.UNKNOWN, "玄武岩三角洲");
        eq(Age.nether(2, 0, 14000), Age.UNKNOWN, "说不准");
        int[] o = near(8, 0, 0, 0), l = near(0, 0, 0, 8);
        eq(Age.settle(Age.UNKNOWN, Gate.WORLD, o), Age.OLD, "看不准听四周");
        eq(Age.settle(Age.UNKNOWN, Gate.WORLD, l), Age.THIRD, "看不准听四周");
        eq(Age.settle(Age.UNKNOWN, Gate.WORLD, near(4, 0, 0, 4)), Age.UNKNOWN, "四周也不一样");
        eq(Age.settle(Age.SECOND, Gate.WORLD, near(5, 0, 0, 3)), Age.FIRST, "新地形漏过来的石头");
        eq(Age.settle(Age.SECOND, Gate.WORLD, near(0, 5, 0, 3)), Age.SECOND, "真的是 1.8 以后的");
        eq(Age.settle(Age.SECOND, Gate.WORLD, near(2, 2, 0, 4)), Age.OLD, "说不准就只说是老的");
        eq(Age.settle(Age.SECOND, Gate.WORLD, near(3, 5, 0, 0)), Age.SECOND, "旁边没有新地形，不会漏");
        eq(Age.settle(Age.OLD, Gate.NETHER, near(0, 0, 1, 7)), Age.UNKNOWN, "地狱里碰巧没有金矿的新区块");
        eq(Age.settle(Age.OLD, Gate.NETHER, near(0, 0, 8, 0)), Age.OLD, "真的老地狱");
        eq(Age.say(List.of(Age.FIFTH), true), "这里的地形是 2025 年 6 月以后才生成的，基地不会比它更早", "说法");
        eq(Age.say(List.of(Age.FIRST, Age.OLD), true), "这里的地形是 2015 年以前生成的，可能是很老的基地", "说法");
        eq(Age.say(List.of(Age.SECOND, Age.THIRD), true), "新老地形都有，最老的是 2015 到 2023 年，最新的是 2023 年 8 月以后生成的", "说法");
        eq(Age.say(List.of(Age.THIRD, Age.FIFTH), true), "这里的地形都是 2023 年 8 月以后才生成的，基地不会比它更早", "说法");
        eq(Age.say(List.of(Age.UNKNOWN), true), "", "看不出来就不说");
    }

    private static int[] near(int first, int second, int old, int third) {
        int[] n = new int[Age.values().length];
        n[Age.FIRST.ordinal()] = first;
        n[Age.SECOND.ordinal()] = second;
        n[Age.OLD.ordinal()] = old;
        n[Age.THIRD.ordinal()] = third;
        return n;
    }

    private static Sheet sheet(String dim, int cx, int cz, Age age, long at) {
        Sheet s = new Sheet(new Raw(dim, cx, cz, at), dim.equals(Gate.WORLD) ? -64 : 0, dim.equals(Gate.WORLD) ? 24 : 16, at);
        for (int i = 0; i < (dim.equals(Gate.WORLD) ? 24 : 16); i++) s.whole(i, Frames.SOLID);
        s.age = age;
        return s;
    }

    /** 老地形里的新方块算人放的，但是挨着新地形的那一圈不算；新建筑、老建筑各归各的地形。 */
    private static void borders(Random r, int rounds) {
        Atlas atlas = Atlas.get();
        int moss = atlas.id("moss_block"), black = atlas.id("blackstone"), planks = atlas.id("spruce_planks"), stairs = atlas.id("spruce_stairs"), chest = atlas.id("chest"), bed = atlas.id("red_bed"), path = atlas.id("dirt_path");
        check(atlas.wild(0, moss) && !atlas.early(0, moss), "苔藓只有新地形里有");
        check(atlas.wild(1, black) && !atlas.early(1, black), "黑石只有新地狱里有");
        check(atlas.wild(0, atlas.id("stone")) && atlas.early(0, atlas.id("stone")), "石头新老都有");
        check(atlas.early(2, atlas.id("end_stone")), "末地不分新老");
        check(!atlas.wild(0, atlas.id("copper_block")) && !atlas.early(0, atlas.id("copper_block")), "铜块哪里都不天然");
        for (int i = 0; i < rounds; i++) {
            boolean tb = r.nextInt(4) != 0, one = r.nextBoolean();
            String dim = r.nextBoolean() ? Gate.WORLD : Gate.NETHER;
            Desk d = new Desk();
            d.place = new Place(tb, false);
            Lands l = new Lands(atlas);
            l.place = d.place;
            int id = dim.equals(Gate.WORLD) ? moss : black, spot = r.nextInt(9);
            Map<Long, Raw> seen = new HashMap<>();
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                boolean fresh = one && Math.max(Math.abs(x), Math.abs(z)) <= 1 && (x + 1) * 3 + z + 1 == spot;
                Sheet s = sheet(dim, x, z, fresh ? Age.THIRD : Age.OLD, 1);
                if (!fresh) s.raw.late.put(id, 60);
                for (Desk.Seen e : d.put(s, 1)) seen.put(Lands.at(e.raw().cx, e.raw().cz), e.raw());
            }
            Raw mid = seen.get(Lands.at(0, 0));
            check(mid != null, "中间那块看过了");
            if (mid == null) continue;
            boolean want = tb && !one;
            check(mid.odd.containsKey(id) == want, "中间那块的新方块该不该算：" + want + " " + dim + " 2b2t=" + tb + " 旁边有新的=" + one);
        }
        for (int k = 0; k < 2; k++) {
            boolean old = k == 0;
            Lands l = new Lands(atlas);
            // 一艘沉船大小的云杉木头：新地形里就是沉船，老地形里那时候还没有沉船
            Raw a = raw(Gate.WORLD, 0, 0, old);
            a.odd.put(planks, 30);
            a.odd.put(stairs, 12);
            a.odd.put(chest, 1);
            Map<Thing, Integer> has = last(l.put(a), 0, 0);
            check(old ? has.containsKey(Thing.BUILT) && has.containsKey(Thing.CHEST) : has.isEmpty(), (old ? "老" : "新") + "地形里的沉船：" + has);
            // 老村庄里没有床
            Raw b = raw(Gate.WORLD, 40, 0, old);
            b.odd.put(path, 60);
            b.odd.put(bed, 2);
            b.odd.put(planks, 100);
            b.odd.put(stairs, 20);
            has = last(l.put(b), 40, 0);
            check(old ? has.getOrDefault(Thing.BED, 0) == 2 && !has.containsKey(Thing.BUILT) : has.isEmpty(), (old ? "老" : "新") + "村庄里的床：" + has);
            // 自己家门口铺了条土径，不是村庄
            Raw p = raw(Gate.WORLD, 80, 0, old);
            p.odd.put(path, 60);
            p.odd.put(bed, 2);
            has = last(l.put(p), 80, 0);
            check(has.getOrDefault(Thing.BED, 0) == 2 && has.containsKey(Thing.BUILT), "门口有土径的家不是村庄：" + has);
            // 新村庄伸到老地形边上，老的那块不能拿新村庄来解释
            Raw c = raw(Gate.WORLD, 41, 0, true);
            c.odd.put(bed, 3);
            has = last(l.put(c), 41, 0);
            check(has.getOrDefault(Thing.BED, 0) == 3, "老地形里的床不会被旁边的村庄扣掉：" + has);
        }
        // 云杉小木屋：在森林里不可能是沉船、沼泽小屋、雪屋
        for (String home : new String[]{"forest", "ocean", "swamp", "plains"}) {
            Lands l = new Lands(atlas);
            Raw a = raw(Gate.WORLD, 0, 0, false);
            a.homes = Land.in(home);
            a.odd.put(planks, 30);
            a.odd.put(stairs, 12);
            a.odd.put(chest, 1);
            Map<Thing, Integer> has = last(l.put(a), 0, 0);
            check(home.equals("ocean") == has.isEmpty(), "云杉木头和一个箱子在" + home + "：" + has);
        }
        // 倒下的树：1.21.4 上没有，只能是人摆的
        for (boolean modern : new boolean[]{true, false}) {
            Desk d = new Desk();
            d.place = new Place(false, modern);
            List<Raw> done = new ArrayList<>();
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                Sheet s = sheet(Gate.WORLD, x, z, Age.THIRD, 1);
                if (x == 0 && z == 0) {
                    s.whole(8, Frames.UNKNOWN);
                    s.open(8);
                    for (int i = 0; i < 4096; i++) s.set(8, i, i == (5 << 4 | 3) ? Sheet.STUMP : Frames.AIR);
                    for (int i = 6; i < 11; i++) s.logs.add(new Sheet.Log(i, 64, 5, atlas.id("birch_log"), (byte) 0, true));
                }
                for (Desk.Seen e : d.put(s, 1)) if (e.raw().cx == 0 && e.raw().cz == 0) done.add(e.raw());
            }
            eq(done.getFirst().turned.values().stream().mapToInt(Integer::intValue).sum(), modern ? 0 : 5, "倒下的树，新版本=" + modern);
        }
    }

    private static Raw raw(String dim, int cx, int cz, boolean old) {
        Raw r = new Raw(dim, cx, cz, 1);
        r.age = old ? Age.SECOND : Age.THIRD;
        return r;
    }

    private static Map<Thing, Integer> last(List<Clue> l, int cx, int cz) {
        Map<Thing, Integer> m = Map.of();
        for (Clue c : l) if (c.key.equals(Clue.chunk(cx, cz))) m = c.has;
        return m;
    }

    // ------------------------------------------------------------------ 公路

    /** 黑曜石铺的公路要认得出，平台、地板不能当成路；路边有箱子的照样记。 */
    private static void roads(Random r, int rounds) {
        Atlas atlas = Atlas.get();
        int stone = atlas.id("obsidian"), chest = atlas.id("chest");
        int found = 0;
        for (int i = 0; i < rounds; i++) {
            int way = r.nextInt(5), wide = 2 + r.nextInt(way < 2 ? 9 : 12), off = r.nextInt(way < 2 ? 32 : 40) - 16, y = 4 + r.nextInt(120);
            int px = r.nextInt(40) - 20, pz = r.nextInt(40) - 20, pw = 5 + r.nextInt(11), pl = 5 + r.nextInt(11), holes = r.nextInt(3), extra = r.nextInt(3) == 0 ? 1 + r.nextInt(5) : 0;
            boolean rails = r.nextBoolean();
            long seed = r.nextLong();
            Desk d = new Desk();
            Lands l = new Lands(atlas);
            List<Desk.Seen> all = new ArrayList<>();
            Map<Long, Integer> many = new HashMap<>();
            for (int cx = -2; cx <= 2; cx++) for (int cz = -2; cz <= 2; cz++) {
                Sheet s = sheet(Gate.NETHER, cx, cz, Age.THIRD, 1);
                Random q = new Random(seed + cx * 31L + cz);
                Set<Integer> open = new HashSet<>();
                for (int h = y; h <= y + 1; h++) for (int x = cx * 16; x < cx * 16 + 16; x++) for (int z = cz * 16; z < cz * 16 + 16; z++) {
                    int c = way == 0 ? z - off : way == 1 ? x - off : way == 2 ? x - z - off : x + z - off;
                    boolean on = way == 4 ? h == y && x >= px && x < px + pw && z >= pz && z < pz + pl : h == y ? c >= 0 && c < wide && q.nextInt(100) >= holes : rails && (c == -1 || c == wide);
                    if (!on) continue;
                    int k = h >> 4;
                    if (open.add(k)) s.open(k);
                    s.set(k, (h & 15) << 8 | (z & 15) << 4 | x & 15, Frames.OBSIDIAN);
                    s.obsidian.add(new int[]{x, h, z});
                    s.raw.odd.merge(stone, 1, Integer::sum);
                    if (h == y) many.merge(Lands.at(cx, cz), 1, Integer::sum);
                }
                if (extra > 0) s.raw.odd.put(chest, extra);
                all.addAll(d.put(s, 1));
            }
            for (Desk.Seen e : all) {
                Raw w = e.raw();
                if (Math.max(Math.abs(w.cx), Math.abs(w.cz)) > 1) continue;
                int n = many.getOrDefault(Lands.at(w.cx, w.cz), 0), total = w.odd.getOrDefault(stone, 0);
                Map<Thing, Integer> has = last(l.put(w), w.cx, w.cz);
                check(e.frames().isEmpty(), "公路不是门：" + e.frames());
                check(has.getOrDefault(Thing.CHEST, 0) == extra, "路边的箱子照样算");
                if (way == 4) {
                    check(w.road == 0 && has.getOrDefault(Thing.BUILT, 0) == (total < 5 ? 0 : total), "平台不是路：" + pw + "x" + pl + " " + has);
                    continue;
                }
                if (n < 40) continue; // 只蹭到一个角的不管
                found++;
                check(w.road == total && w.way == way && !has.containsKey(Thing.BUILT) && has.getOrDefault(Thing.ROAD, 0) == total, "是一条路：方向" + way + " 宽" + wide + " 护栏" + rails + " 洞" + holes + " 这块有" + n + " " + has + " 认成" + w.road + "/" + total);
            }
        }
        check(found > rounds / 2, "公路测得够多：" + found);
        double worst = 0;
        for (int n = 1; n < 5000; n += 7) worst = Math.max(worst, Thing.ROAD.worth(n));
        check(worst < Site.Level.HINT.from, "只有路，不算可疑");
    }

    // ------------------------------------------------------------------ 门

    /** 一小块假的地狱：石头里挖一条装满洞穴空气的隧道。 */
    private static final class Cave implements Frames.Cells {
        static final int X = 64, Y = 48, Z = 64;
        final byte[] b = new byte[X * Y * Z];

        public byte at(int x, int y, int z) {
            return x < 0 || y < 0 || z < 0 || x >= X || y >= Y || z >= Z ? Frames.UNKNOWN : b[(y * Z + z) * X + x];
        }

        void set(int x, int y, int z, byte v) {
            if (x >= 0 && y >= 0 && z >= 0 && x < X && y < Y && z < Z) b[(y * Z + z) * X + x] = v;
        }

        void fill(int x1, int y1, int z1, int x2, int y2, int z2, byte v) {
            for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) for (int x = x1; x <= x2; x++) set(x, y, z, v);
        }

        List<int[]> all(byte v) {
            List<int[]> l = new ArrayList<>();
            for (int y = 0; y < Y; y++) for (int z = 0; z < Z; z++) for (int x = 0; x < X; x++) if (at(x, y, z) == v) l.add(new int[]{x, y, z});
            return l;
        }

        List<Frames.Frame> ghosts() {
            List<Frames.Frame> l = new ArrayList<>();
            for (int x = 0; x < X; x += 16) for (int y = 0; y < Y; y += 16) for (int z = 0; z < Z; z += 16) l.addAll(Frames.ghosts(this, x, y, z));
            return l;
        }
    }

    private static void frames(Random r, int n) {
        int half = 0, full = 0;
        for (int i = 0; i < n; i++) {
            Cave c = new Cave();
            int y0 = 10 + r.nextInt(8), x0 = 4 + r.nextInt(8), z0 = 4 + r.nextInt(8);
            c.fill(x0, y0, z0, 58 - r.nextInt(6), y0 + 24, 58 - r.nextInt(6), Frames.CAVE);
            boolean ax = r.nextBoolean(), usual = r.nextInt(3) > 0;
            int w = usual ? 4 : 4 + r.nextInt(12), h = usual ? 5 : 5 + r.nextInt(12), u = 16 + r.nextInt(20), v = y0 - r.nextInt(2), t = 16 + r.nextInt(24);
            boolean corners = r.nextBoolean();
            // 先造一扇完整的门
            put(c, ax, u, v, t, w, h, corners, Frames.OBSIDIAN, Frames.PORTAL);
            List<Frames.Frame> l = Frames.lit(c, c.all(Frames.PORTAL));
            String at = "第 " + i + " 扇 " + (ax ? "东西" : "南北") + " " + w + "×" + h;
            check(l.size() == 1 && l.getFirst().w() == w && l.getFirst().h() == h && l.getFirst().alongX() == ax, at + " 亮着的：" + l);
            int px = ax ? u : t, pz = ax ? t : u;
            check(!l.isEmpty() && l.getFirst().x() == px && l.getFirst().y() == v && l.getFirst().z() == pz, at + " 亮着的位置：" + l);
            // 灭掉
            put(c, ax, u, v, t, w, h, corners, Frames.OBSIDIAN, Frames.AIR);
            if (usual) {
                l = Frames.left(c, c.all(Frames.OBSIDIAN));
                check(l.size() == 1 && l.getFirst().kind() == Frames.Kind.FULL && l.getFirst().x() == px && l.getFirst().z() == pz && l.getFirst().y() == v, at + " 没点着的：" + l);
                full++;
                // 随便敲掉几块。至少剩下能认出来的：一根柱子两块以上，一共四块以上，两条边以上
                List<int[]> o = c.all(Frames.OBSIDIAN);
                java.util.Collections.shuffle(o, r);
                int drop = 1 + r.nextInt(o.size() - 1);
                for (int q = 0; q < drop; q++) c.set(o.get(q)[0], o.get(q)[1], o.get(q)[2], Frames.AIR);
                l = Frames.left(c, c.all(Frames.OBSIDIAN));
                if (!l.isEmpty()) {
                    half++;
                    check(l.size() == 1 && l.getFirst().alongX() == ax && Math.abs(l.getFirst().x() - px) <= 2 && Math.abs(l.getFirst().z() - pz) <= 2, at + " 拆剩的：" + l + " 真的在 " + px + "," + v + "," + pz);
                }
            }
            // 全拆光
            put(c, ax, u, v, t, w, h, corners, Frames.AIR, Frames.AIR);
            l = c.ghosts();
            check(l.size() == 1 && l.getFirst().kind() == Frames.Kind.GHOST && l.getFirst().w() == w && l.getFirst().h() == h && l.getFirst().alongX() == ax, at + " 拆光的：" + l);
            check(!l.isEmpty() && l.getFirst().key().equals(Clue.spot('p', px, v, pz)), at + " 三种看到的是同一扇：" + l);
            // 旧隧道（2023 年以前的地狱）里全是普通空气，什么都看不出来，也不能乱报
            for (int q = 0; q < c.b.length; q++) if (c.b[q] == Frames.CAVE) c.b[q] = Frames.AIR;
            check(c.ghosts().isEmpty(), at + " 旧地狱里不能乱报");
        }
        check(half > n / 10, "拆剩的太少认得出来：" + half + "/" + full);
    }

    /** 门跨着区块、跨着 16 格的线，不管哪块先到，都要正好报一次。 */
    private static void across(Random r, int n) {
        int[] seen = new int[4];
        for (int i = 0; i < n; i++) {
            Cave c = new Cave();
            c.fill(1, 6, 1, 62, 40, 62, Frames.CAVE);
            boolean ax = r.nextBoolean(), corners = r.nextBoolean();
            int kind = r.nextInt(4), big = kind == 0 || kind == 3 ? r.nextInt(3) : 0, w = big == 0 ? 4 : 4 + r.nextInt(8), h = big == 0 ? 5 : 5 + r.nextInt(8);
            int u = 4 + r.nextInt(44), v = 6 + r.nextInt(18), t = 4 + r.nextInt(54);
            put(c, ax, u, v, t, w, h, corners, kind == 3 ? Frames.AIR : Frames.OBSIDIAN, kind == 0 ? Frames.PORTAL : Frames.AIR);
            // 留一层地，门底下那一排嵌在地里
            if (kind == 2) {
                List<int[]> o = c.all(Frames.OBSIDIAN);
                java.util.Collections.shuffle(o, r);
                for (int q = 0; q < 1 + r.nextInt(8); q++) c.set(o.get(q)[0], o.get(q)[1], o.get(q)[2], Frames.AIR);
            }
            boolean old = r.nextBoolean(); // 老地狱里隧道是普通空气
            if (old && kind != 3) for (int q = 0; q < c.b.length; q++) if (c.b[q] == Frames.CAVE) c.b[q] = Frames.AIR;
            Desk d = new Desk();
            List<int[]> order = new ArrayList<>();
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) order.add(new int[]{x, z});
            java.util.Collections.shuffle(order, r);
            List<Frames.Frame> got = new ArrayList<>();
            for (int[] q : order) for (Desk.Seen e : d.put(paper(c, q[0], q[1]), 1)) got.addAll(e.frames());
            for (Desk.Seen e : d.late(Long.MAX_VALUE)) got.addAll(e.frames());
            String at = "第 " + i + " 扇 " + new String[]{"亮着的", "没点着的", "拆剩的", "拆光的"}[kind] + (old ? "（老地狱）" : "") + (ax ? " 东西 " : " 南北 ") + w + "×" + h + " 在 " + u + "," + v + "," + t;
            int px = ax ? u : t, pz = ax ? t : u;
            if (kind == 2) {
                check(got.size() <= 1, at + "：报了 " + got);
                if (got.size() == 1) seen[2]++;
                List<Frames.Frame> whole = Frames.left(c, c.all(Frames.OBSIDIAN));
                if (old) check(got.size() == whole.size(), at + "：整个一起看有 " + whole + "，一块一块看是 " + got);
                continue;
            }
            seen[kind]++;
            check(got.size() == 1 && got.getFirst().x() == px && got.getFirst().y() == v && got.getFirst().z() == pz && got.getFirst().w() == w && got.getFirst().h() == h, at + "：" + got);
        }
        for (int k = 0; k < 4; k++) check(seen[k] > n / 12, "第 " + k + " 种只试了 " + seen[k] + " 次");
    }

    /** 把洞穴的一个区块抄成底稿，和真的一样：黑曜石、紫色的门格子单独列出来。 */
    private static Sheet paper(Cave c, int cx, int cz) {
        Sheet s = new Sheet(new Raw(Gate.NETHER, cx, cz, 1), 0, 3, 1);
        for (int q = 0; q < 3; q++) {
            s.open(q);
            for (int i = 0; i < 4096; i++) {
                int x = cx * 16 + (i & 15), z = cz * 16 + (i >> 4 & 15), y = q * 16 + (i >> 8);
                byte b = c.at(x, y, z);
                if (b == Frames.UNKNOWN) b = Frames.SOLID;
                s.set(q, i, b);
                s.airy[q] |= b == Frames.AIR || b == Frames.OBSIDIAN;
                s.cavey[q] |= b == Frames.CAVE;
                if (b == Frames.OBSIDIAN) s.obsidian.add(new int[]{x, y, z});
                if (b == Frames.PORTAL) s.portals.add(new int[]{x, y, z});
            }
        }
        return s;
    }

    private static void put(Cave c, boolean ax, int u, int v, int t, int w, int h, boolean corners, byte frame, byte in) {
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
            boolean side = i == 0 || i == w - 1, end = j == 0 || j == h - 1;
            if (side && end && !corners) continue;
            byte b = side || end ? frame : in;
            if (ax) c.set(u + i, v + j, t, b);
            else c.set(t, v + j, u + i, b);
        }
    }

    /** 天然洞穴形状乱七八糟，有时候还有玩家挖过的地方，都不能认成门。 */
    private static void noise(Random r, int n) {
        int got = 0;
        for (int i = 0; i < n; i++) {
            Cave c = new Cave();
            // 很多个球凑成的洞
            for (int k = 0; k < 40; k++) {
                int x = r.nextInt(64), y = r.nextInt(48), z = r.nextInt(64), q = 2 + r.nextInt(7);
                for (int a = -q; a <= q; a++) for (int b = -q; b <= q; b++) for (int d = -q; d <= q; d++) if (a * a + b * b + d * d <= q * q) c.set(x + a, y + b, z + d, Frames.CAVE);
            }
            // 玩家挖的 1×2、2×2、3×3 通道，填过又敲掉的几块
            for (int k = 0; k < 12; k++) {
                int x = r.nextInt(60), y = 2 + r.nextInt(40), z = r.nextInt(60), w = 1 + r.nextInt(3), h = 2 + r.nextInt(2), len = 5 + r.nextInt(50);
                boolean ax = r.nextBoolean();
                c.fill(x, y, z, ax ? x + len : x + w - 1, y + h - 1, ax ? z + w - 1 : z + len, Frames.AIR);
            }
            for (int k = 0; k < 60; k++) c.set(r.nextInt(64), r.nextInt(48), r.nextInt(64), Frames.AIR);
            // 几块散的黑曜石：熔岩碰到水
            for (int k = 0; k < 6; k++) c.set(r.nextInt(64), r.nextInt(48), r.nextInt(64), Frames.OBSIDIAN);
            got += c.ghosts().size() + Frames.left(c, c.all(Frames.OBSIDIAN)).size();
        }
        check(got == 0, n + " 个乱洞里认出了 " + got + " 扇门");
    }

    /**
     * 用真的生成代码、照 1.21.4 的填法长出来的地狱，剪下来的一小块：大空洞的边薄到只剩一层，正好伸在隧道里。
     * 2.1.0 会把它报成拆掉的门。前面三个数是宽、高、长。
     */
    private static final String[] EDGES = {
        "16 20 24 eNq91VFqgzAcx/F/lEAXCnmZ731YwXqGgrvCoL7sCDuFh9gBHGwgnkLYhQp7FbL8f2lsrNW2G1sIHwKFfBFtQjQ/2pgtI/q3sddHqz/ods4lRMWMbNSE0an1lKhUQdfoGVtWlo1KIJGAVDbZSHUizdp2ee/+qIbmiy0+6kxS8VZnCXRrAe2vFUuh5QXVsHWwY3NojO8GNug25K1Y8mZXukXLa7zGmbNFgv2da3TXWG9giuI5s97VyCWK+qDxmsBC1s/wBXJXouhcoDI0u6gedK0xNIGF3CWBRbDeWBX2mXfcjWnrbaEZWQi6D9wJ9gHrlCiJWDrnYtrWPiXRJzTn5Oe1mwe6eQftl1neojt/ImwbB+qR+TCa+Km86bR2/9WEGsV5JdGTU7BuRl51tYvAGCf/jDYt6NG+ShZrwfJN4Yxukbz9+Twl7qOd7Volr19Hp+7PvNDFfcH/GuIP2Y73X7TS3m+YKAxr",
    };

    private static Cave edge(String text, int dx, int dy, int dz, boolean turn) throws Exception {
        String[] a = text.split(" ");
        int w = Integer.parseInt(a[0]), h = Integer.parseInt(a[1]), l = Integer.parseInt(a[2]), n = 0;
        byte[] b = new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(a[3]))).readAllBytes();
        Cave c = new Cave();
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) for (int z = 0; z < l; z++, n++) {
            byte k = new byte[]{Frames.SOLID, Frames.AIR, Frames.CAVE, Frames.OPEN}[b[n >> 2] >> (n & 3) * 2 & 3];
            if (turn) c.set(z + dx, y + dy, x + dz, k);
            else c.set(x + dx, y + dy, z + dz, k);
        }
        return c;
    }

    /** 2.1.0 认错过的地形，换各种位置都不能再认错。 */
    private static void edges() throws Exception {
        for (String e : EDGES) for (int dx = 4; dx < 36; dx += 4) for (int dz = 4; dz < 36; dz += 4) for (int dy = 0; dy < 24; dy += 5) for (boolean turn : new boolean[]{true, false}) {
            Cave c = edge(e, dx, dy, dz, turn);
            List<Frames.Plate> doubt = new ArrayList<>();
            List<Frames.Frame> got = new ArrayList<>();
            for (int x = 0; x < Cave.X; x += 16) for (int y = 0; y < Cave.Y; y += 16) for (int z = 0; z < Cave.Z; z += 16) got.addAll(Frames.ghosts(c, x, y, z, doubt));
            check(got.isEmpty(), "天然的认成了门：" + got);
            check(doubt.size() == 1 && doubt.getFirst().why().contains("大空洞"), "要能说出为什么不是：" + doubt);
            if (!doubt.isEmpty()) check(Frames.draw(c, doubt.getFirst().frame()).lines().count() > 5, "日志里要画得出来");
        }
    }

    /** 门边上有人顺手挖了一小条，照样认得出来；正好在格子边上的、有一面贴着墙的，宁可不认。 */
    private static void dug(Random r, int n) {
        int[] seen = new int[3];
        for (int i = 0; i < n; i++) {
            Cave c = new Cave();
            boolean ax = r.nextBoolean(), left = r.nextBoolean(), wall = r.nextInt(3) == 0;
            int u = 20 + r.nextInt(16), v = 12, t = 16 + r.nextInt(28), w = 4, h = 5;
            c.fill(4, 13, 4, 60, 30, 60, Frames.CAVE);
            // 有一面贴着墙：门后面全是石头
            if (wall) c.fill(ax ? 0 : t + 1, 0, ax ? t + 1 : 0, 63, 47, 63, Frames.SOLID);
            put(c, ax, u, v, t, w, h, true, Frames.AIR, Frames.AIR);
            // 旁边挖一条两格高、三格宽的
            side(c, ax, left ? u - 4 : u + w, v + 1, t, 4, wall);
            boolean grid = t % 4 == 0;
            seen[wall ? 0 : grid ? 1 : 2]++;
            int got = c.ghosts().size();
            check(got == (wall || grid ? 0 : 1), "第 " + i + " 扇，" + (wall ? "贴着墙" : grid ? "在格子边上" : "不在格子边上") + "，旁边挖过：认出 " + got);
        }
        for (int k = 0; k < 3; k++) check(seen[k] > n / 12, "第 " + k + " 种只试了 " + seen[k] + " 次");
    }

    private static void side(Cave c, boolean ax, int u, int v, int t, int len, boolean no) {
        if (!no) for (int i = 0; i < len; i++) for (int j = 0; j < 2; j++) for (int d = -1; d <= 1; d++) c.set(ax ? u + i : t + d, v + j, ax ? t + d : u + i, Frames.AIR);
    }

    /** 刚生成的地，在你之前没有人来过，不可能有人拆过门。踩着两块的，有一块是新的就不算。剩着黑曜石的、亮着的照样报。 */
    private static void fresh(Random r, int n) {
        int yes = 0, no = 0;
        for (int i = 0; i < n; i++) {
            Cave c = new Cave();
            c.fill(1, 6, 1, 62, 40, 62, Frames.CAVE);
            boolean ax = r.nextBoolean();
            int u = 4 + r.nextInt(44), v = 6 + r.nextInt(18), t = 4 + r.nextInt(54), kind = r.nextInt(4), share = r.nextInt(4);
            put(c, ax, u, v, t, 4, 5, true, kind == 0 ? Frames.OBSIDIAN : Frames.AIR, kind == 0 ? Frames.PORTAL : Frames.AIR);
            Desk d = new Desk();
            boolean young = false;
            List<Frames.Frame> got = new ArrayList<>();
            List<String> notes = new ArrayList<>();
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) {
                Sheet s = paper(c, x, z);
                s.fresh = share > 0 && r.nextInt(4) < share;
                int a = ax ? x : z, b = ax ? z : x;
                young |= s.fresh && b == t >> 4 && a >= u >> 4 && a <= u + 3 >> 4;
                for (Desk.Seen e : d.put(s, 1)) {
                    got.addAll(e.frames());
                    notes.addAll(e.notes());
                }
            }
            for (Desk.Seen e : d.late(Long.MAX_VALUE)) {
                got.addAll(e.frames());
                notes.addAll(e.notes());
            }
            boolean want = kind == 0 || !young;
            if (want) yes++;
            else no++;
            check(got.size() == (want ? 1 : 0), "第 " + i + " 扇，" + (kind == 0 ? "亮着的" : "拆光的") + (young ? "，在新地上" : "，在旧地上") + "：" + got);
            check(notes.size() == (kind == 0 ? 0 : 1) && (kind == 0 || notes.getFirst().contains(young ? "刚生成" : "认出一扇")), "日志里写的：" + notes.size() + (notes.isEmpty() ? "" : notes.getFirst().substring(0, 30)));
        }
        check(yes > n / 5 && no > n / 5, "两种都试得够多：" + yes + "/" + no);
    }

    /** 飞得快的时候最边上的区块永远等不到。真的门只看到一半，可以先不报，但是绝不能说它是假的，不然以前记对的会被划掉。 */
    /** 一个区块里放这些东西，交上来还剩什么。fresh 是刚生成的地。 */
    private static Map<Thing, Integer> only(boolean fresh, Object... what) {
        Lands l = new Lands(Atlas.get());
        Raw w = new Raw(Gate.NETHER, 5000, 5000, 1);
        w.age = Age.THIRD;
        w.fresh = fresh;
        for (int i = 0; i < what.length; i += 2) w.odd.merge(Atlas.get().id((String) what[i]), (Integer) what[i + 1], Integer::sum);
        return last(l.put(w), 5000, 5000);
    }

    private static double worth(Map<Thing, Integer> m) {
        double v = 0;
        for (var e : m.entrySet()) v += e.getKey().worth(e.getValue());
        return v;
    }

    /** 没人来过的地上，多出来的几块砖、几盏灯不记；末影箱、成堆的箱子照样记。有人来过的地上都记。 */
    private static void scraps() {
        eq(only(true, "stone_bricks", 40), Map.of(), "新地上的几块砖");
        eq(only(true, "lantern", 6, "stone_bricks", 200), Map.of(), "新地上的灯和砖");
        eq(only(true, "chest", 1), Map.of(), "新地上孤零零一个箱子");
        eq(only(true, "chest", 2, "furnace", 1), Map.of(), "新地上两个箱子一个熔炉");
        eq(only(false, "cobblestone", 40).get(Thing.BUILT), 40, "老地上的圆石");
        eq(only(false, "chest", 1).get(Thing.CHEST), 1, "老地上的一个箱子");
        eq(only(true, "ender_chest", 1).get(Thing.ENDER), 1, "新地上的末影箱");
        check(only(true, "chest", 1, "red_shulker_box", 1, "cobblestone", 30).equals(Map.of(Thing.CHEST, 1, Thing.SHULKER, 1)), "新地上有潜影盒，砖不算，箱子一起留着");
        eq(only(true, "chest", 9).get(Thing.CHEST), 9, "新地上成堆的箱子");
        eq(only(true, "=chest", 3).get(Thing.DOUBLE), 3, "新地上三个大箱子");
        // 一个末影箱就值得看一眼：荒野里天然不会有
        check(Site.Level.of(Thing.ENDER.worth(1)) == Site.Level.HINT, "一个末影箱应该算可疑");
        // 地狱里最大的那种废弃传送门，照游戏自带的图纸摆满，老地上也一样都不剩
        for (boolean b : new boolean[]{true, false}) {
            eq(only(b, "polished_blackstone_bricks", 63, "polished_blackstone_brick_slab", 40, "polished_blackstone_brick_stairs", 20, "obsidian", 25, "crying_obsidian", 5, "iron_chain", 22, "chiseled_polished_blackstone", 6, "gold_block", 6, "chest", 1), Map.of(), "天然的大传送门");
            eq(only(b, "iron_chain", 22, "polished_blackstone_brick_slab", 34, "obsidian", 14, "crying_obsidian", 3), Map.of(), "昨晚见过的那种传送门");
            eq(only(b, "polished_blackstone", 7, "polished_blackstone_slab", 10, "polished_blackstone_bricks", 9, "obsidian", 9, "crying_obsidian", 2), Map.of(), "小传送门");
        }
        eq(only(false, "polished_blackstone_bricks", 63, "obsidian", 25, "crying_obsidian", 5, "ender_chest", 1).get(Thing.ENDER), 1, "传送门边上有人放了末影箱");
        eq(only(false, "polished_blackstone_bricks", 2000, "cracked_polished_blackstone_bricks", 300, "gilded_blackstone", 20, "lantern", 19, "chest", 3, "gold_block", 9), Map.of(), "堡垒里十九盏灯");
        // 要塞、堡垒的一个角，主体没看到
        eq(only(false, "nether_bricks", 23), Map.of(), "要塞的一个角");
        eq(only(false, "nether_bricks", 38, "nether_brick_fence", 9, "chest", 1), Map.of(), "要塞带箱子的一个角");
        eq(only(false, "polished_blackstone_bricks", 15, "cracked_polished_blackstone_bricks", 4), Map.of(), "堡垒的一个角");
        eq(only(false, "polished_blackstone_bricks", 12, "lantern", 2, "blackstone_slab", 3), Map.of(), "堡垒带灯的一个角");
        check(only(false, "nether_bricks", 30, "crafting_table", 1).equals(Map.of(Thing.BUILT, 30, Thing.TABLE, 1)), "下界砖边上有工作台，那是人");
        eq(only(false, "nether_bricks", 30, "chest", 9).get(Thing.CHEST), 9, "下界砖边上一堆箱子");
        eq(only(false, "lantern", 6).get(Thing.LIGHT), 6, "光有灯，没有堡垒的砖");
        check(worth(only(false, "cobblestone", 300, "crafting_table", 1, "furnace", 2, "white_bed", 1)) >= 10, "老地上的小屋子该记");
    }

    private static void partly(Random r, int n) {
        int whole = 0, half = 0;
        for (int i = 0; i < n; i++) {
            Cave c = new Cave();
            c.fill(1, 6, 1, 62, 40, 62, Frames.CAVE);
            boolean ax = r.nextBoolean();
            int u = 14 + r.nextInt(30), v = 6 + r.nextInt(18), t = 14 + r.nextInt(34), miss = r.nextInt(5);
            put(c, ax, u, v, t, 4, 5, r.nextBoolean(), Frames.AIR, Frames.AIR);
            Desk d = new Desk();
            List<Desk.Seen> l = new ArrayList<>();
            for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) if (r.nextInt(5) >= miss) l.addAll(d.put(paper(c, x, z), 1));
            l.addAll(d.late(Long.MAX_VALUE));
            int got = 0;
            for (Desk.Seen e : l) {
                got += e.frames().size();
                check(e.wrong().isEmpty(), "第 " + i + " 扇，真的门只看到一半就说它是假的：" + e.wrong());
            }
            check(got <= 1, "第 " + i + " 扇报了 " + got + " 次");
            if (got == 1) whole++;
            else half++;
            if (miss == 0) check(got == 1, "第 " + i + " 扇全看到了，却没认出来");
        }
        check(whole > n / 5 && half > n / 10, "两种都试得够多：" + whole + "/" + half);
    }

    /** 2.1.0 记错的那条，新版本再看到那个地方就划掉。你去过的地方不动，别的线索也不动。 */
    private static void undo() throws Exception {
        for (int kind = 0; kind < 4; kind++) {
            Cave c = edge(EDGES[0], 8, 4, 8, false);
            List<Frames.Plate> doubt = new ArrayList<>();
            for (int x = 0; x < Cave.X; x += 16) for (int y = 0; y < Cave.Y; y += 16) for (int z = 0; z < Cave.Z; z += 16) Frames.ghosts(c, x, y, z, doubt);
            Frames.Frame f = doubt.getFirst().frame();
            Finder.Rules rules = new Finder.Rules();
            rules.spawn = 0;
            rules.roads = false;
            Finder q = new Finder(new Lands(Atlas.get()), new Book(() -> "me"), rules);
            q.put(Gate.NETHER, new Clue(f.key(), f.midX(), f.y(), f.midZ(), 1, Thing.GHOST, 1, "以前记的"));
            if (kind == 1) q.put(Gate.NETHER, new Clue("s1,2,3", f.midX() + 9, f.y(), f.midZ(), 1, Thing.SIGN, 1, "牌子"));
            if (kind == 2) q.book.state(q.book.all().iterator().next(), Site.State.SEEN, 2);
            Desk d = new Desk();
            for (int x = -1; x <= 4; x++) for (int z = -1; z <= 4; z++) for (Desk.Seen e : d.put(paper(c, x, z), 5)) if (kind < 3) q.seen(e);
            Site s = q.book.holding(Gate.NETHER, f.key());
            check((s == null) == (kind < 2), "第 " + kind + " 种：" + (s == null ? "划掉了" : "还在"));
            eq(q.book.all().size(), kind == 0 ? 0 : 1, "第 " + kind + " 种，本子里还剩几条");
            check(q.book.holding(Gate.NETHER, "s1,2,3") != null == (kind == 1), "牌子还在");
        }
    }

    // ------------------------------------------------------------------ 什么时候开口

    private static void settle() {
        Settle s = new Settle(2500, 8000);
        int said = 0;
        long t = 0;
        for (; t < 7000; t += 500) if (s.ripe("a", 2, (int) (t / 100), t)) said++;
        eq(said, 0, "分数一直在涨的时候先不说");
        for (; t < 12_000; t += 500) if (s.ripe("a", 2, 70, t)) said++;
        eq(said, 1, "等够了就说一次");
        for (; t < 60_000; t += 500) if (s.ripe("a", 2, 90, t)) said++;
        eq(said, 1, "同一级不再说");
        for (; t < 90_000; t += 500) if (s.ripe("a", 3, 120, t)) said++;
        eq(said, 2, "升了一级再说一次");
        s.hush("b", 3);
        check(!s.ripe("b", 3, 100, 1) && !s.ripe("b", 3, 100, 99_999), "本子里旧的不说");
        Settle q = new Settle(2500, 8000);
        said = 0;
        for (t = 0; t < 20_000; t += 500) if (q.ripe("c", 1, (int) t, t)) said++;
        eq(said, 1, "一直在变也不会永远不说");
    }

    // ------------------------------------------------------------------ 本子

    /** 两个窗口各写各的，最后要变成一模一样的两本，重新打开也一样。 */
    private static void pair(Random r, int rounds) throws Exception {
        for (int i = 0; i < rounds; i++) {
            Path dir = Files.createTempDirectory("hunt");
            Book[] b = {new Book(() -> "甲"), new Book(() -> "乙")};
            Journal[] j = {new Journal(dir, "book"), new Journal(dir, "book")};
            long now = 1000;
            for (int k = 0; k < 2; k++) b[k].become(j[k].open());
            int steps = 20 + r.nextInt(150), wide = r.nextInt(3) == 0 ? 4000 : 400;
            for (int s = 0; s < steps; s++) {
                now += 1 + r.nextInt(2000);
                int k = r.nextInt(2);
                Book m = b[k];
                String dim = r.nextInt(5) == 0 ? Gate.NETHER : Gate.WORLD;
                switch (r.nextInt(14)) {
                    case 0, 1, 2, 3, 4, 5 -> {
                        int cx = r.nextInt(wide / 16), cz = r.nextInt(wide / 16);
                        Clue c = new Clue(Clue.chunk(cx, cz), cx * 16 + 8, 60, cz * 16 + 8, now);
                        if (r.nextInt(5) > 0) c.has.put(r.nextBoolean() ? Thing.CHEST : Thing.SHULKER, 1 + r.nextInt(5));
                        c.age = r.nextBoolean() ? Age.THIRD : null;
                        m.add(dim, c);
                    }
                    case 6, 7 -> {
                        int x = r.nextInt(wide), z = r.nextInt(wide);
                        m.add(dim, new Clue("e" + r.nextInt(6), x, 60, z, now, Thing.NAMED, 1, "牛" + r.nextInt(3)));
                    }
                    case 8 -> any(m, r, q -> m.state(q, Site.State.values()[r.nextInt(3)], System.nanoTime()));
                    case 9 -> any(m, r, q -> m.name(q, "名字" + r.nextInt(100), System.nanoTime()));
                    case 10 -> {
                        if (r.nextInt(6) == 0) any(m, r, q -> m.ban(q, System.nanoTime()));
                    }
                    case 11 -> {
                        if (r.nextInt(10) == 0) m.sweep(System.nanoTime());
                    }
                    default -> sync(b[k], j[k], r);
                }
                own(m, "第 " + i + " 轮第 " + s + " 步");
            }
            for (int q = 0; q < 6; q++) for (int k = 0; k < 2; k++) sync(b[k], j[k], new Random(1) {
                @Override
                public int nextInt(int n) {
                    return 1;
                }
            });
            String x = dump(b[0]), y = dump(b[1]);
            same(x, y, "第 " + i + " 轮，两个窗口最后不一样");
            Book c = new Book(() -> "丙");
            c.become(new Journal(dir, "book").open());
            String z = dump(c);
            same(x, z, "第 " + i + " 轮，重新打开不一样");
            own(c, "重新打开");
            try (var l = Files.list(dir)) {
                for (Path p : l.toList()) Files.delete(p);
            }
            Files.delete(dir);
        }
    }

    private static void same(String x, String y, String at) {
        all++;
        if (x.equals(y)) return;
        int i = 0;
        while (i < x.length() && i < y.length() && x.charAt(i) == y.charAt(i)) i++;
        all--;
        check(false, at + "，从第 " + i + " 个字开始：\n    " + x.substring(Math.max(0, i - 60), Math.min(x.length(), i + 100)) + "\n    " + y.substring(Math.max(0, i - 60), Math.min(y.length(), i + 100)));
    }

    private interface Do {
        void go(Site s);
    }

    private static void any(Book b, Random r, Do d) {
        List<Site> l = new ArrayList<>(b.all());
        if (!l.isEmpty()) d.go(l.get(r.nextInt(l.size())));
    }

    /** 有时候存不上（杀毒软件占着文件），下次要补上。 */
    private static void sync(Book b, Journal j, Random r) throws Exception {
        List<Book.Event> mine = b.drain();
        if (r.nextInt(12) == 0) {
            b.again(mine);
            return;
        }
        Book n = j.sync(mine);
        if (n != null) b.become(n);
    }

    /** 一条线索只能在一条记录里；空的记录不该留着；编号不能重。 */
    private static void own(Book b, String at) {
        Map<String, String> where = new HashMap<>();
        Set<Integer> no = new HashSet<>();
        for (Site s : b.all()) {
            int n = 0;
            for (Clue c : s.clues.values()) {
                if (c.has.isEmpty()) continue;
                n++;
                String o = where.put(s.dim + "|" + c.key, s.id);
                check(o == null, at + "：" + c.key + " 同时在 " + o + " 和 " + s.id);
                Site h = b.holding(s.dim, c.key);
                check(h == s, at + "：查 " + c.key + " 查到了别的条");
            }
            check(n > 0, at + "：" + s.id + " 是空的");
            check(no.add(s.no), at + "：编号 " + s.no + " 重了");
        }
    }

    private static String dump(Book b) {
        Map<String, String> m = new TreeMap<>();
        for (Site s : b.all()) {
            Map<String, String> c = new TreeMap<>();
            s.clues.forEach((k, v) -> {
                if (!v.has.isEmpty()) c.put(k, v.has + "@" + v.x + "," + v.z + (v.age == null ? "" : v.age));
            });
            m.put(s.id, s.no + s.dim + s.state + s.name + c);
        }
        return m.toString();
    }

    private static void broken(Random r) throws Exception {
        Path dir = Files.createTempDirectory("hunt");
        Journal j = new Journal(dir, "book");
        Book b = new Book(() -> "甲");
        b.become(j.open());
        for (int i = 0; i < 50; i++) b.add(Gate.WORLD, new Clue(Clue.chunk(i * 10, 0), i * 160, 60, 0, i, Thing.SHULKER, 3, ""));
        j.sync(b.drain());
        // 断电：最后一行只写了一半；中间还混进一行乱码
        Path f = dir.resolve("book.jsonl");
        List<String> l = new ArrayList<>(Files.readAllLines(f));
        l.set(20, "\u0000\u0000坏{了");
        l.add("{\"site\":{\"id\":\"zz\",\"no\":");
        Files.writeString(f, String.join("\n", l));
        Journal k = new Journal(dir, "book");
        Book c = new Book(() -> "乙");
        c.become(k.open());
        eq(c.all().size(), 49, "坏了一行，剩下的都在");
        c.add(Gate.WORLD, new Clue(Clue.chunk(9000, 0), 144_000, 60, 0, 99, Thing.SHULKER, 1, ""));
        k.sync(c.drain());
        Book d = new Book(() -> "丙");
        d.become(new Journal(dir, "book").open());
        eq(d.all().size(), 50, "接在半行后面写的也读得到");
        // 旧版本、将来版本写的、不认识的东西
        Files.writeString(f, "{\"site\":{\"id\":\"a1\",\"no\":70,\"dim\":\"overworld\",\"clues\":{\"c1,1\":{\"key\":\"c1,1\",\"x\":20,\"y\":60,\"z\":20,\"has\":{\"CHEST\":4,\"FUTURE\":9},\"age\":\"SIXTH\",\"at\":5}},\"found\":1,\"seen\":2,\"later\":true}}\n{\"later\":1}\n", java.nio.file.StandardOpenOption.APPEND);
        Book e = new Book(() -> "丁");
        e.become(new Journal(dir, "book").open());
        Site s = e.get("a1");
        check(s != null && s.count(Thing.CHEST) == 4 && s.score() == 8 && s.ages().isEmpty(), "认不得的东西跳过，认得的留着：" + s);
        // 改来改去很多次以后，文件自己会缩小
        // 开着游戏的时候文件被删了，下次写的时候整个补回去
        Journal p = new Journal(dir, "book");
        Book o = new Book(() -> "辛");
        o.become(p.open());
        Files.delete(f);
        o.add(Gate.WORLD, new Clue(Clue.chunk(5000, 5000), 80_000, 60, 80_000, 4000, Thing.BEACON, 1, ""));
        p.sync(o.drain());
        Book back = new Book(() -> "壬");
        back.become(new Journal(dir, "book").open());
        same(dump(back), dump(o), "文件被删了会补回去");
        Book g = new Book(() -> "戊");
        Journal q = new Journal(dir, "book");
        g.become(q.open());
        Site one = g.all().iterator().next();
        for (int i = 0; i < 1500; i++) {
            g.name(one, "n" + i, 100 + i);
            q.sync(g.drain());
        }
        long big = Files.size(f);
        Book h = new Book(() -> "己");
        h.become(new Journal(dir, "book").open());
        check(Files.size(f) < big / 2, "旧行太多会整理：" + big + " → " + Files.size(f));
        eq(dump(h), dump(g), "整理以后内容不变");
        // 整理过以后，另一个窗口手上的位置对不上了，要自己从头再读
        g.add(Gate.WORLD, new Clue(Clue.chunk(7000, 7000), 112_000, 60, 112_000, 5000, Thing.BEACON, 1, ""));
        q.sync(g.drain());
        h.become(new Journal(dir, "book").open());
        eq(dump(h).length() > 0 && h.holding(Gate.WORLD, Clue.chunk(7000, 7000)) != null, true, "整理以后还能接着写");
        // 手机只响一次
        Journal u = new Journal(dir, "book"), v = new Journal(dir, "book");
        check(u.claim(Gate.WORLD, 100, 100, 2, 1), "第一个窗口发");
        check(!v.claim(Gate.WORLD, 150, 90, 2, 2), "另一个窗口不再发");
        check(!v.claim(Gate.WORLD, 150, 90, 1, 2), "更低一级的也不发");
        check(v.claim(Gate.WORLD, 150, 90, 3, 3), "升了一级再发");
        check(!u.claim(Gate.WORLD, 100, 100, 3, 4), "升级也只发一次");
        check(u.claim(Gate.NETHER, 100, 100, 2, 5), "另一个世界的照发");
        check(!new Journal(dir, "book").claim(Gate.NETHER, 100, 100, 2, 6), "重开游戏也记得");
        // 各个服务器各有各的本子
        Book w = new Book(() -> "庚");
        w.become(new Journal(dir, "book-other").open());
        eq(w.all().size(), 0, "别的服务器是另一本");
        g.clear();
        check(g.all().isEmpty() && g.drain().isEmpty() && g.holding(Gate.WORLD, Clue.chunk(7000, 7000)) == null, "放下这本以后手上是空的");
    }

    // ------------------------------------------------------------------ 手机

    private static void phone(Random r, int n) {
        Pattern num = Pattern.compile("-?\\d+(\\.\\d+)?");
        for (int i = 0; i < n; i++) {
            Book b = new Book(() -> "t");
            int x = r.nextInt(6_000_000) - 3_000_000, z = r.nextInt(6_000_000) - 3_000_000, y = 20 + r.nextInt(200);
            Site s = null;
            int k = 1 + r.nextInt(6);
            for (int q = 0; q < k; q++) {
                Thing t = Thing.ALL[r.nextInt(Thing.ALL.length)];
                Clue c = new Clue("s" + q, x + q, y, z - q, 1, t, 1 + r.nextInt(40), "「来 " + x + " " + z + "」，写着坐标 " + x + ", " + z);
                c.age = Age.values()[r.nextInt(Age.values().length)];
                s = b.add(Gate.WORLD, c);
            }
            for (Ringer.Want w : Ringer.Want.values()) {
                Ringer.Ring g = Ringer.of(s, w);
                check(w != Ringer.Want.NONE || g == null, "关掉了就不响");
                if (g == null) continue;
                String text = g.title() + "\n" + Ringer.body(s, x + r.nextInt(300), z + r.nextInt(300), true);
                for (Matcher m = num.matcher(text); m.find(); ) {
                    double v = Math.abs(Double.parseDouble(m.group()));
                    boolean ok = v < 1000 || v == 2015 || v == 2023 || v == 2024 || v == 2025;
                    check(ok && !m.group().equals(String.valueOf(x)) && !m.group().equals(String.valueOf(z)), "手机上写了大数字：" + text);
                }
                check(!text.contains("写着坐标") && !text.contains("「"), "手机上写了牌子的字：" + text);
            }
        }
    }

    private static void supplies() {
        Lookout l = new Lookout();
        check(l.supplies(true, 300, 64, 0.9, 5) == null, "都够");
        check(l.supplies(true, 60, 64, 0.9, 5) != null, "烟花少了说一次");
        check(l.supplies(true, 50, 64, 0.9, 5) == null, "不会一直说");
        check(l.supplies(true, 300, 64, 0.1, 5) != null, "鞘翅快坏了");
        check(l.supplies(true, 300, 64, 0.1, 0) != null, "图腾用完了");
        check(l.supplies(true, 300, 64, 0.9, 0) == null, "说过了");
        l.supplies(true, 300, 64, 0.9, 3);
        check(l.supplies(true, 10, 64, 0.05, 0).contains("，"), "几样一起说");
        Lookout m = new Lookout();
        check(m.supplies(true, 0, 64, -1, 0) == null, "刚进来本来就没有的不说");
        check(m.supplies(false, 0, 64, -1, 0) == null, "没在飞不说");
        check(m.near("a", 1) && !m.near("a", 2) && !m.near("a", 500_000) && m.near("a", 5_000_000), "同一个人十分钟内只说一次");
    }

    /** 每秒看一次。走着的时候不响；原地抖、转小圈、撞墙都算卡住；说过以后隔几分钟再说，最多三次。 */
    private static void still(Random r, int n) {
        for (int i = 0; i < n; i++) {
            int minutes = 1 + r.nextInt(5), kind = r.nextInt(5);
            Still s = new Still();
            double x = r.nextInt(100_000) - 50_000, z = r.nextInt(100_000) - 50_000, a = r.nextDouble() * 6.28;
            long now = 1_000_000_000L + r.nextInt(1000);
            // 先好好走一段：最慢一秒半格，也不能响
            for (int t = 0; t < 900; t++) {
                double v = 0.5 + r.nextDouble() * 30;
                x += Math.cos(a) * v;
                z += Math.sin(a) * v;
                now += 1000;
                check(s.at(x, z, 0, minutes, now) == 0, "走着的时候不响");
            }
            // 然后卡住
            List<Integer> said = new ArrayList<>();
            double cx = x, cz = z;
            for (int t = 1; t <= 3600; t++) {
                now += 1000;
                if (kind == 1) { x = cx + r.nextInt(5) - 2; z = cz + r.nextInt(5) - 2; }
                if (kind == 2) { x = cx + 3 * Math.cos(t); z = cz + 3 * Math.sin(t) ; }
                if (kind == 3) x = cx + (t % 6) * 0.6;
                if (kind == 4) { x = cx + 7.6 * Math.sin(t / 3.0); z = cz + 7.6 * Math.sin(t / 5.0); } // 在十五格宽的地方里来回弹
                int m = s.at(x, z, 0, minutes, now);
                if (m > 0) {
                    said.add(t);
                    check(m >= minutes && Math.abs(m * 60 - t) <= 75, "说的分钟数对得上：" + m + " " + t);
                }
            }
            check(said.size() == 3, "卡一个小时说三次：" + said + " 方式" + kind);
            if (said.size() == 3) check(said.get(0) >= minutes * 60 - 12 && said.get(0) <= minutes * 60 + 90 && Math.abs(said.get(1) - said.get(0) - 300) <= 2 && Math.abs(said.get(2) - said.get(1) - 300) <= 2, "第一次按设好的分钟数，之后隔五分钟：" + said + " " + minutes);
            // 动起来又卡住，会重新说
            x += 100;
            check(s.at(x, z, 0, minutes, now += 1000) == 0, "动了就不响");
            check(s.at(x, z, 0, minutes, now + minutes * 60_000L - 1000) == 0 && s.at(x, z, 0, minutes, now + minutes * 60_000L) == minutes, "再卡住，重新开始数");
            s.reset();
            check(s.at(x, z, 0, minutes, now + 99_999_999) == 0, "清掉以后从头数");
            // 站着不动，可是一直在用键盘鼠标：不响。手离开以后才开始数；你回来碰过再走开的话，又重新数
            s = new Still();
            long hand = 0;
            for (int t = 0; t < 600; t++) {
                now += 1000;
                if (r.nextInt(20) == 0 || t % 50 == 0) hand = now;
                check(s.at(x, z, hand, minutes, now) == 0, "人就在电脑前，站着不动也响了");
            }
            for (int again = 0; again < 2; again++) {
                long from = hand;
                int first = -1, times = 0;
                for (int t = 0; t < 960; t++) {
                    now += 1000;
                    if (s.at(x, z, hand, minutes, now) > 0) {
                        times++;
                        if (first < 0) first = (int) ((now - from) / 1000);
                    }
                }
                check(times == 3 && first >= minutes * 60 && first <= minutes * 60 + 1, "手离开以后过了 " + first + " 秒才响，一共响了 " + times + " 次");
                hand = now;
            }
            // 有个功能一直在替你按键：半小时以后就不信了，真卡住照样响三次，不会一直响
            x += 100;
            List<Integer> late = new ArrayList<>();
            for (int t = 0; t < 4000; t++) {
                now += 1000;
                if (s.at(x, z, now, minutes, now) > 0) late.add(t);
            }
            check(late.size() == 3 && Math.abs(late.get(0) - 1800 - minutes * 60) <= 2 && late.get(1) - late.get(0) == 300 && late.get(2) - late.get(1) == 300, "一直有键在按，响的时候不对：" + late + " " + minutes);
        }
    }

    private static void where() {
        String[][] t = {{"0", "-10", "北"}, {"10", "0", "东"}, {"0", "10", "南"}, {"-10", "0", "西"}, {"10", "-10", "东北"}, {"10", "10", "东南"}, {"-10", "10", "西南"}, {"-10", "-10", "西北"}};
        for (String[] q : t) eq(Where.way(Double.parseDouble(q[0]), Double.parseDouble(q[1])), q[2], q[0] + "," + q[1]);
        eq(Where.far(999), "999 格", "近");
        eq(Where.far(3240), "3.2 千格", "中");
        eq(Where.far(345_000), "34.5 万格", "远");
        check(Where.road(Gate.WORLD, 30, 90000, 40, true) && Where.road(Gate.WORLD, 90000, -90030, 40, true) && !Where.road(Gate.WORLD, 9000, 90000, 40, true) && !Where.road(Gate.END, 0, 9000, 40, false) && Where.road(Gate.END, 0, 9000, 40, true), "大路");
        // 地狱里的环路：两边都要测，别的服务器没有
        int[][] on = {{7000, 1234}, {-6980, 6000}, {333, 29_010}, {35_000, 20_100}, {-62_490, 100}, {100, 125_020}, {24_990, 41_234}, {41_234, -5010}, {3_750_000, 1_234_567}, {15_600, 9390}, {-40_300, 84_680}, {123_456, -4444}};
        int[][] off = {{6500, 1234}, {31_500, 1700}, {52_300, 21_300}, {60_000, 41_300}, {126_000, 70_300}, {-123_456, -4444}};
        for (int[] p : on) check(Where.road(Gate.NETHER, p[0], p[1], 24, true), "环路上 " + p[0] + "," + p[1]);
        for (int[] p : off) check(!Where.road(Gate.NETHER, p[0], p[1], 24, true), "不在环路上 " + p[0] + "," + p[1]);
        check(!Where.road(Gate.NETHER, 7000, 1234, 24, false) && !Where.road(Gate.WORLD, 7000, 1234, 40, true), "只有 2b2t 的地狱里有环路");
        check(Where.spawn(Gate.NETHER, 600, 0, 5000) && !Where.spawn(Gate.NETHER, 700, 0, 5000) && !Where.spawn(Gate.WORLD, 0, 0, 0), "出生点");
    }
}
