package dadou.banyun.ui;

import com.mojang.blaze3d.Blaze3D;
import dadou.banyun.Diary;
import dadou.banyun.HuntModule;
import dadou.banyun.Stages;
import dadou.banyun.hunt.Age;
import dadou.banyun.hunt.Book;
import dadou.banyun.hunt.Clue;
import dadou.banyun.hunt.Gate;
import dadou.banyun.hunt.HuntSet;
import dadou.banyun.hunt.Ready;
import dadou.banyun.hunt.Rescue;
import dadou.banyun.hunt.Route;
import dadou.banyun.hunt.Site;
import dadou.banyun.hunt.Thing;
import dadou.banyun.hunt.Trip;
import dadou.banyun.hunt.Where;
import dadou.banyun.mc.MapPick;
import dadou.banyun.mc.Marks;
import dadou.banyun.mc.Navigator;
import dadou.banyun.mc.Rusher;
import dadou.banyun.mc.Scout;
import dadou.banyun.ui.Rows.Act;
import dadou.banyun.ui.Rows.Fact;
import dadou.banyun.ui.Rows.Row;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

import static dadou.banyun.ui.Look.GOOD;
import static dadou.banyun.ui.Look.WARN;
import static dadou.banyun.ui.Rows.cells;
import static dadou.banyun.ui.Rows.count;
import static dadou.banyun.ui.Rows.head;
import static dadou.banyun.ui.Rows.issue;
import static dadou.banyun.ui.Rows.item;
import static dadou.banyun.ui.Rows.setting;
import static dadou.banyun.ui.Rows.space;
import static dadou.banyun.ui.Rows.text;
import static dadou.banyun.ui.Rows.toggle;
import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 狩猎的四页：雷达、本子、找什么、飞行。 */
final class HuntPages {
    /** 本子看哪些、怎么排、是不是只看这个世界、一次摆多少条。换页再回来还是原来的样子。 */
    private static int which, order;
    private static boolean here;
    private static int limit = 30;
    /** 正在看详细的那一条。 */
    private static String opened = "";
    /** 问过一次「真的不要了吗」。 */
    private static boolean sure;

    private final Panel p;
    private final HuntModule h;

    HuntPages(Panel panel, HuntModule module) {
        this.p = panel;
        this.h = module;
    }

    private Site site() {
        return h.book().get(opened);
    }

    /** 正在看的那一条的名字，放进输入框里。 */
    String name() {
        Site s = site();
        return s == null ? "" : s.name;
    }

    void rename(String s) {
        Site x = site();
        if (x != null) h.book().name(x, s.strip(), System.currentTimeMillis());
    }

    void close() {
        opened = "";
        sure = false;
    }

    private void open(Site s) {
        opened = s.id;
        sure = false;
        p.retitle(s.name);
        p.go(Panel.Page.BOOK);
    }

    /** 还有几个像基地的地方没去过。 */
    int fresh() {
        if (h.book().version() == counted) return unseen;
        counted = h.book().version();
        int n = 0;
        for (Site s : h.book().all()) if (s.state == Site.State.NEW && s.level().compareTo(Site.Level.BASE) >= 0) n++;
        return unseen = n;
    }

    /** 数的时候本子是第几版，数出来几个。 */
    private int counted = -1, unseen;

    private static boolean inside() {
        return mc.player != null && mc.level != null;
    }

    private static String where(Site s) {
        return inside() && s.dim.equals(Scout.dim()) ? Where.from(mc.player.getX(), mc.player.getZ(), s.x(), s.z()) : "";
    }

    // ------------------------------------------------------------------ 雷达

