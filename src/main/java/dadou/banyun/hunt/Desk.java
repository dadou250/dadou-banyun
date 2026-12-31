package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 摆底稿的桌子：等一个区块四周都有了底稿，再看里面的门和横着的原木。
 *
 * 飞得快的时候，最边上那几排区块的外侧永远等不到，所以等久了就用手头有的先看，看不准的宁可不报。
 */
public final class Desk {
    /** 桌子上最多摆多少张；最多等多久。 */
    private static final int KEEP = 900;
    private static final long WAIT = 8000;
    /** 离树叶多近算树上天然的横枝。 */
    private static final int NEAR = 5;

    /**
     * 看完一个区块的结果。
     *
     * @param notes 要写进日志的：认出来的、差一点认错的拆门，连同四周画出来，万一不对能查出为什么
     * @param wrong 看清楚了不是门的那几处。以前的版本把它们记成门的话，要划掉
     */
    public record Seen(Raw raw, List<Frames.Frame> frames, List<Slate.Board> boards, List<String> notes, List<String> wrong) {
    }

    private final Map<Long, Sheet> sheets = new LinkedHashMap<>();
    /** 刚刚查过的那一张。挨着的格子多半还在它里面，不用每一格都去翻。桌子上的纸一动就要忘掉。 */
    private Sheet last;
    private String dim = "";
    /** 连的是什么服务器。倒下的树 1.21.5 才有；老地形里该有什么，只有 2b2t 说得准。 */
    public volatile Place place = Place.TB;

