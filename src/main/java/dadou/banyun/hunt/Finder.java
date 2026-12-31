package dadou.banyun.hunt;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 把看到的东西变成线索，交给本子。这里不碰游戏，所以能单独拿出来测。 */
public final class Finder {
    /** 哪些功能开着，哪些地方不记。 */
    public static final class Rules {
        /** 基地打分、拆掉的门、放反的方块、动物、牌子、下界门。 */
        public boolean base = true, ghosts = true, turned = true, animals = true, signs = true, gates = true;
        /** 离出生点多近不记（主世界的格子）。 */
        public int spawn = 5000;
        /** 大路边上不记。 */
        public boolean roads = true;
        /** 手机响到什么程度。 */
        public Ringer.Want ring = Ringer.Want.KEY;

        public void fix() {
            spawn = Math.max(0, Math.min(200_000, spawn));
            if (ring == null) ring = Ringer.Want.KEY;
        }

        /** 出生点附近，到处都是人。 */
        public boolean crowd(String dim, int x, int z) {
            return Where.spawn(dim, x, z, spawn);
        }

        /** 这里不值得记。 */
        public boolean dull(String dim, int x, int z, boolean tb) {
            return Where.spawn(dim, x, z, spawn) || roads && Where.road(dim, x, z, dim.equals(Gate.NETHER) ? 24 : 40, tb);
        }
    }

    /** 自己家。 */
    public interface Home {
        boolean at(String dim, int x, int z);
    }

    /** 一扇门的轮廓，画框用。 */
    public record Outline(int x1, int y1, int z1, int x2, int y2, int z2, boolean lit) {
    }

    public final Lands lands;
    public final Book book;
    public final Rules rules;
    public Home home = (d, x, z) -> false;

    private String dim = "";
    /** 眼前这些区块里要画出来的位置、门的轮廓。 */
    private final Map<Long, List<Raw.Spot>> spots = new LinkedHashMap<>();
    private final Map<String, Outline> outlines = new LinkedHashMap<>();
    /** 每条线索是凭哪几种方块算出来的，写日志用。以后发现记错了，看它就知道错在哪。 */
    public final ArrayDeque<String> notes = new ArrayDeque<>();
    /** 刚看到过东西的那几条，等着看要不要说一声。 */
    public final Set<String> hot = new LinkedHashSet<>();

    public Finder(Lands lands, Book book, Rules rules) {
        this.lands = lands;
        this.book = book;
        this.rules = rules;
    }

    private void enter(String d) {
        if (d.equals(dim)) return;
        dim = d;
        spots.clear();
        outlines.clear();
    }

    /** 换了服务器，以前看到的全忘掉。 */
    public void forget() {
        dim = "";
        spots.clear();
        outlines.clear();
        hot.clear();
        lands.forget();
    }