    void radar(List<Row> rows) {
        boolean on = h.isActive();
        List<Site> all = List.copyOf(h.book().all());
        int[] n = new int[4];
        for (Site s : all) n[s.level().ordinal()]++;
        int[] t = h.tally();
        Act turn = on ? Act.risky("停下", h::toggle) : Act.main("开始找", h::toggle);
        List<Act> acts = new ArrayList<>(List.of(turn, Act.of("翻本子", () -> {
            close();
            p.go(Panel.Page.BOOK);
        })));
        String sub = !on ? "打开以后照常飞、照常挂机就行，路过的地方它自己会看。" : t[1] + t[2] == 0 ? "照常飞就行，路过的地方它自己会看。" : "这次找到 " + (t[1] > 0 ? t[1] + " 个基地" : "") + (t[1] > 0 && t[2] > 0 ? "、" : "") + (t[2] > 0 ? t[2] + " 个可疑的地方" : "") + "。";
        rows.add(Cards.radar(sweep(all, on), on ? "正在找" : "没在找", on ? GOOD : WARN, sub, acts,
            List.of(new Fact(String.valueOf(h.scout().total()), "看过的区块"), new Fact(String.valueOf(n[2] + n[3]), "本子里的基地"), new Fact(String.valueOf(n[1]), "可疑的地方"), new Fact(String.valueOf(n[0]), "零碎的线索")), this::open));
        if (!h.loaded()) rows.add(text("正在翻本子……", 0));
        List<Site> l = new ArrayList<>(all);
        l.removeIf(s -> s.level() == Site.Level.SCRAP);
        l.sort(Comparator.comparingLong((Site s) -> -s.found));
        rows.add(head("最近找到的"));
        if (l.isEmpty()) {
            int far = h.set().rules.spawn;
            rows.add(text("还没有。" + (far > 0 ? "离出生点 " + far + " 格以内到处都是别人丢的东西，那里不记，飞远一点再看。" : "飞出去逛逛就有了。"), 0));
            return;
        }
        for (Site s : l.subList(0, Math.min(5, l.size()))) rows.add(card(s));
        if (l.size() > 5) rows.add(setting("还有 " + (l.size() - 5) + " 处", "都在本子里。", Rows.button(Act.of("翻本子", () -> {
            close();
            p.go(Panel.Page.BOOK);
        }))));
    }

    private Row card(Site s) {
        return Cards.site(s, where(s), h.shot()::get, () -> open(s));
    }

    private Cards.Sweep sweep(List<Site> all, boolean on) {
        Cards.Sweep w = new Cards.Sweep();
        w.on = on;
        if (!inside()) return w;
        String dim = Scout.dim();
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ(), cx = px >> 4, cz = pz >> 4, r = Cards.Sweep.R, n = r * 2 + 1;
        w.facing = Math.floorMod(Math.round(mc.player.getYRot() / 45), 8);
        for (int u = 0; u < n; u++) for (int v = 0; v < n; v++) {
            int x = cx + u - r, z = cz + v - r;
            if (!h.scout().covered().contains(Scout.at(x, z))) continue;
            int c = 0xFF2E3829;
            String land = h.finder().lands.name(dim, x, z), tip = "";
            if (!land.isEmpty()) {
                c = Look.mix(c, Cards.LAND, 0.6);
                tip = land + "（天然的）";
            }
            Site s = h.book().holding(dim, Clue.chunk(x, z));
            Clue q = s == null ? null : s.clues.get(Clue.chunk(x, z));
            if (q != null && !q.has.isEmpty()) {
                c = Look.mix(c, Cards.color(s), 0.3 + 0.5 * Math.min(1, q.worth() / 25));
                StringBuilder b = new StringBuilder();
                q.has.entrySet().stream().sorted(Comparator.comparingDouble((Map.Entry<Thing, Integer> e) -> -e.getKey().worth(e.getValue()))).limit(3)
                    .forEach(e -> b.append(b.isEmpty() ? "" : "、").append(e.getKey().label).append(' ').append(e.getValue()));
                tip = b.toString();
            }
            w.cell[u][v] = c;
            if (tip.isEmpty()) {
                String a = h.finder().lands.age(dim, x, z).label(h.tb());
                if (!a.isEmpty()) tip = a + "的地形";
            }
            w.tip[u][v] = Where.from(px, pz, x * 16 + 8, z * 16 + 8) + (tip.isEmpty() ? "" : "：" + tip);
        }
        for (Site s : all) {
            if (!s.dim.equals(dim) || s.level() == Site.Level.SCRAP || w.dots.size() >= 60) continue;
            double dx = (s.x() >> 4) - cx, dz = (s.z() >> 4) - cz, d = Math.sqrt(dx * dx + dz * dz);
            if (d > 200) continue;
            boolean out = d > r - 0.5;
            double k = out ? (r - 0.6) / d : 1;
            w.dots.add(new Cards.Dot((int) Math.round(r + dx * k), (int) Math.round(r + dz * k), s, out));
        }
        return w;
    }

    // ------------------------------------------------------------------ 本子

