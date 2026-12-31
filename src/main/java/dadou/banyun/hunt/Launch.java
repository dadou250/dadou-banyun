package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 找一个起飞一定飞得走的地方。
 *
 * 只做计算，不碰游戏：给它一块地形和人站在哪，它算出走得到、四周够宽、头顶够高、而且通得出去的地方，好的排前面。
 *
 * 「通得出去」最要紧。一个地方自己再宽敞，要是个死洞，飞起来还是会贴到墙上卡住。所以先从这块地形的边上往里灌水，
 * 只走 5 格宽以上的通道，灌得到的地方才算通。
 */
public final class Launch {
    /** 每一格是什么，几样可以叠在一起。 */
    public static final int SOLID = 1, HURT = 2, CLING = 4, SLOW = 8, KEEP = 16, VOID = 32, FLOOR = 64;

    /** 一块地形：以 (x0, z0) 为中间，往四周各 r 格，高 h 格，最底下那层的高度是 y0。 */
    public record Land(byte[] c, int x0, int z0, int y0, int r, int h) {
        int n() {
            return 2 * r + 1;
        }

        int at(int x, int y, int z) {
            return ((x - x0 + r) * n() + z - z0 + r) * h + y - y0;
        }

        boolean in(int x, int y, int z) {
            return Math.abs(x - x0) <= r && Math.abs(z - z0) <= r && y >= y0 && y < y0 + h;
        }

        /** 这一格是什么。外面的都当没看到。 */
        public int get(int x, int y, int z) {
            return in(x, y, z) ? c[at(x, y, z)] : VOID;
        }
    }

    /** 不好惹的东西，离它 far 格以内不去。 */
    public record Foe(String name, double x, double y, double z, double far) {
    }

    /** 要多小心。 */
    public enum Care {
        /** 只走平路，最多跳下 3 格，绕开岩浆边。 */
        SAFE,
        /** 走平路找不到：允许跳得更低，岩浆边上也凑合。 */
        BOLD
    }

    /**
     * 一个地方。
     *
     * @param room 四周空出来的宽度，比如 9 就是 9×9×9 全空
     * @param up   头顶空几格
     * @param out  0 是死洞，1 通得出去，2 朝目标那边通得出去
     * @param lava 四周十格往下看，有几成是岩浆
     * @param walk 要走多少格
     * @param drop 路上最多一次掉几格
     */
    public record Spot(int x, int y, int z, int room, int up, int out, int lava, int walk, int drop, double score) {
        /** 四周 7 格宽以上、头顶 8 格以上、通得出去：真服务器上起飞基本不会再撞上东西。 */
        public boolean good() {
            return room >= 7 && up >= 8 && out > 0;
        }

        @Override
        public String toString() {
            return x + ", " + y + ", " + z + "：宽 " + room + "，头顶空 " + up + "，" + (out == 2 ? "朝目标通" : out == 1 ? "通" : "死洞") + "，岩浆 " + lava + "%，走 " + walk + " 格"
                + (drop > 3 ? "，要跳下 " + drop + " 格" : "") + String.format(Locale.ROOT, "，%.1f 分", score);
        }
    }

    /** 找的结果。spots 好的在前面，一个都没有就是空的。 */
    public record Result(List<Spot> spots, int reach, int from, String note, double ms) {
    }

    /** 最宽只量到这么多，再宽都一样好。 */
    private static final int WIDE = 8;

    private final Land l;
    private final byte[] c;
    private final int n, h, r;
    /** 每一格离最近的挡路的东西有几格。 */
    private final byte[] d;
    /** 灌水灌到没有：1 从任何一边，2 从朝目标的那一边。 */
    private final byte[] out;

    public Launch(Land l, double tx, double tz) {
        this.l = l;
        c = l.c;
        n = l.n();
        h = l.h;
        r = l.r;
        d = distance();
        out = flood(tx, tz);
    }

    private static boolean blocked(int v) {
        return (v & (SOLID | HURT | CLING | VOID)) != 0;
    }

