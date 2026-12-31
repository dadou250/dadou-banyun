package dadou.banyun.hunt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 基地本子。所有功能找到的东西都交到这里，挨得近的合成一条。
 *
 * 两个窗口共用一本。每看到一样东西、每改一下，都是一件「事」，按先后写进同一个文件；
 * 本子就是把这些事从头到尾做一遍的结果。两边做的事一样、顺序一样，本子就一定一模一样，不用再去比谁新谁旧。
 * 所以 apply 里绝不能用现在的时间、随机数，也不能看设置。
 */
public final class Book {
    /** 离多近算同一个地方；一个地方最长多少格，免得沿着路一直连下去。 */
    static final int LINK = 48, SPAN = 384;
    /** 只是又看到了一次的话，隔这么久才值得记一次。 */
    private static final long AGAIN = 600_000;
    /** 零碎的最多留多少条，多了就清掉最久没见的，只剩下面这么多。 */
    static final int MANY = 2400, KEEP = 2000;
    /** 找附近的时候按这么大一格一格地分，要比一个地方最长的样子还大。 */
    private static final int CELL = 9;

    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** 一件事，也是文件里的一行。用不上的都空着。 */
    public static final class Event {
        /** 看到了一样东西：在哪个世界、是什么、谁看到的。 */
        String dim, by;
        Clue clue;
        /** 动手改了哪一条，改成什么。 */
        String id, name, pic;
        Integer far;
        Site.State state;
        Boolean map;
        /** 不要了的一片地方，或者又想要了。 */
        Ban ban;
        /** 把零碎的都清掉。 */
        Boolean sweep;
        /** 整理文件的时候写下来的整条记录、编到了几号。 */
        Site site;
        Integer last;
        long at;
    }

    /** 你说过不要的一片地方。 */
    public static final class Ban {
        public String dim = "";
        public int x1, z1, x2, z2;
        public String title = "";
        public long at;
        /** 又想要了。 */
        public boolean off;

        boolean holds(String d, int x, int z) {
            return !off && dim.equals(d) && x >= x1 - 16 && x <= x2 + 16 && z >= z1 - 16 && z <= z2 + 16;
        }

        String key() {
            return dim + x1 + "," + z1 + "," + x2 + "," + z2;
        }
    }

    private final Supplier<String> me;
    private final Map<String, Site> sites = new LinkedHashMap<>();
    /** 每条线索现在在哪一条里。 */
    private final Map<String, Site> where = new HashMap<>();
    /** 一格一格地分好，找附近的不用把整本翻一遍。 */
    private final Map<String, Set<Site>> cells = new HashMap<>();
    /** 并掉的那条，现在在哪一条里。 */
    private final Map<String, String> into = new HashMap<>();
    private final Map<String, Ban> bans = new LinkedHashMap<>();
    private int last;
    /** 自己这边做了、还没写进文件的事。 */
    private List<Event> pending = new ArrayList<>();
    private int version;

    public Book(Supplier<String> me) {
        this.me = me;
    }

    // ------------------------------------------------------------------ 看

    /** 本子变过几次。没变的话界面不用重新排。 */
    public int version() {
        return version;
    }

    public Collection<Site> all() {
        return sites.values();
    }

    /** 按编号找。并到别的条里去了的，返回并进去的那条。没有就是 null。 */
    public Site get(String id) {
        for (int i = 0; i < 50 && !sites.containsKey(id) && into.containsKey(id); i++) id = into.get(id);
        return sites.get(id);
    }

    /** 这条线索记在哪一条里，没有就是 null。 */
    public Site holding(String dim, String key) {
        return where.get(dim + "|" + key);
    }

    public Collection<Ban> bans() {
        return bans.values();
    }

    /** 离这个点不超过这么多格的那些。 */
    public List<Site> near(String dim, double x, double z, double r) {
        List<Site> l = new ArrayList<>();
        int far = (int) Math.ceil(r) + SPAN + LINK;
        for (int cx = (int) Math.floor(x) - far >> CELL; cx <= (int) Math.ceil(x + r) >> CELL; cx++) for (int cz = (int) Math.floor(z) - far >> CELL; cz <= (int) Math.ceil(z + r) >> CELL; cz++) {
            Set<Site> c = cells.get(dim + cx + "," + cz);
            if (c != null) for (Site s : c) if (s.far(x, z) <= r) l.add(s);
        }
        return l;
    }