    void book(List<Row> rows) {
        Site s = site();
        if (!opened.isEmpty() && s == null) close();
        if (s != null) {
            one(rows, s);
            return;
        }
        String dim = inside() ? Scout.dim() : "";
        List<Site> l = new ArrayList<>();
        int[] n = new int[4];
        for (Site q : h.book().all()) {
            if (here && !q.dim.equals(dim)) continue;
            n[q.level().ordinal()]++;
            Site.Level v = q.level();
            if (which == 0 ? v.compareTo(Site.Level.BASE) >= 0 : which == 1 ? v == Site.Level.HINT : which == 2 ? v == Site.Level.SCRAP : q.state == Site.State.NEW && v != Site.Level.SCRAP) l.add(q);
        }
        rows.add(setting("看哪些", "基地 " + (n[2] + n[3]) + " 条，可疑 " + n[1] + " 条，零碎 " + n[0] + " 条。", cells(List.of("基地", "可疑", "零碎", "没去过的"), which, i -> {
            which = i;
            limit = 30;
            p.rise();
        })));
        rows.add(setting("哪些排前面", "", cells(List.of("新找到的", "离得近的", "分数高的"), order, i -> {
            order = i;
            p.rise();
        })));
        rows.add(setting("只看这个世界", "", toggle(here, () -> {
            here = !here;
            p.rise();
        })));
        rows.add(space(0.3));
        if (!h.tb()) {
            String name = h.shelfName(), gap = name.charAt(0) < 128 ? " " : "";
            rows.add(text("这是" + gap + name + gap + "的本子，和 2b2t 的分开记。", 0));
        }
        if (!h.loaded()) rows.add(text("正在翻本子……", 0));
        if (l.isEmpty()) {
            rows.add(text(which == 2 ? "没有零碎的线索。" : "这里还是空的。" + (h.isActive() ? "" : "先去「雷达」那一页点「开始找」。"), 0));
            return;
        }
        double px = inside() ? mc.player.getX() : 0, pz = inside() ? mc.player.getZ() : 0;
        l.sort(order == 0 ? Comparator.comparingLong((Site q) -> -q.found) : order == 1 ? Comparator.comparingDouble((Site q) -> q.dim.equals(dim) ? q.far(px, pz) : 1e9 + q.far(0, 0)) : Comparator.comparingInt((Site q) -> -q.score()));
        for (Site q : l.subList(0, Math.min(limit, l.size()))) rows.add(card(q));
        if (l.size() > limit) rows.add(setting("还有 " + (l.size() - limit) + " 条", "", Rows.button(Act.of("再看 30 条", () -> limit += 30))));
        if (which == 2) rows.add(setting("清掉零碎的", "只清这一类，你起过名字、拍过照、去过的都留着。不清也行，最多留两千多条，最久没见的会自己清掉。", Rows.button(Act.risky("清掉", () -> h.info("清掉了 " + h.book().sweep(System.currentTimeMillis()) + " 条零碎的线索")))));
    }

    /** 一条详细的。 */
    private void one(List<Row> rows, Site s) {
        long now = System.currentTimeMillis();
        String where = where(s);
        rows.add(setting(s.title(), Gate.title(s.dim) + "　" + s.x() + ", " + s.y() + ", " + s.z() + (where.isEmpty() ? "" : "　" + where), Rows.button(Act.of("回到本子", () -> {
            close();
            p.rise();
        }))));
        rows.add(Cards.photo(s, h.shot()::get, h.set().photo ? "还没有照片。走近了、正对着它的时候会自动拍" : "还没有照片。走近了点「拍一张」"));
        List<Act> l = new ArrayList<>();
        l.add(Act.main("复制坐标", () -> {
            mc.keyboardHandler.setClipboard(s.x() + " " + s.y() + " " + s.z());
            h.info("坐标复制好了");
        }));
        l.add(Act.of("加到路线", () -> {
            String no = h.stages().add(s);
            h.info(no.isEmpty() ? "加到阶段飞行的路线里了，是第 " + h.stages().route().data().stops.size() + " 个点。到「飞行」那一页开始飞" : "没加上：" + no);
        }));
        l.add(Act.of("拍一张", () -> {
            mc.gui.setScreen(null); // 先关掉面板，照片上才没有它
            h.photo(s);
            h.info("拍好了，在本子第 " + s.no + " 条里");
        }).when(inside() && s.dim.equals(Scout.dim())));
        l.add(sure ? Act.risky("真的不要了", () -> {
            h.ban(s);
            close();
            p.rise();
            h.info("不要了。那片地方以后也不会再记，想要回来的话在「找什么」最下面");
        }) : Act.risky("不要这里了", () -> sure = true));
        rows.add(buttons(l));
        rows.add(setting("去过没有", "走到跟前待几秒，会自己记成去过了。", cells(List.of(Site.State.NEW.label, Site.State.SEEN.label, Site.State.EMPTY.label), s.state.ordinal(), i -> h.book().state(s, Site.State.values()[i], System.currentTimeMillis()))));
        rows.add(p.naming("点这里写"));
        if (h.marks().ok()) rows.add(setting("标到地图上", s.level() == Site.Level.SCRAP ? "零碎的线索不往地图上标。" : "在 Xaero 的小地图和大地图上都看得到。", toggle(s.map, () -> h.book().map(s, !s.map, System.currentTimeMillis()))));

        rows.add(head("凭什么这么说"));
        rows.add(Cards.proof(s));
        List<Clue> said = s.said();
        Set<String> seen = new LinkedHashSet<>();
        List<Row> say = new ArrayList<>();
        String land = Age.say(s.ages(), h.tb());
        if (!land.isEmpty()) say.add(item("", land));
        for (Clue c : said) {
            boolean area = c.key.startsWith("c");
            if (!seen.add(area ? c.text : c.text + c.key)) continue;
            say.add(item("", c.text + (area ? "" : "（" + c.x + ", " + c.y + ", " + c.z + "）")));
            if (c.has.containsKey(Thing.GATE)) {
                Site o = Gate.match(h.book(), s.dim, c.x, c.z);
                if (o != null) say.add(item("", "穿过去就是本子里的「" + o.title() + "」，那边也有一扇门正好对得上"));
            }
            if (say.size() >= 40) break;
        }
        if (!say.isEmpty()) {
            rows.add(head("线索"));
            rows.addAll(say);
            if (said.size() > say.size() + 8) rows.add(text("还有一些差不多的，就不全写了。", 0));
        }
        rows.add(space(0.5));
        rows.add(text(Where.ago(now - s.found) + "找到，" + (s.by.isEmpty() ? "" : "是 " + s.by + " 看到的，") + Where.ago(now - s.seen) + "又看过。", 0));
    }

