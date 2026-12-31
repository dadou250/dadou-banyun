package dadou.banyun.hunt;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 找下界门：亮着的、没点着的、拆剩一半的、拆得一块不剩的。
 *
 * 拆干净的靠空气来认。新版本里，地狱的隧道天然填的是「洞穴空气」；放过方块再拆掉，留下的是普通空气。
 * 所以一扇门拆光以后，隧道中间会悬着一片薄薄的、门的形状的普通空气，肉眼完全看不出来。
 */
public final class Frames {
    /** 每一格是什么。 */
    public static final byte SOLID = 0, AIR = 1, CAVE = 2, OBSIDIAN = 3, PORTAL = 4, OPEN = 5, UNKNOWN = 6;
    /** 门最大 23 × 23，最小 4 × 5。 */
    private static final int MOST = 23;

    public interface Cells {
        /** 世界坐标。没读到的地方返回 UNKNOWN。 */
        byte at(int x, int y, int z);
    }

    public enum Kind {
        LIT("亮着的下界门"), FULL("没点着的门框"), HALF("拆剩的门框"), GHOST("拆掉的下界门");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    /**
     * 一扇门。x、y、z 是整个框最小的那个角。
     *
     * @param alongX 门是沿着东西方向摆的
     * @param w      框有多宽，连两边的柱子
     * @param h      框有多高
     * @param left   还剩几块黑曜石
     */
    public record Frame(Kind kind, int x, int y, int z, boolean alongX, int w, int h, int left) {
        /** 是不是游戏自动造的那个大小。大多数人自己造的也是这个大小。 */
        public boolean usual() {
            return w == 4 && (h == 5 || h == 4);
        }

        public int midX() {
            return alongX ? x + w / 2 : x;
        }

        public int midZ() {
            return alongX ? z : z + w / 2;
        }

        public String key() {
            return Clue.spot('p', x, y, z);
        }
    }

    private Frames() {
    }

    /** 门平面里的坐标换成世界坐标：u 是左右，v 是上下，t 是前后。 */
    private record Plane(Cells c, boolean alongX) {
        byte at(int u, int v, int t) {
            return alongX ? c.at(u, v, t) : c.at(t, v, u);
        }

        Frame frame(Kind k, int u, int v, int t, int w, int h, int left) {
            return alongX ? new Frame(k, u, v, t, true, w, h, left) : new Frame(k, t, v, u, false, w, h, left);
        }
    }

    /** 这扇门里第一格这种东西在哪，哪个区块来看都一样。 */
    static int[] first(Cells c, Frame f, byte what) {
        for (int i = 0; i < f.w; i++) for (int j = 0; j < f.h; j++) {
            int x = f.x + (f.alongX ? i : 0), z = f.z + (f.alongX ? 0 : i);
            if (c.at(x, f.y + j, z) == what) return new int[]{x, f.y + j, z};
        }
        return null;
    }

    // ------------------------------------------------------------------ 亮着的

    /** 把紫色的门格子拼成一扇一扇的门。 */
    static List<Frame> lit(Cells c, Iterable<int[]> portals) {
        Set<Long> seen = new HashSet<>();
        List<Frame> l = new ArrayList<>();
        for (int[] p : portals) {
            if (!seen.add(pack(p[0], p[1], p[2]))) continue;
            ArrayDeque<int[]> q = new ArrayDeque<>();
            q.add(p);
            int x1 = p[0], x2 = p[0], y1 = p[1], y2 = p[1], z1 = p[2], z2 = p[2];
            boolean alongX = c.at(p[0] - 1, p[1], p[2]) == PORTAL || c.at(p[0] + 1, p[1], p[2]) == PORTAL;
            while (!q.isEmpty()) {
                int[] a = q.poll();
                x1 = Math.min(x1, a[0]);
                x2 = Math.max(x2, a[0]);
                y1 = Math.min(y1, a[1]);
                y2 = Math.max(y2, a[1]);
                z1 = Math.min(z1, a[2]);
                z2 = Math.max(z2, a[2]);
                for (int i = 0; i < 4; i++) {
                    int s = i < 2 ? i * 2 - 1 : 0, d = i < 2 ? 0 : i * 2 - 5;
                    int[] b = {a[0] + (alongX ? s : 0), a[1] + d, a[2] + (alongX ? 0 : s)};
                    if (c.at(b[0], b[1], b[2]) == PORTAL && seen.add(pack(b[0], b[1], b[2]))) q.add(b);
                }
            }
            int w = (alongX ? x2 - x1 : z2 - z1) + 3, h = y2 - y1 + 3;
            l.add(alongX ? new Frame(Kind.LIT, x1 - 1, y1 - 1, z1, true, w, h, 0) : new Frame(Kind.LIT, x1, y1 - 1, z1 - 1, false, w, h, 0));
        }
        return l;
    }