    // ------------------------------------------------------------------ 做

    /**
     * 交来一条线索。空的（什么都没有）表示那里原来有、现在没了。
     *
     * @return 记进了哪一条；没有要记的返回 null
     */
    public Site add(String dim, Clue c) {
        Site s = holding(dim, c.key);
        if (s == null ? c.has.isEmpty() || banned(dim, c.x, c.z) : s.clues.get(c.key).same(c) && c.at - s.seen < AGAIN) return s;
        Event e = new Event();
        e.dim = dim;
        e.clue = c;
        e.by = me.get();
        e.at = c.at;
        return go(e);
    }

    private Site go(Event e) {
        pending.add(e);
        return apply(e);
    }

    private static Event edit(Site s, long now) {
        Event e = new Event();
        e.id = s.id;
        e.at = now;
        return e;
    }

    public void state(Site s, Site.State st, long now) {
        if (s.state == st) return;
        Event e = edit(s, now);
        e.state = st;
        go(e);
    }

    public void name(Site s, String name, long now) {
        if (s.name.equals(name)) return;
        Event e = edit(s, now);
        e.name = name;
        go(e);
    }

    public void map(Site s, boolean on, long now) {
        if (s.map == on) return;
        Event e = edit(s, now);
        e.map = on;
        go(e);
    }

    /** 拍好了一张照片。 */
    public void photo(Site s, String file, int far, long now) {
        Event e = edit(s, now);
        e.pic = file;
        e.far = far;
        go(e);
    }

    /** 不要这条了，那片地方以后也不再记。 */
    public void ban(Site s, long now) {
        Ban b = new Ban();
        b.dim = s.dim;
        b.at = now;
        b.title = s.title();
        b.x1 = b.z1 = Integer.MAX_VALUE;
        b.x2 = b.z2 = Integer.MIN_VALUE;
        for (Clue c : s.clues.values()) {
            b.x1 = Math.min(b.x1, c.x);
            b.z1 = Math.min(b.z1, c.z);
            b.x2 = Math.max(b.x2, c.x);
            b.z2 = Math.max(b.z2, c.z);
        }
        Event e = edit(s, now);
        e.ban = b;
        go(e);
    }

    /** 又想要那片地方了。下次路过会重新记。 */
    public void unban(Ban b, long now) {
        Ban n = new Ban();
        n.dim = b.dim;
        n.x1 = b.x1;
        n.z1 = b.z1;
        n.x2 = b.x2;
        n.z2 = b.z2;
        n.title = b.title;
        n.at = now;
        n.off = true;
        Event e = new Event();
        e.ban = n;
        e.at = now;
        go(e);
    }

    /** 把零碎的都清掉。你动过的留着。以后路过还会再记。 */
    public int sweep(long now) {
        int n = sites.size();
        Event e = new Event();
        e.sweep = true;
        e.at = now;
        go(e);
        return n - sites.size();
    }

    // ------------------------------------------------------------------ 做一件事。两边做出来的必须一样

    Site apply(Event e) {
        version++;
        if (e.last != null) last = Math.max(last, e.last);
        if (e.site != null) return load(e.site);
        if (e.clue != null) return see(e.dim, e.clue, e.by, e.at);
        if (e.sweep != null) {
            for (Site s : List.copyOf(sites.values())) if (scrap(s)) drop(s);
            return null;
        }
        Site s = e.id == null ? null : get(e.id);
        if (e.ban != null) {
            if (e.ban.off) bans.remove(e.ban.key());
            else bans.put(e.ban.key(), e.ban);
            if (s != null) drop(s);
            return null;
        }
        if (s == null) return null; // 那条已经没了
        if (e.state != null) {
            s.state = e.state;
            s.stateAt = e.at;
        }
        if (e.name != null) {
            s.name = e.name;
            s.nameAt = e.at;
        }
        if (e.map != null) {
            s.map = e.map;
            s.mapAt = e.at;
        }
        if (e.pic != null) {
            s.pic = e.pic;
            s.picFar = e.far == null ? 1 : e.far;
            s.picAt = e.at;
        }
        return s;
    }