    /** 只有一排按钮的一行。 */
    private static Row buttons(List<Act> l) {
        return new Row() {
            private final Rows.Acts a = new Rows.Acts(l);

            @Override
            void layout() {
                a.layout(z, width);
                height = a.height + z.em(0.9);
            }

            @Override
            void draw(Brush b, int x, int y) {
                a.draw(b, x, y);
            }

            @Override
            boolean click(int mx, int my) {
                return a.click(mx, my);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                a.words(z, to);
            }
        };
    }

    // ------------------------------------------------------------------ 找什么

    private void feature(List<Row> rows, Item icon, String label, String what, boolean on, Runnable flip) {
        rows.add(Cards.feature(icon, label, what, toggle(on, () -> {
            flip.run();
            h.saved(true);
        })));
    }

    private void flip(List<Row> rows, String label, String what, boolean on, Runnable flip) {
        rows.add(setting(label, what, toggle(on, () -> {
            flip.run();
            h.saved(false);
        })));
    }

    private void num(List<Row> rows, String label, int value, String unit, int step, boolean look, IntConsumer set, String what) {
        rows.add(setting(label, what, count(value + unit, () -> {
            set.accept(value - step);
            h.saved(look);
        }, () -> {
            set.accept(value + step);
            h.saved(look);
        })));
    }