    // ------------------------------------------------------------------ 还剩黑曜石的

    /** 4 × 5 的框上每一格，四个角放在最后。 */
    private static final int[][] RING = {{0, 1}, {0, 2}, {0, 3}, {3, 1}, {3, 2}, {3, 3}, {1, 4}, {2, 4}, {1, 0}, {2, 0}, {0, 0}, {3, 0}, {0, 4}, {3, 4}};

    /**
     * 从每一块黑曜石出发，看它能不能是一扇标准大小的门的一部分。
     *
     * 至少要认出 4 块，而且有一根立柱上有两块；门洞要空着；前后左右不能还有一大堆黑曜石（那是墙、是箱子）。
     */
    static List<Frame> left(Cells c, List<int[]> obsidian) {
        Map<Long, Frame> best = new HashMap<>();
        Set<Long> tried = new HashSet<>();
        for (boolean alongX : new boolean[]{true, false}) {
            Plane p = new Plane(c, alongX);
            tried.clear();
            for (int[] o : obsidian) {
                int ou = alongX ? o[0] : o[2], t = alongX ? o[2] : o[0];
                for (int[] r : RING) {
                    int u = ou - r[0], v = o[1] - r[1];
                    if (!tried.add(pack(u, v, t))) continue;
                    int n = match(p, u, v, t);
                    if (n == 0) continue;
                    Frame f = p.frame(n >= 10 ? Kind.FULL : Kind.HALF, u, v, t, 4, 5, n);
                    keep(best, f);
                }
            }
        }
        return new ArrayList<>(new HashSet<>(best.values()));
    }

    /** 同一扇拆剩的门，错开一两格往往也对得上几块。只留对上最多的那个位置。 */
    private static void keep(Map<Long, Frame> best, Frame f) {
        long cell = pack(Math.floorDiv(f.x, 6), Math.floorDiv(f.y, 6), Math.floorDiv(f.z, 6));
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            long k = pack(Math.floorDiv(f.x, 6) + dx, Math.floorDiv(f.y, 6) + dy, Math.floorDiv(f.z, 6) + dz);
            Frame o = best.get(k);
            if (o == null || Math.abs(o.x - f.x) > 5 || Math.abs(o.y - f.y) > 5 || Math.abs(o.z - f.z) > 5) continue;
            if (o.left >= f.left) return;
            best.remove(k);
        }
        best.put(cell, f);
    }

    private static int match(Plane p, int u, int v, int t) {
        for (int i = 1; i <= 2; i++) for (int j = 1; j <= 3; j++) {
            byte b = p.at(u + i, v + j, t);
            if (b == SOLID || b == OBSIDIAN || b == PORTAL || b == UNKNOWN) return 0;
        }
        int n = 0, west = 0, east = 0, top = 0, floor = 0;
        for (int i = 0; i < RING.length; i++) {
            byte b = p.at(u + RING[i][0], v + RING[i][1], t);
            if (b == OBSIDIAN) {
                if (i < 3) west++;
                else if (i < 6) east++;
                else if (i < 8) top++;
                else if (i < 10) floor++;
                if (i < 10) n++; // 四个角有没有都行，不算数
            } else if (i < 8 && (b == SOLID || b == UNKNOWN)) return 0; // 柱子和顶上缺的地方要空着。地上的可能被人填平了
        }
        if (n < 4 || Math.max(west, east) < 2) return 0;
        // 四条边里至少两条有，才像一个框
        if ((west > 0 ? 1 : 0) + (east > 0 ? 1 : 0) + (top > 0 ? 1 : 0) + (floor > 0 ? 1 : 0) < 2) return 0;
        // 游戏悬空造的门，脚下前后会各多两块，所以地上那一层不算
        int more = 0;
        for (int i = -1; i <= 4; i++) for (int j = 1; j <= 5; j++) {
            if (p.at(u + i, v + j, t - 1) == OBSIDIAN) more++;
            if (p.at(u + i, v + j, t + 1) == OBSIDIAN) more++;
            if ((i < 0 || i > 3 || j > 4) && p.at(u + i, v + j, t) == OBSIDIAN) more++;
        }
        return more > 2 ? 0 : n;
    }