    private Site load(Site s) {
        if (sites.containsKey(s.id)) return sites.get(s.id);
        last = Math.max(last, s.no);
        sites.put(s.id, s);
        for (Clue c : s.clues.values()) where.put(s.dim + "|" + c.key, s);
        s.cell = null; // 从别的本子搬过来的，还没放进这一本的格子里
        place(s);
        return s;
    }

    private Site see(String dim, Clue c, String by, long at) {
        String k = dim + "|" + c.key;
        Site s = where.get(k);
        if (s != null) {
            s.seen = Math.max(s.seen, at);
            if (s.clues.get(c.key).same(c)) return s;
            // 动物会跑。跑远了就算另一个地方的
            boolean gone = c.has.isEmpty(), away = !gone && s.clues.size() > 1 && c.key.startsWith("e") && s.far(c.x, c.z) > LINK;
            if (gone || away) {
                s.clues.remove(c.key);
                where.remove(k);
            } else s.clues.put(c.key, c);
            if (s.clues.isEmpty()) {
                drop(s);
                return null;
            }
            place(s);
            if (gone) return s;
            if (!away) return join(s);
        }
        if (c.has.isEmpty() || banned(dim, c.x, c.z)) return null;
        s = closest(dim, c.x, c.z);
        boolean fresh = s == null;
        if (fresh) {
            s = new Site(id(k, at, by), ++last, dim, at, by == null ? "" : by);
            sites.put(s.id, s);
        }
        s.clues.put(c.key, c);
        s.seen = Math.max(s.seen, at);
        where.put(k, s);
        place(s);
        s = join(s);
        if (fresh && sites.size() > MANY) trim();
        return s;
    }

    /** 新的一条叫什么。从第一条线索算出来，两边算出来是一样的。 */
    private String id(String key, long at, String by) {
        long h = 1125899906842597L;
        for (char q : (key + at + by).toCharArray()) h = 31 * h + q;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        String id = String.format("%012x", (h ^ h >>> 32) & 0xFFFFFFFFFFFFL);
        while (sites.containsKey(id) || into.containsKey(id)) id += "x";
        return id;
    }

    /** 先找到的排前面。 */
    private static final Comparator<Site> OLDER = Comparator.comparingLong((Site s) -> s.found).thenComparing(s -> s.id);

    private Site closest(String dim, int x, int z) {
        return near(dim, x, z, LINK).stream().filter(s -> s.span(x, z) <= SPAN).min(Comparator.comparingDouble((Site s) -> s.far(x, z)).thenComparing(OLDER)).orElse(null);
    }

    /** 这一条长大以后碰到了别的条，并成一条。留下先找到的那条。 */
    private Site join(Site s) {
        while (true) {
            Site a = s;
            // 两片都是方的，拿这一片的中心加上它自己的一半去找，再一个个细看
            int r = Math.max(a.x2() - a.x1(), a.z2() - a.z1()) / 2 + LINK + 1;
            Site o = near(a.dim, (a.x1() + a.x2()) / 2.0, (a.z1() + a.z2()) / 2.0, r * 1.5).stream().filter(q -> q != a && q.gap(a) <= LINK && q.span(a) <= SPAN).min(OLDER).orElse(null);
            if (o == null) return s;
            s = merge(s, o);
        }
    }

    private Site merge(Site a, Site b) {
        Site keep = OLDER.compare(a, b) <= 0 ? a : b, lose = keep == a ? b : a;
        remove(lose);
        into.put(lose.id, keep.id);
        for (Clue c : lose.clues.values()) {
            keep.clues.put(c.key, c);
            where.put(keep.dim + "|" + c.key, keep);
        }
        keep.edits(lose);
        place(keep);
        return keep;
    }