    void find(List<Row> rows) {
        HuntSet.Data d = h.set();
        var r = d.rules;
        rows.add(space(0.2));
        rows.add(text("找到的都记进同一本本子，挨得近的合成一条。", 0));
        rows.add(space(0.2));
        feature(rows, Items.CHEST, "基地打分", "箱子、潜影盒、信标、床、机器都算分。天然建筑里本来就有的一样一样扣掉，多出来的才算人放的。", r.base, () -> r.base = !r.base);
        feature(rows, Items.OBSIDIAN, "拆掉的下界门", "拆得一块不剩的，靠隧道里留下的门形空气认出来，只有 2023 年 8 月以后生成的地狱才看得出，从来没人去过的地方不看。拆剩一半的、没点着的，到处都认得。", r.ghosts, () -> r.ghosts = !r.ghosts);
        feature(rows, Items.OAK_LOG, "放反的方块", "天然只会竖着的原木、玄武岩、深板岩横着放，还有手放的树叶。大橡树的横枝、村庄的房子不会算进来。", r.turned, () -> r.turned = !r.turned);
        feature(rows, Items.NAME_TAG, "不该在这儿的动物", "地狱里的牛羊、挂名牌的、有主人的、背着箱子的、圈养的，还有捡了好装备的怪。", r.animals, () -> r.animals = !r.animals);
        feature(rows, Items.OAK_SIGN, "读牌子", "隔着墙也读得到，写了什么、大概哪年放的都记下来，上面有坐标的会认出来。", r.signs, () -> r.signs = !r.signs);
        feature(rows, Items.ENDER_EYE, "下界门换算", "看到亮着的门，马上算出另一边在哪，标到那边的地图上。两边都见过的会自动配成一对。", r.gates, () -> r.gates = !r.gates);

        rows.add(head("不记哪些地方"));
        num(rows, "离出生点多近不记", r.spawn, " 格", 1000, true, v -> r.spawn = v, "按主世界算，地狱里自动除以 8。调到 0 就哪里都记。");
        rows.add(setting("大路边上不记", "四条直的、四条斜的，还有 2b2t 地狱里一圈一圈的环路，两边到处是路过的人丢的东西。", toggle(r.roads, () -> {
            r.roads = !r.roads;
            h.saved(true);
        })));
        num(rows, "自己家周围不记", d.home, " 格", 50, true, v -> d.home = v, "搬运助手里选好的珍珠点就当成自己家。别的家可以在本子里点「不要这里了」。");

        rows.add(head("找到以后"));
        flip(rows, "弹出小卡片", "屏幕右边滑出来一张，几秒后自己收回去。", d.toast, () -> d.toast = !d.toast);
        flip(rows, "响一声", "", d.sound, () -> d.sound = !d.sound);
        flip(rows, "走近了自动拍照", "拍的时候没有界面，存在 meteor-client 里 dadou-banyun 的 pictures 文件夹。", d.photo, () -> d.photo = !d.photo);
        rows.add(setting("标到 Xaero 地图上", !Marks.XAERO ? "没装 Xaero 的小地图，标不了。" : h.marks().ok() ? "可疑以上的才标。只是临时画上去，不会改动你自己的路标。" : "这个版本的 Xaero 标不上去，别的功能照常用。", toggle(d.map && h.marks().ok(), () -> {
            d.map = !d.map;
            h.saved(false);
        })));
        flip(rows, "画框", "箱子、门、放反的方块用框圈出来，记过的地方有一根光柱。", d.boxes, () -> d.boxes = !d.boxes);
        flip(rows, "把字写在画面上", "隔着墙也看得到：牌子上写了什么、哪年放的，门的另一边在哪，动物的主人是谁。", d.labels, () -> d.labels = !d.labels);
        flip(rows, "屏幕上的状态条", "看过多少区块、找到几处。和搬运助手的状态栏摆在一起，想换地方在「参数」里改。", d.hud, () -> d.hud = !d.hud);
        flip(rows, "查主人的名字", "主人不在线的时候，用游戏自己的办法去 Mojang 问一声。", d.owners, () -> d.owners = !d.owners);

        List<Book.Ban> bans = h.book().bans().stream().filter(b -> !b.off).toList();
        if (bans.isEmpty()) return;
        rows.add(head("不要的地方"));
        for (Book.Ban b : bans) rows.add(setting(b.title, Gate.title(b.dim) + "　" + (b.x1 + b.x2) / 2 + ", " + (b.z1 + b.z2) / 2 + "。以后再路过也不记。", Rows.button(Act.of("又想要了", () -> h.book().unban(b, System.currentTimeMillis())))));
    }

    // ------------------------------------------------------------------ 飞行

    private static final String WATCHING = "在看着", RESCUING = "正在自救", OFF = "自救关着", MISSING = "用不了", IDLE = "navigator 没开";

    private static final String FLAMES = "补烟花的时候可能正好落在火里。点右边的按钮，以后它会离火两格远。";

