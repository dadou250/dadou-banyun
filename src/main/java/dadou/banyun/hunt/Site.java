package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 本子里的一条：一个地方，和在那里找到的所有线索。
 *
 * 只有 Book 会改它，别的地方只看。能改的东西都带着「什么时候改的」，两条并成一条的时候留后来改的那份。
 */
public final class Site {
    /** 你去过没有。 */
    public enum State {
        NEW("没去过"), SEEN("去过了"), EMPTY("搬空了");

        public final String label;

        State(String label) {
            this.label = label;
        }
    }

    /** 有多像基地。 */
    public enum Level {
        SCRAP("零碎", 0), HINT("可疑", 10), BASE("基地", 35), BIG("大基地", 100);

        public final String label;
        /** 至少几分。 */
        public final int from;

        Level(String label, int from) {
            this.label = label;
            this.from = from;
        }

        /** 刚找到的时候说的那句。 */
        public String found() {
            return "找到" + (this == HINT ? "可疑的地方" : label);
        }

        static Level of(double score) {
            return score >= BIG.from ? BIG : score >= BASE.from ? BASE : score >= HINT.from ? HINT : SCRAP;
        }
    }

    public String id = "";
    /** 第几条，给人看的。 */
    public int no;
    public String dim = "";
    public Map<String, Clue> clues = new LinkedHashMap<>();
    /** 第一次、最近一次看到的时间，谁先找到的。 */
    public long found, seen;
    public String by = "";
    public State state = State.NEW;
    public long stateAt;
    /** 你起的名字。 */
    public String name = "";
    public long nameAt;
    /** 照片的文件名，拍的时候离得多近（格）。 */
    public String pic = "";
    public long picAt;
    public int picFar;
    /** 标不标到地图上。 */
    public boolean map = true;
    public long mapAt;
    // ---- 下面这些都是算出来的，不存
    private transient Map<Thing, Integer> sum;
    private transient double score;
    private transient int x, y, z, x1, z1, x2, z2;
    private transient Set<Age> ages;
    /** 在本子的哪一格里。 */
    transient String cell;

    Site() {
    }

    Site(String id, int no, String dim, long now, String by) {
        this.id = id;
        this.no = no;
        this.dim = dim;
        this.found = now;
        this.seen = now;
        this.by = by;
    }

    /** 重新算一遍总数、分数、中心在哪。 */
    void count() {
        sum = new EnumMap<>(Thing.class);
        ages = EnumSet.noneOf(Age.class);
        double w = 0, sx = 0, sy = 0, sz = 0;
        x1 = z1 = Integer.MAX_VALUE;
        x2 = z2 = Integer.MIN_VALUE;
        for (Clue c : clues.values()) {
            if (c.has.isEmpty()) continue;
            c.has.forEach((t, n) -> sum.merge(t, n, Integer::sum));
            if (c.age != null) ages.add(c.age);
            double v = c.worth() + 0.01;
            w += v;
            sx += c.x * v;
            sy += c.y * v;
            sz += c.z * v;
            x1 = Math.min(x1, c.x);
            z1 = Math.min(z1, c.z);
            x2 = Math.max(x2, c.x);
            z2 = Math.max(z2, c.z);
        }
        score = 0;
        sum.forEach((t, n) -> score += t.worth(n));
        if (w > 0) {
            x = (int) Math.round(sx / w);
            y = (int) Math.round(sy / w);
            z = (int) Math.round(sz / w);
        }
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    int x1() {
        return x1;
    }

    int z1() {
        return z1;
    }

    int x2() {
        return x2;
    }

    int z2() {
        return z2;
    }

    public int score() {
        return (int) Math.round(score);
    }

    public Level level() {
        return Level.of(score);
    }

    /** 这片地方的地形是什么时候生成的，新老挨着的话会有好几样。 */
    public Set<Age> ages() {
        return ages;
    }

    public int count(Thing t) {
        return sum.getOrDefault(t, 0);
    }

    /** 有什么，最能说明问题的排前面。 */
    public List<Map.Entry<Thing, Integer>> best() {
        List<Map.Entry<Thing, Integer>> l = new ArrayList<>(sum.entrySet());
        l.sort(Comparator.comparingDouble((Map.Entry<Thing, Integer> e) -> -e.getKey().worth(e.getValue())).thenComparing(Map.Entry::getKey));
        return l;
    }

    /** 每条线索写的话，新的在前面。 */
    public List<Clue> said() {
        List<Clue> l = new ArrayList<>();
        for (Clue c : clues.values()) if (!c.has.isEmpty() && !c.text.isEmpty()) l.add(c);
        l.sort(Comparator.comparingDouble((Clue c) -> -c.worth()).thenComparing(c -> c.key));
        return l;
    }

    /** 离这片地方有多远，走进去了就是 0。 */
    public double far(double px, double pz) {
        double dx = Math.max(0, Math.max(x1 - px, px - x2)), dz = Math.max(0, Math.max(z1 - pz, pz - z2));
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** 加上这个点以后，这片地方最长的一边有多长。 */
    int span(int px, int pz) {
        return Math.max(Math.max(x2, px) - Math.min(x1, px), Math.max(z2, pz) - Math.min(z1, pz));
    }

    /** 两片地方之间隔多远。 */
    double gap(Site o) {
        double dx = Math.max(0, Math.max(x1 - o.x2, o.x1 - x2)), dz = Math.max(0, Math.max(z1 - o.z2, o.z1 - z2));
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** 两片合起来最长的一边。 */
    int span(Site o) {
        return Math.max(Math.max(x2, o.x2) - Math.min(x1, o.x1), Math.max(z2, o.z2) - Math.min(z1, o.z1));
    }

    /** 你给它起的名字，没起就是「基地 3」这样。 */
    public String title() {
        return name.isEmpty() ? level().label + " " + no : name;
    }

    /** 你动过它：起过名字、标过去过、搬空了。这样的不会自己被清掉。 */
    boolean kept() {
        return !name.isEmpty() || state != State.NEW || !pic.isEmpty();
    }

    /** 两条并成一条：起过的名字、照片、去没去过这些，每一样都留后来改的那份。 */
    void edits(Site o) {
        if (o.found < found) {
            found = o.found;
            by = o.by;
        }
        seen = Math.max(seen, o.seen);
        if (o.stateAt > stateAt) {
            state = o.state;
            stateAt = o.stateAt;
        }
        if (o.nameAt > nameAt) {
            name = o.name;
            nameAt = o.nameAt;
        }
        if (o.picAt > picAt) {
            pic = o.pic;
            picAt = o.picAt;
            picFar = o.picFar;
        }
        if (o.mapAt > mapAt) {
            map = o.map;
            mapAt = o.mapAt;
        }
    }

    Site copy() {
        Site s = new Site(id, no, dim, found, by);
        s.edits(this);
        s.clues.putAll(clues);
        return s;
    }

    /** 从文件里读出来的，缺的补上，坏的去掉。 */
    boolean fix() {
        if (id == null || id.isEmpty() || dim == null || dim.isEmpty() || clues == null) return false;
        clues.values().removeIf(c -> c == null || !c.fix() || c.has.isEmpty());
        if (clues.isEmpty()) return false;
        if (by == null) by = "";
        if (state == null) state = State.NEW;
        if (name == null) name = "";
        if (pic == null) pic = "";
        return true;
    }
}