    // ------------------------------------------------------------------ 拆光了的

    /** 悬着的一片，长得差不多像门。why 是空的就是一扇拆掉的门，不然写着哪里不像。 */
    record Plate(Frame frame, String why) {
    }

    /** 地狱的地形是一格一格算出来的，格子横着宽 4。天然的大空洞薄到只剩一层的地方，一定正好在格子边上。 */
    private static final int GRID = 4;

    static List<Frame> ghosts(Cells c, int x0, int y0, int z0) {
        return ghosts(c, x0, y0, z0, null);
    }

    /**
     * 在一块 16 × 16 × 16 里找悬着的、门形的普通空气。
     *
     * 门可以伸到旁边的区块里去，所以要能看到旁边。同一扇门只在一块里报一次。
     *
     * @param doubt 乍一看像门、细看又不是的，放进这里。不想知道就给 null
     */
    static List<Frame> ghosts(Cells c, int x0, int y0, int z0, List<Plate> doubt) {
        List<Frame> l = new ArrayList<>();
        for (boolean alongX : new boolean[]{true, false}) {
            Plane p = new Plane(c, alongX);
            int u0 = alongX ? x0 : z0, t0 = alongX ? z0 : x0;
            for (int t = t0; t < t0 + 16; t++) {
                boolean[] seen = new boolean[256];
                for (int v = y0; v < y0 + 16; v++) for (int u = u0; u < u0 + 16; u++) {
                    if (seen[(v - y0) * 16 + u - u0] || !thin(p, u, v, t)) continue;
                    Plate f = plate(p, u, v, t, seen, u0, y0);
                    if (f == null) continue;
                    if (f.why.isEmpty()) l.add(f.frame);
                    else if (doubt != null) doubt.add(f);
                }
            }
        }
        return l;
    }

    /** 这一格是普通空气，而且前后都不是。剩下的黑曜石也算在里面。看不到的地方当成可能是空气。 */
    private static boolean thin(Plane p, int u, int v, int t) {
        byte b = p.at(u, v, t);
        if (b != AIR && b != OBSIDIAN) return false;
        byte n = p.at(u, v, t - 1), m = p.at(u, v, t + 1);
        return n != AIR && n != UNKNOWN && m != AIR && m != UNKNOWN;
    }

    private static Plate plate(Plane p, int u, int v, int t, boolean[] seen, int u0, int v0) {
        ArrayDeque<int[]> q = new ArrayDeque<>();
        Set<Long> in = new HashSet<>();
        q.add(new int[]{u, v});
        in.add(pack(u, v, 0));
        // leak：旁边还连着几格普通空气
        int u1 = u, u2 = u, v1 = v, v2 = v, stone = 0, leak = 0;
        boolean blind = false;
        while (!q.isEmpty()) {
            int[] a = q.poll();
            if (a[0] >= u0 && a[0] < u0 + 16 && a[1] >= v0 && a[1] < v0 + 16) seen[(a[1] - v0) * 16 + a[0] - u0] = true;
            u1 = Math.min(u1, a[0]);
            u2 = Math.max(u2, a[0]);
            v1 = Math.min(v1, a[1]);
            v2 = Math.max(v2, a[1]);
            if (p.at(a[0], a[1], t) == OBSIDIAN) stone++;
            if (in.size() > MOST * MOST) return null;
            for (int i = 0; i < 4; i++) {
                int b = a[0] + (i == 0 ? 1 : i == 1 ? -1 : 0), d = a[1] + (i == 2 ? 1 : i == 3 ? -1 : 0);
                byte n = p.at(b, d, t);
                if (thin(p, b, d, t)) {
                    if (in.add(pack(b, d, 0))) q.add(new int[]{b, d});
                } else if (n == UNKNOWN || n == AIR && (p.at(b, d, t - 1) == UNKNOWN || p.at(b, d, t + 1) == UNKNOWN)) blind = true;
                else if (n == AIR) leak++;
            }
        }
        // 一扇门可能跨好几块，只由最下面一排最左边那一格所在的那块来报。不能看最小的角，那里可能缺一块，谁都不会从那一块开始找
        int first = u2;
        for (int i = u1; i <= u2; i++) if (in.contains(pack(i, v1, 0))) {
            first = i;
            break;
        }
        if (first < u0 || first >= u0 + 16 || v1 < v0 || v1 >= v0 + 16) return null;
        int w = u2 - u1 + 1, h = v2 - v1 + 1;
        // 旁边的区块还没到，看不出这一片到哪里为止，就先不下结论
        if (blind || w < 4 || h < 4 || w > MOST || h > MOST) return null;
        // 四个角可以缺（省黑曜石的造法）。最下面一排嵌在地里，拆完常常被填平，也可以缺
        int floor = 0;
        for (int j = v1; j <= v2; j++) for (int i = u1; i <= u2; i++) {
            if (in.contains(pack(i, j, 0))) {
                if (j == v1) floor++;
                continue;
            }
            boolean side = i == u1 || i == u2;
            if (side && (j == v1 || j == v2) || j == v1 && p.at(i, j, t) != CAVE) continue;
            return null;
        }
        // 前后要有够多的洞穴空气：门是悬在隧道里的。前后都是石头的话，那是在墙里挖出来的一个洞
        int known = 0;
        int[] cave = new int[2];
        for (int d = 0; d < 2; d++) for (int j = v1; j <= v2; j++) for (int i = u1; i <= u2; i++) {
            byte b = p.at(i, j, t + d * 2 - 1);
            if (b == UNKNOWN) continue;
            known++;
            if (b == CAVE) cave[d]++;
        }
        if (known < w * h || cave[0] + cave[1] < known * 0.35) return null;
        Frame f = p.frame(stone >= (w + h) * 2 - 8 ? Kind.FULL : stone >= 4 ? Kind.HALF : Kind.GHOST, u1, v1, t, w, h, stone);
        // 还剩着黑曜石的不用再疑心，天然的空气旁边不会有它
        return new Plate(f, stone > 0 ? "" : natural(in, u1, v1, u2, v2, t, floor, leak, Math.min(cave[0], cave[1]) / (double) (w * h)));
    }