    void flight(List<Row> rows) {
        HuntSet.Data d = h.set();
        Rescue r = h.rescue();
        Boolean on = Navigator.on();
        boolean can = Navigator.here();
        String sum = r.stuck() == 0 ? "这次打开游戏以后还没卡过。" : "这次打开游戏以后卡住 " + r.stuck() + " 次，自己救回来 " + r.saved() + " 次。";
        List<Act> acts = new ArrayList<>();
        if (can && d.rescue && r.working()) acts.add(Act.risky("先别救", () -> r.drop("你点了「先别救」", true)));
        else if (can && d.rescue && Boolean.TRUE.equals(on)) acts.add(Act.main("现在就救", () -> {
            if (h.rescueNow()) p.onClose();
        }));
        if (!can) rows.add(Rows.hero(MISSING, WARN, "没找到 Singularity 的 navigator。装了它，或者等我跟上它的新版本，这里才有用。", acts));
        else if (!d.rescue) rows.add(Rows.hero(OFF, WARN, "navigator 卡住了不会帮你重新开。", acts));
        else if (r.working()) rows.add(Rows.hero(RESCUING, WARN, r.step().label + "。" + sum, acts));
        else rows.add(Rows.hero(Boolean.TRUE.equals(on) ? WATCHING : IDLE, GOOD, (Boolean.TRUE.equals(on) ? "" : "打开它飞地狱，我就跟着看。") + sum, acts));

        route(rows);
        rows.add(head("挂机前看一眼"));
        for (Ready.Item i : h.ready()) rows.add(issue(i.ok() ? GOOD : WARN, i.what() == Ready.What.FIRE && !i.ok() ? FLAMES : i.say(), i.ok() ? null : i.what() == Ready.What.PHONE ? Act.of("去设置", () -> p.go(Panel.Page.PHONE)) : i.what() == Ready.What.FIRE ? Act.of("替我加上", h::shun) : null));
        long seen = Rusher.saved();
        if (seen > 0) rows.add(text("RusherHack 开没开，看的是它 " + Trip.time(System.currentTimeMillis() - seen) + "前存的设置。它隔几分钟才存一次，刚改过的话等等再看。", 0));
        rows.add(space(0.4));
        flip(rows, "走开以后提醒一次", "你走开两分半钟、navigator 也飞起来以后，上面要是还有没开的，就发到手机上。", d.remind, () -> d.remind = !d.remind);
        if (!h.last().isEmpty()) {
            rows.add(head("上一趟挂机"));
            for (String s : h.last()) rows.add(item("", s));
        }

        rows.add(head("飞行自救"));
        flip(rows, "卡住了自己救", "Singularity 的 navigator 在地狱里飞，卡住了就替你关掉再开，不用人在电脑前。狩猎没打开也管用。", d.rescue, () -> d.rescue = !d.rescue);
        num(rows, "几分钟没动算卡住", d.stuckMinutes, " 分钟", 1, false, v -> d.stuckMinutes = v, "一直没走出 8 格就算。更快的：半空不动 8 秒，小缝里来回弹 20 秒，不动还掉血 3 秒，摸清了的两种卡法半分钟。");

        rows.add(head("它会怎么做"));
        rows.add(item("1", "先关掉再开。在空中的话马上开回来，不会掉下去；8 秒还没动就再来一次。撞墙掉血的话不硬飞，先落地。"));
        rows.add(item("2", "还卡，就走去一个四周够宽、头顶没东西、通得出去的地方再起飞。绕开岩浆、火、岩浆块、灵魂沙、要塞、猪灵堡垒，还有猪灵、疣猪兽这些怪。"));
        rows.add(item("3", "这个地方飞不走就换一个，最多换 6 个。走不出去的话会挖开挡路的方块。"));
        rows.add(item("4", "都不行就响手机，3 分钟后从头再来，不会停手。烟花或鞘翅没了要你来补，也会响。"));
        rows.add(item("5", "它飞进死胡同会自己改目的地、说到了就停。会认出来，走出去接着飞原来的地方。"));
        rows.add(item("6", "蹭到一条细细的岩浆，马上往旁边挪开。救到一半掉线的话，连回来接着飞。"));

        rows.add(head("日志"));
        rows.add(setting("什么都记下来了", "飞行怎么卡的、怎么救的，被什么弄伤的，搬运做到哪一步，什么时候掉线，出过什么错。遇到 bug 告诉 Claude 一声，它自己会去看。里面有真坐标，别发给不认识的人。",
            Rows.button(Act.of("打开文件夹", HuntPages::logs))));
    }

    // ------------------------------------------------------------------ 阶段飞行

    private static final String ROUTE = "阶段飞行", EMPTY = "填几个目标点。navigator 飞到一个，自动接着飞下一个。卡住自救、掉线连回来接着飞，都照常。",
        ENDS = "停下：就停在最后一个点。关掉游戏：等 15 秒就关，中间动一下鼠标就不关了。飞回出发点：回到点「开始飞」时站的地方。再飞一圈：从第一个点重新飞，一直转到你停下。",
        OVER = "打开以后，新填的点算主世界的坐标，在地狱里飞会自动除以 8。在地图上点的、从本子里加的不用管，它们自己知道是哪个世界的。",
        SKIP = "某个点 20 分钟都没能靠近，后面又还有点，就跳过去飞下一个，同时发到手机。最后一个点不跳，照旧一直试。",
        TELL = "关着的话，只有飞完、跳过、停住的时候才发。",
        WAIT = "0 秒：中间的点不落地，飞到附近就直接转去下一个，最快也最稳，不用在陌生的地方再起飞一次。调大：先落地，停这么久再飞下一个，想把四周看全、拍好照就用这个。",
        MAP = "在 Xaero 的大地图上按住 Alt 点右键，那个位置直接加进来；按住 Alt 和 Shift 点右键，撤掉最后一个。路线上的点在地图上有编号。",
        STOPPED = "停下以后，navigator 会把正在飞的这一段飞完，不再飞下一个。想马上停，直接关掉它。";
    /** 路线上的点一次最多摆这么多行。 */
    private static final int SHOWN = 40;