    /** 附近要画出来的位置。 */
    public List<Raw.Spot> spots(String d, int cx, int cz, int radius) {
        if (!d.equals(dim)) return List.of();
        List<Raw.Spot> l = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) l.addAll(spots.getOrDefault(Lands.at(cx + x, cz + z), List.of()));
        return l;
    }

    public Collection<Outline> outlines(String d) {
        return d.equals(dim) ? outlines.values() : List.of();
    }

    /** 数完了一个区块。 */
    public void seen(Desk.Seen s) {
        Raw r = s.raw();
        enter(r.dim);
        for (Clue c : lands.put(r)) give(r.dim, c);
        for (Frames.Frame f : s.frames()) frame(r.dim, f, r.at);
        for (String k : s.wrong()) undo(r.dim, k, r.at);
    }

    /** 以前的版本把天然的薄空气记成了拆掉的门，现在看清楚了，划掉。你去过的地方不动，那里可能是你自己挖过。 */
    private void undo(String dim, String key, long at) {
        Site s = book.holding(dim, key);
        if (s == null || s.state != Site.State.NEW) return;
        Clue c = s.clues.get(key);
        if (c == null || !c.has.containsKey(Thing.GHOST)) return;
        book.add(dim, new Clue(key, c.x, c.y, c.z, at));
        outlines.remove(key);
    }

    /** 关掉的功能，它的那几样不交。 */
    private void give(String dim, Clue c) {
        if (!rules.base) c.has.keySet().removeIf(t -> t != Thing.TURNED && t != Thing.LEAVES);
        if (!rules.turned) c.has.keySet().removeIf(t -> t == Thing.TURNED || t == Thing.LEAVES);
        Site s = put(dim, c);
        String[] at = c.key.substring(1).split(",");
        int cx = Integer.parseInt(at[0]), cz = Integer.parseInt(at[1]);
        if (s != null && !c.has.isEmpty() && notes.size() < 50) notes.add("本子第 " + s.no + " 条，" + c.x + ", " + c.y + ", " + c.z + "：" + lands.why(cx, cz));
        List<Raw.Spot> l = s == null ? List.of() : lands.spots(cx, cz, c.has.keySet());
        if (l.isEmpty()) spots.remove(Lands.at(cx, cz));
        else spots.put(Lands.at(cx, cz), l);
        if (spots.size() > 3000) spots.remove(spots.keySet().iterator().next());
    }

    /** 交一条线索。返回记进了哪一条，没记就是 null。 */
    public Site put(String dim, Clue c) {
        if (!c.has.isEmpty() && (rules.dull(dim, c.x, c.z, lands.place.tb()) || home.at(dim, c.x, c.z))) return null;
        // 动物会走，它脚下的地形说明不了什么
        if (!c.has.isEmpty() && !c.key.startsWith("e")) {
            Age a = lands.age(dim, c.x >> 4, c.z >> 4);
            if (a != Age.UNKNOWN) c.age = a;
        }
        Site s = book.add(dim, c);
        if (s != null && !c.has.isEmpty() && c.at - s.seen < 1000) hot.add(s.id);
        return s;
    }

    private void frame(String dim, Frames.Frame f, long at) {
        boolean lit = f.kind() == Frames.Kind.LIT;
        if (lit ? !rules.gates : !rules.ghosts) return;
        if (dim.equals(Gate.END)) return;
        int x = f.midX(), z = f.midZ();
        // 废弃传送门天然就缺一块少一块
        if (!lit && f.kind() != Frames.Kind.GHOST && lands.in(dim, x >> 4, z >> 4, Land.RUINED)) return;
        String s = switch (f.kind()) {
            case LIT -> "亮着的下界门";
            case FULL -> "没点着的门框，黑曜石都在";
            case HALF -> "拆剩的门框，还有 " + f.left() + " 块黑曜石";
            case GHOST -> "这里有过一扇下界门，拆得一块不剩" + (f.usual() ? "" : "，原来有 " + f.w() + " 格宽、" + f.h() + " 格高");
        };
        Thing t = lit ? Thing.GATE : f.kind() == Frames.Kind.GHOST ? Thing.GHOST : Thing.HALF;
        if (put(dim, new Clue(f.key(), x, f.y(), z, at, t, 1, s + "。" + Gate.say(dim, x, z))) == null) return;
        outlines.put(f.key(), new Outline(f.x(), f.y(), f.z(), f.x() + (f.alongX() ? f.w() : 1), f.y() + f.h(), f.z() + (f.alongX() ? 1 : f.w()), lit));
        if (outlines.size() > 1000) outlines.remove(outlines.keySet().iterator().next());
    }

    /** 读到了一块牌子。 */
    public Site sign(String dim, int x, int y, int z, Slate.Read r, long at) {
        if (!rules.signs) return null;
        Thing t = r.era() == Slate.Era.OLD || r.era() == Slate.Era.LIKELY ? Thing.OLD_SIGN : Thing.SIGN;
        String s = r.text().isEmpty() ? "空牌子" : "「" + r.text() + "」";
        if (r.era() != Slate.Era.UNSURE) s += (r.text().isEmpty() ? "，" : "") + r.era().label + "牌子";
        for (int[] p : r.spots()) s += "，写着坐标 " + p[0] + ", " + p[1];
        return put(dim, new Clue(Clue.spot('s', x, y, z), x, y, z, at, t, 1, s));
    }

    /** 看到了一只不一般的动物。id 是它的编号，同一只只算一次。 */
    public Site animal(String dim, String id, int x, int y, int z, Thing t, String text, long at) {
        if (!rules.animals) return null;
        String k = "e" + id;
        Site s = book.holding(dim, k);
        if (s != null) {
            // 它一直在走来走去，没走远就不用改
            Clue o = s.clues.get(k);
            if (o != null && o.text.equals(text) && o.has.containsKey(t) && Math.abs(o.x - x) <= 24 && Math.abs(o.z - z) <= 24) return s;
        }
        return put(dim, new Clue(k, x, y, z, at, t, 1, text));
    }

    /** 一个区块里的摆设：展示框、画、盔甲架这些。 */
    public Site decor(String dim, int cx, int cz, int x, int y, int z, Map<Thing, Integer> has, long at) {
        if (!rules.base) return null;
        Clue c = new Clue("d" + cx + "," + cz, x, y, z, at);
        c.has.putAll(has);
        return put(dim, c);
    }
}