    /** 每一格离最近的障碍有多远，斜着也算一格。来回扫两遍就全对了。 */
    private byte[] distance() {
        byte[] d = new byte[c.length];
        int X = n * h, Z = h, top = WIDE + 2;
        int[] near = {-X - Z - 1, -X - Z, -X - Z + 1, -X - 1, -X, -X + 1, -X + Z - 1, -X + Z, -X + Z + 1, -Z - 1, -Z, -Z + 1, -1};
        for (int i = 0; i < c.length; i++) d[i] = (byte) (blocked(c[i]) ? 0 : top);
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) {
            int b = x * X + z * Z;
            boolean edge = x == 0 || x == n - 1 || z == 0 || z == n - 1;
            for (int y = 0; y < h; y++) {
                int i = b + y, v = d[i];
                if (v == 0) continue;
                // 最上面和最下面都是基岩
                v = Math.min(v, Math.min(y, h - 1 - y) + 1);
                if (edge || y == 0 || y == h - 1) {
                    for (int k = 0; k < 13 && v > 1; k++) {
                        int q = side(x, z, y, near[k], X, Z);
                        if (q >= 0) v = Math.min(v, d[q] + 1);
                    }
                } else for (int k = 0; k < 13; k++) v = Math.min(v, d[i + near[k]] + 1);
                d[i] = (byte) v;
            }
        }
        for (int x = n - 1; x >= 0; x--) for (int z = n - 1; z >= 0; z--) {
            int b = x * X + z * Z;
            boolean edge = x == 0 || x == n - 1 || z == 0 || z == n - 1;
            for (int y = h - 1; y >= 0; y--) {
                int i = b + y, v = d[i];
                if (v == 0) continue;
                if (edge || y == 0 || y == h - 1) {
                    for (int k = 0; k < 13 && v > 1; k++) {
                        int q = side(x, z, y, -near[k], X, Z);
                        if (q >= 0) v = Math.min(v, d[q] + 1);
                    }
                } else for (int k = 0; k < 13; k++) v = Math.min(v, d[i - near[k]] + 1);
                d[i] = (byte) v;
            }
        }
        return d;
    }

    /** 边上的格子，旁边那格还在不在这块地形里。不在返回 -1，当它不挡路。 */
    private int side(int x, int z, int y, int step, int X, int Z) {
        // step = dx * X + dz * Z + dy，各自只会是 -1、0、1
        int dx = Math.floorDiv(step + Z + 1, X), rest = step - dx * X;
        int dz = Math.floorDiv(rest + 1, Z), dy = rest - dz * Z;
        int a = x + dx, b = z + dz, e = y + dy;
        return a < 0 || b < 0 || e < 0 || a >= n || b >= n || e >= h ? -1 : a * X + b * Z + e;
    }

    private byte[] flood(double tx, double tz) {
        byte[] m = new byte[c.length];
        double far = Math.hypot(tx - l.x0, tz - l.z0);
        int[] q = new int[c.length / 4 + 16];
        for (int pass = 1; pass <= 2; pass++) {
            if (pass == 2 && !(far > 1)) break;
            int a = 0, b = 0;
            for (int x = 0; x < n; x++) for (int z = 0; z < n; z += x == 0 || x == n - 1 ? 1 : n - 1) {
                if (pass == 2) {
                    double dx = x - r, dz = z - r;
                    if ((dx * (tx - l.x0) + dz * (tz - l.z0)) / (Math.hypot(dx, dz) * far) < 0.5) continue; // 左右各 60 度
                }
                int i = (x * n + z) * h;
                for (int y = 0; y < h; y++) if (d[i + y] >= 3 && m[i + y] < pass) {
                    m[i + y] = (byte) pass;
                    if (b == q.length) q = Arrays.copyOf(q, b * 2);
                    q[b++] = i + y;
                }
            }
            while (a < b) {
                int i = q[a++], y = i % h, z = i / h % n, x = i / h / n;
                for (int k = 0; k < 6; k++) {
                    int j = switch (k) {
                        case 0 -> x > 0 ? i - n * h : -1;
                        case 1 -> x < n - 1 ? i + n * h : -1;
                        case 2 -> z > 0 ? i - h : -1;
                        case 3 -> z < n - 1 ? i + h : -1;
                        case 4 -> y > 0 ? i - 1 : -1;
                        default -> y < h - 1 ? i + 1 : -1;
                    };
                    if (j < 0 || d[j] < 3 || m[j] >= pass) continue;
                    m[j] = (byte) pass;
                    if (b == q.length) q = Arrays.copyOf(q, b * 2);
                    q[b++] = j;
                }
            }
        }
        return m;
    }

    // ------------------------------------------------------------------ 站得住、走得到

    private boolean free(int i) {
        return (c[i] & (SOLID | HURT | VOID)) == 0;
    }

    /** 站在这一格：脚下是整块的、不烫脚，脚和头都是空的。 */
    private boolean stand(int i, int y) {
        return y > 0 && y < h - 1 && (c[i - 1] & (FLOOR | HURT)) == FLOOR && free(i) && free(i + 1);
    }

    /** 脚边一圈有没有岩浆和火。 */
    private boolean hot(int x, int y, int z, int far) {
        for (int a = Math.max(0, x - far); a <= Math.min(n - 1, x + far); a++) for (int b = Math.max(0, z - far); b <= Math.min(n - 1, z + far); b++)
            for (int e = Math.max(0, y - 2); e <= Math.min(h - 1, y + 1); e++) if ((c[(a * n + b) * h + e] & HURT) != 0) return true;
        return false;
    }

    /** 这个地方四周有多宽：正上方能放下多大的空方块。 */
    private int room(int i, int y) {
        int k = 0;
        while (k < WIDE && y + k + 1 < h && d[i + k + 1] >= k + 2) k++;
        return 2 * k + 1;
    }

    private int up(int i, int y) {
        int k = 0;
        while (y + k < h && !blocked(c[i + k])) k++;
        return k;
    }

    /** 十格以内往下看，有几成是岩浆。 */
    private int lava(int x, int y, int z) {
        int all = 0, bad = 0;
        for (int a = x - 10; a <= x + 10; a += 2) for (int b = z - 10; b <= z + 10; b += 2) {
            if (a < 0 || b < 0 || a >= n || b >= n) continue;
            int i = (a * n + b) * h;
            for (int e = Math.min(h - 1, y + 2); e >= 0; e--) if (blocked(c[i + e])) {
                all++;
                if ((c[i + e] & HURT) != 0) bad++;
                break;
            }
        }
        return all == 0 ? 0 : 100 * bad / all;
    }

    /** 要塞和堡垒的砖，8 格一块地数。 */
    private int[] bricks() {
        int g = n / 8 + 1, e = h / 8 + 1;
        int[] k = new int[g * g * e];
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) {
            int i = (x * n + z) * h, j = (x / 8 * g + z / 8) * e;
            for (int y = 0; y < h; y++) if ((c[i + y] & KEEP) != 0) k[j + y / 8]++;
        }
        return k;
    }

    private int bricks(int[] k, int x, int y, int z) {
        int g = n / 8 + 1, e = h / 8 + 1, s = 0;
        for (int a = Math.max(0, x / 8 - 2); a <= Math.min(g - 1, x / 8 + 2); a++) for (int b = Math.max(0, z / 8 - 2); b <= Math.min(g - 1, z / 8 + 2); b++)
            for (int o = Math.max(0, y / 8 - 2); o <= Math.min(e - 1, y / 8 + 2); o++) s += k[(a * g + b) * e + o];
        return s;
    }

    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

    /**
     * 找。
     *
     * @param px,py,pz 人站在哪一格
     * @param bad      试过、飞不走的地方
     * @param most     路上最多一次能掉几格
     */
    public Result find(int px, int py, int pz, List<Foe> foes, List<int[]> bad, Care care, int most) {
        long t = System.nanoTime();
        int start = feet(px, py, pz);
        if (start < 0) return new Result(List.of(), 0, -1, "脚下没有能站的地方", (System.nanoTime() - t) / 1e6);
        int[] bricks = bricks();
        // 走到每个能站的地方要花多少：近的先算。一步 2，跳上去 3，往下掉按高度加，岩浆边上、灵魂沙上、怪旁边另外加
        int[] cost = new int[c.length];
        byte[] fell = new byte[c.length];
        Arrays.fill(cost, Integer.MAX_VALUE);
        Heap q = new Heap();
        cost[start] = 0;
        q.add(0, start);
        List<Spot> all = new ArrayList<>();
        int reach = 0, limit = 2 * 220;
        while (q.size > 0) {
            int i = q.pop();
            int w = q.popped;
            if (w > cost[i]) continue;
            int y = i % h, z = i / h % n, x = i / h / n;
            reach++;
            look(all, i, x, y, z, w, fell[i], foes, bad, bricks, care);
            if (w > limit) continue;
            for (int k = 0; k < 4; k++) {
                int a = x + DX[k], b = z + DZ[k];
                if (a < 1 || b < 1 || a >= n - 1 || b >= n - 1) continue;
                int j = (a * n + b) * h + y, to = -1, add = 0, down = 0;
                if (stand(j, y)) {
                    to = j;
                    add = 2;
                } else if (y + 2 < h && free(i + 2) && stand(j + 1, y + 1)) {
                    to = j + 1;
                    add = 3;
                } else if (free(j) && free(j + 1)) {
                    for (int e = 1; e <= most && y - e > 0; e++) {
                        if (stand(j - e, y - e)) {
                            to = j - e;
                            add = 2 + e + (e > 3 ? 20 : 0);
                            down = e;
                            break;
                        }
                        if (!free(j - e)) break;
                    }
                }
                if (to < 0) continue;
                int ty = to % h;
                if ((c[to - 1] & SLOW) != 0) add += 3;
                if ((c[to] & CLING) != 0 || (c[to + 1] & CLING) != 0) add += 4;
                if (hot(a, ty, b, 1)) {
                    if (care == Care.SAFE) add += 24;
                    else add += 10;
                }
                for (Foe f : foes) {
                    double away = Math.hypot(f.x - (a + l.x0 - r + 0.5), f.z - (b + l.z0 - r + 0.5));
                    if (away < f.far && Math.abs(f.y - ty - l.y0) < 8) add += (int) (12 * (1 - away / f.far));
                }
                if (w + add < cost[to]) {
                    cost[to] = w + add;
                    fell[to] = (byte) Math.max(fell[i], down);
                    q.add(w + add, to);
                }
            }
        }
        all.sort((a, b) -> Double.compare(b.score, a.score));
        // 往下看是不是岩浆比较慢，只给前面几百个看
        if (all.size() > 600) all = new ArrayList<>(all.subList(0, 600));
        all.replaceAll(s -> {
            int lava = lava(s.x - l.x0 + r, s.y - l.y0, s.z - l.z0 + r);
            return new Spot(s.x, s.y, s.z, s.room, s.up, s.out, lava, s.walk, s.drop, s.score - lava * 0.16);
        });
        all.sort((a, b) -> Double.compare(b.score, a.score));
        // 挑出几个互相离得远的，一个不行就换另一个
        List<Spot> pick = new ArrayList<>();
        for (Spot s : all) {
            boolean close = false;
            for (Spot p : pick) if (Math.hypot(p.x - s.x, p.z - s.z) < 14 && Math.abs(p.y - s.y) < 10) {
                close = true;
                break;
            }
            if (!close) pick.add(s);
            if (pick.size() >= 8) break;
        }
        int y = start % h;
        Spot here = new Spot(px, py, pz, room(start, y), up(start, y), gate(start, y), lava(start / h / n, y, start / h % n), 0, 0, 0);
        return new Result(pick, reach, start, "现在站的地方：" + here, (System.nanoTime() - t) / 1e6);
    }

    /** 走不到、但是够宽的地方，要挖过去。离得近的在前面。 */
    public List<Spot> beyond(int px, int py, int pz, List<int[]> bad, int far) {
        int[] bricks = bricks();
        List<Spot> all = new ArrayList<>();
        int cx = px - l.x0 + r, cy = py - l.y0, cz = pz - l.z0 + r;
        for (int x = Math.max(WIDE + 1, cx - far); x <= Math.min(n - 2 - WIDE, cx + far); x++) for (int z = Math.max(WIDE + 1, cz - far); z <= Math.min(n - 2 - WIDE, cz + far); z++) {
            int b = (x * n + z) * h;
            for (int y = Math.max(1, cy - far); y <= Math.min(h - 10, cy + far); y++) {
                int i = b + y;
                if (d[i + 3] < 4 || !stand(i, y) || room(i, y) < 7 || up(i, y) < 8 || gate(i, y) == 0) continue;
                double w = Math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz));
                if (w > far || hot(x, y, z, 3) || bricks(bricks, x, y, z) >= 40) continue;
                int wx = x + l.x0 - r, wy = y + l.y0, wz = z + l.z0 - r;
                boolean no = false;
                for (int[] o : bad) if (Math.hypot(o[0] - wx, o[2] - wz) < o[3] && Math.abs(o[1] - wy) < o[3]) no = true;
                if (!no) all.add(new Spot(wx, wy, wz, room(i, y), up(i, y), gate(i, y), lava(x, y, z), (int) w, 0, 60 - w));
            }
        }
        all.sort((a, b) -> Double.compare(b.score, a.score));
        List<Spot> pick = new ArrayList<>();
        for (Spot s : all) {
            boolean close = false;
            for (Spot p : pick) if (Math.hypot(p.x - s.x, p.z - s.z) < 10 && Math.abs(p.y - s.y) < 10) {
                close = true;
                break;
            }
            if (!close) pick.add(s);
            if (pick.size() >= 4) break;
        }
        return pick;
    }

    /** 人在这一格，算站在哪里。站在边上、半砖上的时候，格子会差一点。 */
    private int feet(int px, int py, int pz) {
        for (int e : new int[]{0, 1, -1, -2}) {
            if (l.in(px, py + e, pz) && stand(l.at(px, py + e, pz), py + e - l.y0)) return l.at(px, py + e, pz);
        }
        for (int e : new int[]{0, 1, -1}) for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++)
            if (l.in(px + a, py + e, pz + b) && stand(l.at(px + a, py + e, pz + b), py + e - l.y0)) return l.at(px + a, py + e, pz + b);
        return -1;
    }

    /** 上面那一团空气通到哪。 */
    private int gate(int i, int y) {
        int m = 0;
        for (int k = 1; k <= 6 && y + k < h; k++) m = Math.max(m, out[i + k]);
        return m;
    }

    /** 这个地方值不值得去。 */
    private void look(List<Spot> all, int i, int x, int y, int z, int w, int drop, List<Foe> foes, List<int[]> bad, int[] bricks, Care care) {
        // 太靠边的看不全
        if (Math.min(Math.min(x, z), Math.min(n - 1 - x, n - 1 - z)) <= WIDE) return;
        int room = room(i, y);
        if (room < 5) return;
        int up = up(i, y), gate = gate(i, y);
        if (up < 6 || gate == 0 && care == Care.SAFE) return;
        if (hot(x, y, z, care == Care.SAFE ? 3 : 1)) return;
        int wx = x + l.x0 - r, wy = y + l.y0, wz = z + l.z0 - r;
        for (int[] b : bad) if (Math.hypot(b[0] - wx, b[2] - wz) < b[3] && Math.abs(b[1] - wy) < b[3]) return;
        double s = Math.min(room, 13) * 5 + Math.min(up, 30) * 0.6 + (gate == 2 ? 16 : gate == 1 ? 6 : -30) - w * 0.14;
        for (Foe f : foes) {
            double away = Math.sqrt((f.x - wx - 0.5) * (f.x - wx - 0.5) + (f.y - wy) * (f.y - wy) + (f.z - wz - 0.5) * (f.z - wz - 0.5));
            if (away < f.far) {
                if (care == Care.SAFE) return;
                s -= 30 * (1 - away / f.far);
            }
        }
        int k = bricks(bricks, x, y, z);
        if (k >= 40) {
            if (care == Care.SAFE && k >= 160) return;
            s -= Math.min(25, k / 12.0);
        }
        if ((c[i - 1] & SLOW) != 0) s -= 6;
        all.add(new Spot(wx, wy, wz, room, up, gate, 0, w / 2, drop, s));
    }

    /** 离开起点最近的障碍，给日志看的。 */
    public int clear(int x, int y, int z) {
        return l.in(x, y, z) ? d[l.at(x, y, z)] : 0;
    }

    /** 小的先出来的堆。 */
    private static final class Heap {
        private long[] a = new long[4096];
        int size, popped;

        void add(int w, int i) {
            if (size == a.length) a = Arrays.copyOf(a, size * 2);
            long v = (long) w << 32 | i;
            int k = size++;
            while (k > 0) {
                int p = (k - 1) >> 1;
                if (a[p] <= v) break;
                a[k] = a[p];
                k = p;
            }
            a[k] = v;
        }

        int pop() {
            long top = a[0], v = a[--size];
            int k = 0;
            while (true) {
                int s = 2 * k + 1;
                if (s >= size) break;
                if (s + 1 < size && a[s + 1] < a[s]) s++;
                if (a[s] >= v) break;
                a[k] = a[s];
                k = s;
            }
            a[k] = v;
            popped = (int) (top >> 32);
            return (int) top;
        }
    }
}