    private void route(List<Row> rows) {
        Stages st = h.stages();
        Route r = st.route();
        Route.Data d = r.data();
        rows.add(head(ROUTE));
        boolean can = Navigator.here();
        int quit = st.closingIn(), all = d.stops.size();
        boolean half = r.held() || d.next > 0 && d.next < all;
        double px = mc.player == null ? 0 : mc.player.getX(), pz = mc.player == null ? 0 : mc.player.getZ();
        String dim = Scout.dim();
        String say = quit >= 0 ? "路线飞完了，" + quit + " 秒后关掉游戏。动一下鼠标就不关了。"
            : r.on() ? r.title() + "。" + r.sub(px, pz) + "。"
            : r.held() ? r.title() + "：" + d.why + "。点「接着飞」继续。"
            : all == 0 ? EMPTY
            : "一共 " + all + " 个点" + (d.next >= all ? "，上次都飞完了。" : d.next > 0 ? "，飞到了第 " + d.next + " 个。" : "，还没开始飞。");
        rows.add(issue(r.held() || quit >= 0 ? WARN : GOOD, say, null));
        List<Act> acts = new ArrayList<>();
        if (r.on()) {
            acts.add(Act.of("下一段", () -> warn(st.skip())));
            acts.add(Act.risky("停下路线", st::stop));
        } else if (all > 0) {
            acts.add(Act.main(half ? "接着飞" : "开始飞", () -> warn(st.start(false))).when(can));
            if (half) acts.add(Act.of("从头飞", () -> warn(st.start(true))).when(can));
        }
        if (!acts.isEmpty()) rows.add(buttons(acts));
        if (r.on()) rows.add(text(STOPPED, 0));
        for (int i = 0; i < all && i < SHOWN; i++) {
            Route.Stop s = d.stops.get(i);
            int[] t = Route.spot(s, dim.isEmpty() ? d.dim : dim);
            String where = s.x + ", " + s.z + (s.w == 1 ? "（主世界）" : s.w == 2 ? "（地狱）" : "") + (t[0] != s.x || t[1] != s.z ? "，在这边是 " + t[0] + ", " + t[1] : "");
            String state = s.at > 0 ? "到了" : s.skipped ? "跳过了" : r.on() && i == d.next ? "正在飞" : mc.player == null ? "" : "离你 " + Trip.dist(Math.hypot(t[0] - px, t[1] - pz));
            int no = i;
            boolean fixed = i < d.next || r.on() && i == d.next;
            rows.add(setting((i + 1) + "　" + (s.name.isEmpty() ? where : s.name), (s.name.isEmpty() ? "" : where + "　") + state,
                fixed ? Rows.button(Act.of("删掉", () -> st.remove(no))) : cells(List.of("上移", "删掉"), -1, k -> {
                    if (k == 0) st.up(no);
                    else st.remove(no);
                })));
        }
        if (all > SHOWN) rows.add(text("后面还有 " + (all - SHOWN) + " 个点，没有摆出来。", 0));
        rows.add(p.stopping("比如 1200 -3400"));
        List<Act> more = new ArrayList<>();
        more.add(Act.main("加上", this::stopAdd));
        more.add(Act.of("本子里没去过的都加上", () -> {
            int n = st.unseen();
            h.info(n == 0 ? "本子里没有能加的：要可疑以上、还没去过、在这个世界能飞到的" : "从本子里加了 " + n + " 个点，已经排成近路");
        }));
        more.add(Act.of("排成近路", st::tidy).when(all - d.next > 1));
        more.add(Act.risky("清空", st::clear).when(all > 0));
        rows.add(buttons(more));
        if (MapPick.able()) rows.add(text(MAP, 0));
        rows.add(setting("最后一个点到了以后", ENDS, cells(List.of("停下", "关掉游戏", "飞回出发点", "再飞一圈"), d.end, i -> {
            d.end = i;
            st.save();
        })));
        rows.add(setting("填的是主世界的坐标", OVER, toggle(d.over, () -> {
            d.over = !d.over;
            st.save();
        })));
        rows.add(setting("飞不到就跳过", SKIP, toggle(d.skip, () -> {
            d.skip = !d.skip;
            st.save();
        })));
        rows.add(setting("每到一个点都发手机", TELL, toggle(d.tell, () -> {
            d.tell = !d.tell;
            st.save();
        })));
        rows.add(setting("每个点停几秒", WAIT, count(d.wait + " 秒", () -> {
            d.wait = Math.max(0, d.wait - 5);
            st.save();
        }, () -> {
            d.wait = Math.min(600, d.wait + 5);
            st.save();
        })));
    }