    /** 放一张新的上来。返回这下子能看准了的那些区块。 */
    public List<Seen> put(Sheet s, long now) {
        last = null;
        if (!s.dim.equals(dim)) {
            sheets.clear();
            dim = s.dim;
        }
        long k = Lands.at(s.cx, s.cz);
        sheets.remove(k); // 重新放，排到最后面去
        sheets.put(k, s);
        List<Seen> out = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            Sheet o = sheets.get(Lands.at(s.cx + dx, s.cz + dz));
            if (o != null && !o.done && ready(o)) out.add(look(o));
        }
        out.addAll(late(now));
        return out;
    }

    /** 等太久的，用手头有的先看。 */
    public List<Seen> late(long now) {
        last = null;
        List<Seen> out = new ArrayList<>();
        var it = sheets.values().iterator();
        int over = sheets.size() - KEEP;
        while (it.hasNext()) {
            Sheet s = it.next();
            boolean old = now - s.at > WAIT;
            if (!old && over <= 0) break; // 后面的都比它新
            if (!s.done) out.add(look(s));
            if (over-- > 0) {
                it.remove();
                last = null;
            }
        }
        return out;
    }

    public void clear() {
        last = null;
        sheets.clear();
    }

    private boolean ready(Sheet s) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (!sheets.containsKey(Lands.at(s.cx + dx, s.cz + dz))) return false;
        return true;
    }

    private byte at(int x, int y, int z) {
        int cx = x >> 4, cz = z >> 4;
        Sheet s = last;
        if (s == null || s.cx != cx || s.cz != cz) {
            s = sheets.get(Lands.at(cx, cz));
            if (s == null) return Frames.UNKNOWN;
            last = s;
        }
        return s.at(x, y, z);
    }

    private Seen look(Sheet s) {
        s.done = true;
        age(s);
        for (Sheet.Log l : s.logs) {
            if (natural(l)) continue;
            s.raw.turned.merge(l.block(), 1, Integer::sum);
            s.raw.spot(Thing.TURNED, l.x(), l.y(), l.z());
        }
        List<Frames.Frame> f = new ArrayList<>();
        Frames.Cells c = (x, y, z) -> Sheet.frame(at(x, y, z));
        List<Frames.Plate> doubt = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        for (int i = 0; i < s.airy.length; i++) if (s.airy[i] && cave(s, i)) for (Frames.Frame q : Frames.ghosts(c, s.cx * 16, s.minY + i * 16, s.cz * 16, doubt)) {
            // 刚生成的地，在你之前没有人来过，不可能有人拆过门
            if (q.kind() == Frames.Kind.GHOST && fresh(q)) doubt.add(new Frames.Plate(q, "这块地刚生成，以前没有人来过"));
            else {
                f.add(q);
                if (q.kind() == Frames.Kind.GHOST) notes.add("认出一扇拆掉的门，" + Frames.draw(c, q));
            }
        }
        List<String> wrong = new ArrayList<>();
        for (Frames.Plate q : doubt) {
            notes.add("像拆掉的门，但是" + q.why() + "，不算。" + Frames.draw(c, q.frame()));
            wrong.add(q.frame().key());
        }
        // 主世界和末地天然就有黑曜石，那边不数它
        int[] road = s.dim.equals(Gate.NETHER) ? Road.find(c, s.obsidian, s.cx, s.cz) : null;
        if (road != null) {
            s.raw.way = road[0];
            s.raw.road = road[1];
        }
        if (!s.portals.isEmpty()) for (Frames.Frame q : Frames.lit(c, s.portals)) if (mine(s, Frames.first(c, q, Frames.PORTAL))) f.add(q);
        // 一大堆黑曜石是路、是墙、是金库，不是门
        List<int[]> stone = s.obsidian.isEmpty() ? List.of() : obsidian(s);
        if (!stone.isEmpty() && stone.size() <= 300) for (Frames.Frame q : Frames.left(c, stone)) {
            // 靠空气认出来的那扇更准，不用再说一遍
            if (mine(s, Frames.first(c, q, Frames.OBSIDIAN)) && !clear(c, q, s.minY)) f.add(q);
        }
        return new Seen(s.raw, f, s.boards, notes, wrong);
    }

    /** 这扇门踩着的区块里，有刚刚才生成的。 */
    private boolean fresh(Frames.Frame q) {
        int x = q.x() + (q.alongX() ? q.w() - 1 : 0), z = q.z() + (q.alongX() ? 0 : q.w() - 1);
        for (int cx = q.x() >> 4; cx <= x >> 4; cx++) for (int cz = q.z() >> 4; cz <= z >> 4; cz++) {
            Sheet o = sheets.get(Lands.at(cx, cz));
            if (o != null && o.fresh) return true;
        }
        return false;
    }

    /** 门可能跨两个区块，两边都会看到它。只算在第一块黑曜石（或者第一格紫色）所在的区块里。 */
    private static boolean mine(Sheet s, int[] p) {
        return p != null && p[0] >> 4 == s.cx && p[2] >> 4 == s.cz;
    }

    /** 这一段或者挨着它的哪一段里有洞穴空气。门正好贴着边的时候，空气在旁边那一段里。 */
    private boolean cave(Sheet s, int i) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            Sheet o = dx == 0 && dz == 0 ? s : sheets.get(Lands.at(s.cx + dx, s.cz + dz));
            if (o != null) for (int k = Math.max(0, i - 1); k <= Math.min(i + 1, o.cavey.length - 1); k++) if (o.cavey[k]) return true;
        }
        return false;
    }

    /** 这个位置上靠空气也认得出一扇门。它可能算在旁边那块里，所以要连旁边几块一起看。 */
    private static boolean clear(Frames.Cells c, Frames.Frame q, int minY) {
        for (int x = q.x() - 5 >> 4; x <= q.x() + 5 >> 4; x++) for (int y = q.y() - minY - 5 >> 4; y <= q.y() - minY + 5 >> 4; y++) for (int z = q.z() - 5 >> 4; z <= q.z() + 5 >> 4; z++)
            for (Frames.Frame g : Frames.ghosts(c, x * 16, minY + y * 16, z * 16)) if (Math.abs(g.x() - q.x()) <= 5 && Math.abs(g.y() - q.y()) <= 5 && Math.abs(g.z() - q.z()) <= 5) return true;
        return false;
    }

    /** 自己的黑曜石，加上旁边区块里挨着的。两边都看齐了，认出来的才是同一扇。 */
    private List<int[]> obsidian(Sheet s) {
        List<int[]> l = new ArrayList<>(s.obsidian);
        int x = s.cx * 16, z = s.cz * 16;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            Sheet o = dx == 0 && dz == 0 ? null : sheets.get(Lands.at(s.cx + dx, s.cz + dz));
            if (o != null) for (int[] p : o.obsidian) if (p[0] >= x - 8 && p[0] < x + 24 && p[2] >= z - 8 && p[2] < z + 24) l.add(p);
        }
        return l;
    }

    /**
     * 和四周对一下，这块地是新的还是老的。
     *
     * 老地形里 16 格以上出现了新方块，那就是人放的。但是新老地形挨着的地方，新那边的矿、晶洞、海草会漏过来几块，
     * 所以要四周八个区块也全是老的才算。别的服务器可能一版一版升上来，中间那几版的地形说不准，不看。
     */
    private void age(Sheet s) {
        int[] near = new int[Age.values().length];
        int homes = s.homes;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            Sheet o = sheets.get(Lands.at(s.cx + dx, s.cz + dz));
            homes |= o == null ? -1 : o.homes;
            if (o != null) near[o.age.ordinal()]++;
        }
        s.raw.homes = homes;
        s.raw.age = Age.settle(s.age, s.dim, near);
        if (place.tb() && s.raw.age.old() && near[Age.FIRST.ordinal()] + near[Age.SECOND.ordinal()] + near[Age.OLD.ordinal()] == 8) s.raw.late.forEach((i, n) -> s.raw.odd.merge(i, n, Integer::sum));
        s.raw.late.clear();
    }

    /** 是不是天然的：长在树上，或者是一整棵倒下的树。看不准的也当成天然的。 */
    private boolean natural(Sheet.Log l) {
        if (l.tree() != 0) {
            boolean blind = false;
            for (int d = 1; d <= NEAR; d++) for (int dy = -d; dy <= d; dy++) for (int dx = -d; dx <= d; dx++) for (int dz = -d; dz <= d; dz++) {
                if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) != d) continue;
                byte b = at(l.x() + dx, l.y() + dy, l.z() + dz);
                if (b == l.tree()) return true;
                blind |= b == Frames.UNKNOWN && !sheets.containsKey(Lands.at(l.x() + dx >> 4, l.z() + dz >> 4));
            }
            if (blind) return true;
        }
        if (!place.modern()) return false;
        // 倒下的树：树桩在原地，树干顺着一个方向躺在两三格以外
        int ux = l.alongX() ? 1 : 0, uz = 1 - ux;
        for (int side = -1; side <= 1; side += 2) for (int i = 1; i <= 16; i++) {
            int x = l.x() + ux * i * side, z = l.z() + uz * i * side;
            if (!sheets.containsKey(Lands.at(x >> 4, z >> 4))) return true;
            for (int dy = -6; dy <= 6; dy++) if (at(x, l.y() + dy, z) == Sheet.STUMP) return true;
        }
        return false;
    }
}