    private void remove(Site s) {
        sites.remove(s.id);
        Set<Site> c = cells.get(s.cell);
        if (c != null) {
            c.remove(s);
            if (c.isEmpty()) cells.remove(s.cell);
        }
        s.cell = null;
    }

    private void drop(Site s) {
        remove(s);
        for (Clue c : s.clues.values()) where.remove(s.dim + "|" + c.key, s);
    }

    /** 重新算一遍分数和范围，放进该在的那一格。 */
    private void place(Site s) {
        s.count();
        String k = s.dim + (s.x1() >> CELL) + "," + (s.z1() >> CELL);
        if (k.equals(s.cell)) return;
        Set<Site> c = s.cell == null ? null : cells.get(s.cell);
        if (c != null) {
            c.remove(s);
            if (c.isEmpty()) cells.remove(s.cell);
        }
        s.cell = k;
        cells.computeIfAbsent(k, q -> new LinkedHashSet<>()).add(s);
    }

    private static boolean scrap(Site s) {
        return s.level() == Site.Level.SCRAP && !s.kept();
    }

    /** 飞上一天能捡到几千条零碎的，留着没有用，只留最近见过的。 */
    private void trim() {
        List<Site> l = new ArrayList<>();
        for (Site s : sites.values()) if (scrap(s)) l.add(s);
        if (l.size() <= MANY) return;
        l.sort(Comparator.comparingLong((Site s) -> s.seen).thenComparing(OLDER));
        for (Site s : l.subList(0, l.size() - KEEP)) drop(s);
    }

    private boolean banned(String dim, int x, int z) {
        for (Ban b : bans.values()) if (b.holds(dim, x, z)) return true;
        return false;
    }

    // ------------------------------------------------------------------ 和文件来往

    /** 自己这边做了、还没写的事，交出去写。 */
    public List<Event> drain() {
        List<Event> l = pending;
        pending = new ArrayList<>();
        return l;
    }

    /** 没写成的，下次再写。 */
    public void again(List<Event> l) {
        pending.addAll(0, l);
    }

    /** 换成从文件里重新做出来的那一份，自己这边还没写进去的事再做一遍。 */
    public void become(Book b) {
        empty();
        last = b.last;
        bans.putAll(b.bans);
        into.putAll(b.into);
        for (Site s : b.sites.values()) load(s);
        for (Event e : pending) apply(e);
        version++;
    }

    /** 换了服务器：手上这本全放下，等着翻开另一本。 */
    public void clear() {
        empty();
        pending = new ArrayList<>();
        version++;
    }

    private void empty() {
        sites.clear();
        where.clear();
        cells.clear();
        into.clear();
        bans.clear();
        last = 0;
    }

    /** 抄一份一样的，两份以后各改各的。线索交上来以后就不会再改，可以共用。 */
    Book copy() {
        Book b = new Book(me);
        b.last = last;
        b.bans.putAll(bans);
        b.into.putAll(into);
        for (Site s : sites.values()) b.load(s.copy());
        return b;
    }

    static String line(Event e) {
        return GSON.toJson(e);
    }

    /** 读一行。看不懂的返回 null。 */
    static Event read(String line) {
        try {
            Event e = GSON.fromJson(line, Event.class);
            if (e == null || e.site != null && !e.site.fix()) return null;
            if (e.clue != null && (e.dim == null || !e.clue.fix())) return null;
            if (e.ban != null && (e.ban.dim == null || e.ban.title == null)) return null;
            return e;
        } catch (JsonParseException | IllegalStateException | NumberFormatException x) {
            return null;
        }
    }

    /** 把改来改去的旧事去掉，只写现在是什么样。照着做一遍，得到的本子一样。 */
    List<Event> whole() {
        List<Event> l = new ArrayList<>();
        Event n = new Event();
        n.last = last;
        l.add(n);
        for (Site s : sites.values()) {
            Event e = new Event();
            e.site = s;
            l.add(e);
        }
        for (Ban b : bans.values()) {
            Event e = new Event();
            e.ban = b;
            l.add(e);
        }
        return l;
    }

    int size() {
        return sites.size() + bans.size();
    }
}