    /** 把输入框里填的点加进路线。 */
    void stopAdd() {
        String s = p.stopText();
        if (s.isBlank()) {
            h.warn("先在输入框里填坐标：x 和 z，中间用空格隔开");
            return;
        }
        String no = h.stages().add(s);
        if (!no.isEmpty()) h.warn("没加上：" + no);
    }

    private void warn(String s) {
        if (!s.isEmpty()) h.warn(s);
    }

    private static void logs() {
        Path f = Diary.file();
        if (f == null) return;
        try {
            Files.createDirectories(f.getParent());
        } catch (IOException e) {
            return;
        }
        Blaze3D.openPath(f.getParent());
    }

    // ------------------------------------------------------------------ 提前准备的字

    void words(List<Row> rows, Size z, BiConsumer<Ink.Face, String> to) {
        radar(rows);
        find(rows);
        flight(rows);
        to.accept(z.head, WATCHING + RESCUING + OFF + MISSING + IDLE + "0123456789");
        to.accept(z.body, "先别救现在就飞行自");
        to.accept(z.body, ROUTE + "下一段停下路线接着飞开始飞从头飞上移删掉加上本子里没去过的都加上排成近路清空停下关掉游戏飞回出发点再飞一圈到了跳过了正在飞离你万格（主世界）（地狱），在这边是0123456789-");
        to.accept(z.small, EMPTY + ENDS + OVER + SKIP + TELL + WAIT + MAP + STOPPED + "路线飞完了秒后关掉游戏。动一下鼠标就不关了一共个点上次都飞完了飞到了第还没开始飞点「接着飞」继续后面还有没有摆出来这一段还有全程大约分钟小时等 navigator 先到你定的地方到了，马上飞停在第段回出发点那一段上次没飞完你关了人死了一次换了世界开始搬运了用不了叫不动老是自己停");
        to.accept(z.small, "没找到的。装了它，或者等我跟上新版本，这里才有用navigator 卡住了不会帮你重新开打掉狱就跟着看次游戏以后还过自己回来0123456789" + String.join("", java.util.Arrays.stream(Rescue.Step.values()).map(q -> q.label).toList()));
        for (Rescue.Step q : Rescue.Step.values()) to.accept(z.body, q.label);
        for (boolean b : new boolean[]{true, false}) for (Ready.Item i : Ready.look(new Ready.State(b, b, b, b ? 11.5f : 0, b, b, b, b))) to.accept(z.body, i.say());
        to.accept(z.body, "血少的时候会自己下线。");
        to.accept(z.body, FLAMES + "上一趟挂机去设置替我加上你走开的里飞了用个烟花补次没有卡住过都自己救回来掉线一共在外面最后是因为血少下伤得重找到可疑地方本子分钟小时万格0123456789.→");
        rows.add(issue(GOOD, "", null));
        for (Site.Level l : Site.Level.values()) {
            to.accept(z.head, l.found());
            to.accept(z.body, l.label);
        }
        for (Thing t : Thing.ALL) {
            to.accept(z.body, t.label);
            to.accept(z.small, t.label);
        }
        to.accept(z.head, "正在找没0123456789");
        to.accept(z.body, "看哪些基地可疑零碎没去过的哪些排前面新找到离得近分数高只看这个世界清掉再看条还有回到本子复制坐标拍一张不要里了真起名字点写标地图上去过没有凭什么么说线索又看过是找到刚刚分钟小时天前狩猎中看过区块处搬空这里还是空的先去雷达那一页开始");
        to.accept(z.small, "主世界地狱末地东西南北格千万就在这里刚刚分钟小时天前没去过去过了搬空了本子第条还没有照片走近了正对着它的时候会自动拍像基地的程度找到零碎的线索不往地图上标小和大都看得到写了就用你起的名字好记到跟前待几秒会自己成"
            + "村庄要塞废弃矿井下界堡垒遗迹末地城海底神殿林地府邸试炼密室远古沙漠丛林庙雪屋沼泽小传送门沉船掠夺者前哨站古营牢天然：，。（）0123456789-");
    }
}