    /**
     * 一块黑曜石都不剩的，再细看一遍是不是天然的。
     *
     * 天然的大空洞填的是普通空气，隧道填的是洞穴空气。隧道正好从大空洞的边上挖过去，就会剩下一层薄薄的普通空气悬在隧道里。
     */
    static String natural(Set<Long> in, int u1, int v1, int u2, int v2, int t, int floor, int leak, double least) {
        int w = u2 - u1 + 1, h = v2 - v1 + 1;
        boolean grid = Math.floorMod(t, GRID) == 0;
        // 门是单独立着的一片。旁边还连着普通空气，就是大空洞的边。不在格子边上的不会是天然空洞，那几格多半是有人顺手挖的
        if (leak > (grid ? 0 : 3)) return "旁边还连着大空洞";
        // 最下面一排没有拼满，那它就是埋在地里的那一排门框，上面还要有四排
        if (floor < w && h < 5) return "太矮了";
        if (least < 0.25) return "有一面贴着墙";
        if (!grid) return "";
        // 正好在格子边上的要更像才行：上面两个角、下面两个角，都要么全在，要么全不在
        boolean a = in.contains(pack(u1, v2, 0)), b = in.contains(pack(u2, v2, 0)), c = in.contains(pack(u1, v1, 0)), d = in.contains(pack(u2, v1, 0));
        return a != b || c != d ? "四个角不对称" : "";
    }

    /** 把一扇门和它四周画成字，写日志用。从左到右是往后两层、往后一层、门自己这一层、往前一层、往前两层。 */
    static String draw(Cells c, Frame f) {
        Plane p = new Plane(c, f.alongX);
        int u = f.alongX ? f.x : f.z, t = f.alongX ? f.z : f.x;
        StringBuilder b = new StringBuilder(f.w + " 宽 " + f.h + " 高，在 " + f.x + ", " + f.y + ", " + f.z + "，" + (f.alongX ? "东西" : "南北") + "向，离格子边 " + Math.floorMod(t, GRID) + " 格（# 实心，o 普通空气，. 洞穴空气，X 黑曜石，P 门，~ 能走过去的，? 没看到）");
        for (int v = f.y + f.h + 1; v >= f.y - 2; v--) {
            b.append("\n    ");
            for (int d = -2; d <= 2; d++) {
                for (int i = u - 3; i < u + f.w + 3; i++) b.append("#o.XP~?".charAt(p.at(i, v, t + d)));
                b.append("  ");
            }
        }
        return b.toString();
    }

    static long pack(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }
}
