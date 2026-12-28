package dadou.banyun.core;

import java.util.List;

/**
 * 末影珍珠的飞行模拟，一刻一刻照着 1.21.4 服务器的算法走（2b2t 现在是 1.21.4，珍珠怎么飞由服务器说了算）：
 *   1. 先减重力 0.03，再乘阻力（上一刻泡在水里是 0.8，否则 0.99）
 *   2. 从现在的位置到下一个位置拉一条线，线碰到任何方块的碰撞箱，珍珠就触发、把人传送过去
 *   3. 挪到新位置。这一刻碰到的每一格气泡柱各往上托一次 +0.06（那一格正上方是空气的话 +0.1）
 *   4. 看新位置是不是泡在水里，下一刻的阻力用它
 * 初速 1.5，散布是方向向量每个轴 ±0.0172275。
 *
 * 珍珠沉到水底不会弹回来：水底那块灵魂沙也是方块，碰到一样触发。
 * 所以水柱太浅的话，从上面直着扔下去一定会砸到底，人被传送进水柱里。
 */
public final class PearlSim {
    public static final double SPEED = 1.5;
    public static final double GRAVITY = 0.03;
    /** 游戏里这两个阻力是单精度数，照原样用，免得和服务器差出一点点。 */
    public static final double AIR = 0.99f;
    public static final double WATER = 0.8f;
    /** 原版散布：方向向量每个轴加 ±0.0172275 以内的随机数。 */
    public static final double SPREAD = 0.0172275;
    /** 珍珠的碰撞箱是 0.25 见方，位置是底面的正中间。 */
    private static final double SIZE = 0.25, HALF = 0.125;
    /** 1.21.4：一刻里走了差不多一格以上，沿途经过的方块才算数，否则只看停下来的地方。 */
    private static final double LONG_MOVE = 0.99999f * 0.99999f;

    /** 水柱那一列里，每一格是什么。 */
    public static final byte EMPTY = 0, OTHER = 1, STILL = 2, UP = 3, DOWN = 4;

    /** 碰撞箱。 */
    public record Box(double x1, double y1, double z1, double x2, double y2, double z2) {
        boolean inside(double x, double y, double z) {
            return x > x1 && x < x2 && y > y1 && y < y2 && z > z1 && z < z2;
        }

        public double gap(double x, double y, double z) {
            double dx = Math.max(0, Math.max(x1 - x, x - x2));
            double dy = Math.max(0, Math.max(y1 - y, y - y2));
            double dz = Math.max(0, Math.max(z1 - z, z - z2));
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        /** 珍珠在 (x, z) 这条竖线上、从 low 到 high 之间浮动，会不会撞到这块板。 */
        public boolean blocks(double x, double z, double low, double high, double slack) {
            return x > x1 - slack && x < x2 + slack && z > z1 - slack && z < z2 + slack && low < y2 + slack && high > y1 - slack;
        }

        public boolean hits(Box o) {
            return x1 < o.x2 && x2 > o.x1 && y1 < o.y2 && y2 > o.y1 && z1 < o.z2 && z2 > o.z1;
        }
    }

    /**
     * 珍珠自己在水柱里上下走一趟的结果（不管四周的墙）。
     *
     * @param lowest 最深沉到哪。砸到底的话就是水底的高度
     * @param hit    砸到水底了
     * @param peak   浮上来以后最高到过哪
     * @param low    稳定下来以后，最低浮到哪
     * @param high   稳定下来以后，最高浮到哪
     * @param floats 浮得起来（有往上的气泡柱）
     */
    public record Dive(double lowest, boolean hit, double peak, double low, double high, boolean floats) {
    }

    /**
     * 水柱周围的环境。
     *
     * @param boxes    附近所有方块的碰撞箱
     * @param cx,cz    水柱那一格的坐标
     * @param waterTop 水面高度
     * @param waterLow 水底高度（最底下那格水下面的方块的顶面）
     * @param base     column 第 0 格的 y
     * @param column   水柱这一列从下到上每一格是什么：EMPTY 空气、OTHER 别的方块、STILL 不冒泡的水、UP 往上托的气泡柱、DOWN 往下吸的气泡柱
     * @param soft     水底当成碰不到的。只有你确定自己的水柱没问题、是这里算错了才用
     * @param peak     珍珠浮上来以后最高能到哪
     */
    public record World(List<Box> boxes, int cx, int cz, double waterTop, double waterLow, int base, byte[] column, boolean soft, double peak) {
        public World {
            // 珍珠只会在水柱附近一格内活动，远处的方块不用算
            boxes = boxes.stream().filter(b -> b.x1 < cx + 1.6 && b.x2 > cx - 0.6 && b.z1 < cz + 1.6 && b.z2 > cz - 0.6
                && b.y2 > waterLow - 1 && b.y1 < Math.max(waterTop, peak) + 6).toList();
        }

        public World(List<Box> boxes, int cx, int cz, double waterTop, double waterLow, int base, byte[] column, boolean soft) {
            this(boxes, cx, cz, waterTop, waterLow, base, column, soft, PearlSim.dive(cx, cz, waterTop, waterLow, base, column, waterTop + 1.2, -SPEED).peak);
        }

        /** 最简单的水柱：从水底到水面全是往上托的气泡柱，水面上是空气。测试用。 */
        public World(List<Box> boxes, int cx, int cz, double waterTop, double waterLow) {
            this(boxes, cx, cz, waterTop, waterLow, (int) Math.ceil(waterLow) - 1, plain(waterTop, waterLow), false);
        }

        private static byte[] plain(double waterTop, double waterLow) {
            int low = (int) Math.ceil(waterLow), top = (int) Math.floor(waterTop);
            byte[] c = new byte[top - low + 2];
            c[0] = OTHER;
            for (int i = 1; i < c.length; i++) c[i] = UP;
            return c;
        }

        byte kind(int y) {
            int i = y - base;
            return i < 0 ? OTHER : i >= column.length ? EMPTY : column[i];
        }

        /** 这块碰撞箱是不是水底。 */
        boolean floor(Box b) {
            return b.y2 <= waterLow + 1e-6 && b.x1 < cx + 1 && b.x2 > cx && b.z1 < cz + 1 && b.z2 > cz;
        }

        /** 从脚底高度 feet 蹲着直直往下扔，珍珠在水柱里会怎么走。 */
        public Dive dive(double feet) {
            return PearlSim.dive(cx, cz, waterTop, waterLow, base, column, feet + ThrowPlanner.SNEAK_EYE - ThrowPlanner.START_BELOW_EYE, -SPEED * (1 + SPREAD));
        }

        /** 水柱里有没有往上托的气泡柱。没有的话珍珠只会一直往下沉。 */
        public boolean bubbles() {
            for (byte k : column) if (k == UP) return true;
            return false;
        }

        /** 气泡柱是往下吸的（底下垫的是岩浆块）。 */
        public boolean sucks() {
            for (byte k : column) if (k == DOWN) return true;
            return false;
        }
    }

    /**
     * @param ok     没有撞到任何东西，落进了水柱，而且浮上来以后也一直没碰到东西
     * @param gap    全程离墙和活板门最近的距离（不算水底）
     * @param bottom 砸到了水底
     * @param floor  最低的时候离水底还有多远
     */
    public record Shot(boolean ok, double gap, boolean bottom, double floor) {
    }

    private static final Shot MISS = new Shot(false, 0, false, 0), BOTTOM = new Shot(false, 0, true, 0);

    private PearlSim() {
    }

    public static double[] look(double yaw, double pitch) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        return new double[]{-Math.sin(ry) * Math.cos(rp), -Math.sin(rp), Math.cos(ry) * Math.cos(rp)};
    }

    // ------------------------------------------------------------------ 水和气泡

    private static byte kind(int base, byte[] column, int y) {
        int i = y - base;
        return i < 0 ? OTHER : i >= column.length ? EMPTY : column[i];
    }

    /** 珍珠的箱子有没有伸进水柱那一格。 */
    private static boolean over(int cx, int cz, double x, double z, double half) {
        return Math.floor(x - half) <= cx && Math.floor(x + half) >= cx && Math.floor(z - half) <= cz && Math.floor(z + half) >= cz;
    }

    /** 泡在水里没有：箱子缩小 0.001 以后，底面不高于它碰到的某一格水的水面。 */
    private static boolean wet(int cx, int cz, int base, byte[] column, double x, double y, double z) {
        if (!over(cx, cz, x, z, HALF - 0.001)) return false;
        double min = y + 0.001;
        int from = (int) Math.floor(min), to = (int) Math.ceil(y + SIZE - 0.001);
        for (int by = from; by < to; by++) {
            if (kind(base, column, by) < STILL) continue;
            double surface = by + (kind(base, column, by + 1) >= STILL ? 1.0 : 8 / 9.0);
            if (surface >= min) return true;
        }
        return false;
    }

    /**
     * 这一刻从 y0 挪到 y1，气泡柱把竖直速度改成多少。
     * 碰到的每一格气泡柱各算一次：停下来时箱子占着的格子；这一刻走了一格以上的话，沿途经过的也算。
     */
    private static double push(int cx, int cz, int base, byte[] column, double y0, double y1, double x1, double z1, double moved, double vy) {
        if (!over(cx, cz, x1, z1, HALF)) return vy;
        int lo = (int) Math.floor(y1), hi = (int) Math.floor(y1 + SIZE);
        if (moved >= LONG_MOVE) {
            lo = Math.min(lo, (int) Math.floor(Math.min(y0, y1)));
            hi = Math.max(hi, (int) Math.floor(Math.max(y0, y1)));
        }
        for (int by = hi; by >= lo; by--) {
            byte k = kind(base, column, by);
            if (k < UP) continue;
            boolean open = kind(base, column, by + 1) == EMPTY;
            if (k == UP) vy = open ? Math.min(1.8, vy + 0.1) : Math.min(0.7, vy + 0.06);
            else vy = open ? Math.max(-0.9, vy - 0.03) : Math.max(-0.3, vy - 0.03);
        }
        return vy;
    }

    /** 测试用：只看竖直方向，不管墙也不管水底，每一刻的高度。 */
    public static double[] path(World w, double y, double vy, int ticks) {
        double x = w.cx + 0.5, z = w.cz + 0.5;
        double[] out = new double[ticks];
        boolean wet = false;
        for (int t = 0; t < ticks; t++) {
            vy -= GRAVITY;
            vy *= wet ? WATER : AIR;
            double ny = y + vy;
            vy = push(w.cx, w.cz, w.base, w.column, y, ny, x, z, (ny - y) * (ny - y), vy);
            y = ny;
            wet = wet(w.cx, w.cz, w.base, w.column, x, y, z);
            out[t] = y;
        }
        return out;
    }

    /** 只看竖直方向：从 y 以 vy 的速度往下扔进水柱正中间，之后会怎么走。四周的墙不管，只认水底。 */
    static Dive dive(int cx, int cz, double waterTop, double waterLow, int base, byte[] column, double y, double vy) {
        double x = cx + 0.5, z = cz + 0.5, lowest = y, peak = -1e9, low = 1e9, high = -1e9;
        boolean wet = false, ever = false, hit = false, rising = false;
        int since = -1;
        for (int t = 0; t < 2400; t++) {
            vy -= GRAVITY;
            vy *= wet ? WATER : AIR;
            double ny = y + vy;
            if (ny <= waterLow) {
                // 砸到底了。真的游戏里到这就触发了；这里让它停在水底接着算，好知道浮上来以后会到多高
                hit = true;
                ny = waterLow + 0.01;
                vy = 0;
            }
            vy = push(cx, cz, base, column, y, ny, x, z, (ny - y) * (ny - y), vy);
            y = ny;
            wet = wet(cx, cz, base, column, x, y, z);
            ever |= wet;
            lowest = Math.min(lowest, y);
            if (ever && vy > 0) rising = true;
            if (rising) peak = Math.max(peak, y);
            if (rising && vy <= 0 && since < 0) since = 0;
            if (since >= 0) {
                // 第一次到顶以后先放它晃一会儿，再记稳定时的高低
                if (++since > 60) {
                    low = Math.min(low, y);
                    high = Math.max(high, y);
                }
                if (since > 200) break;
            }
        }
        boolean floats = since >= 0;
        if (!floats) {
            peak = waterTop + 1.2;
            low = high = y;
        }
        return new Dive(hit ? waterLow : lowest, hit, peak, low, high, floats);
    }

    // ------------------------------------------------------------------ 试扔

    /**
     * 试扔一次。
     *
     * @param ex,ey,ez 这一次的随机散布
     * @param full     一直算到珍珠浮上来、上下晃稳为止。false 只算到它沉到最低点，后面按一条竖线粗略检查，快得多
     */
    public static Shot fly(World w, double x, double y, double z, double yaw, double pitch, double ex, double ey, double ez, boolean full) {
        double[] d = look(yaw, pitch);
        double vx = (d[0] + ex) * SPEED, vy = (d[1] + ey) * SPEED, vz = (d[2] + ez) * SPEED;
        double gap = 9, floor = 9;
        boolean wet = false, ever = false, rising = false;
        int since = -1;
        for (int t = 0; t < 2400; t++) {
            vy -= GRAVITY;
            double drag = wet ? WATER : AIR;
            vx *= drag;
            vy *= drag;
            vz *= drag;
            double nx = x + vx, ny = y + vy, nz = z + vz;
            // 这一刻的路线最先碰到哪一块
            Box first = null;
            double at = 2;
            for (Box b : w.boxes) {
                double e = touch(b, x, y, z, nx, ny, nz);
                if (e < at) {
                    at = e;
                    first = b;
                }
            }
            boolean sunk = false;
            if (first != null) {
                if (!w.floor(first)) return MISS;
                if (!w.soft) return BOTTOM;
                sunk = true;
            }
            if (sunk) {
                // 水底当成碰不到：停在水底上面一点，接着算它浮上来
                double k = vy == 0 ? 1 : Math.max(0, Math.min(1, (w.waterLow + 0.05 - y) / vy));
                nx = x + vx * k;
                ny = w.waterLow + 0.05;
                nz = z + vz * k;
                vy = 0;
                floor = 0;
            }
            // 走得快的时候沿途多看几个点，慢了只看终点
            int n = Math.abs(vx) + Math.abs(vy) + Math.abs(vz) > 0.25 ? 4 : 1;
            for (int s = 1; s <= n; s++) {
                double k = s / (double) n, qx = x + (nx - x) * k, qy = y + (ny - y) * k, qz = z + (nz - z) * k;
                for (Box b : w.boxes) if (!w.floor(b)) gap = Math.min(gap, b.gap(qx, qy, qz));
            }
            double moved = (nx - x) * (nx - x) + (ny - y) * (ny - y) + (nz - z) * (nz - z);
            vy = push(w.cx, w.cz, w.base, w.column, y, ny, nx, nz, moved, vy);
            x = nx;
            y = ny;
            z = nz;
            wet = wet(w.cx, w.cz, w.base, w.column, x, y, z);
            ever |= wet;
            if (ever && !sunk) floor = Math.min(floor, y - w.waterLow);
            if (!ever) {
                if (y < w.waterLow - 2) return MISS;
                continue;
            }
            if (vy > 0) rising = true;
            if (!full) {
                if (vy >= 0) return rise(w, x, y, z, vx, vz, gap, floor);
                continue;
            }
            if (rising && vy <= 0 && since < 0) since = 0;
            // 第一次到顶以后再看六秒，确认上下晃的时候也碰不到东西
            if (since >= 0 && ++since > 120) break;
        }
        if (!ever || !rising || x <= w.cx || x >= w.cx + 1 || z <= w.cz || z >= w.cz + 1) return MISS;
        return new Shot(true, gap, false, floor);
    }

    /** 只算到最低点的粗略版本。 */
    public static Shot fly(World w, double x, double y, double z, double yaw, double pitch, double ex, double ey, double ez) {
        return fly(w, x, y, z, yaw, pitch, ex, ey, ez, false);
    }

    /**
     * 粗略版本用：沉到最低点以后往上浮。横向速度每刻只剩 0.8，还会再漂 4 倍当前速度那么远，
     * 之后就在那条竖线上起伏。竖线一直查到珍珠最高能到的地方，免得浮上来时蹭到打开的活板门。
     */
    private static Shot rise(World w, double x, double y, double z, double vx, double vz, double gap, double floor) {
        double fx = x + vx * 4, fz = z + vz * 4;
        if (fx <= w.cx || fx >= w.cx + 1 || fz <= w.cz || fz >= w.cz + 1) return MISS;
        double top = w.peak + 0.3;
        for (Box b : w.boxes) {
            if (w.floor(b)) continue;
            if (crosses(b, x, y, z, fx, y, fz) || crosses(b, fx, y, fz, fx, top, fz)) return MISS;
            for (double q = y; q <= top; q += 0.25) gap = Math.min(gap, b.gap(fx, q, fz));
        }
        return new Shot(true, gap, false, floor);
    }

    /** 线段是否穿过碰撞箱。 */
    public static boolean crosses(Box b, double x, double y, double z, double nx, double ny, double nz) {
        return touch(b, x, y, z, nx, ny, nz) <= 1;
    }

    /** 线段走到多远（0 到 1）时碰到碰撞箱。没碰到返回 2。 */
    private static double touch(Box b, double x, double y, double z, double nx, double ny, double nz) {
        if (Math.max(x, nx) <= b.x1 || Math.min(x, nx) >= b.x2 || Math.max(y, ny) <= b.y1 || Math.min(y, ny) >= b.y2
            || Math.max(z, nz) <= b.z1 || Math.min(z, nz) >= b.z2) return 2;
        return enter(b, x, y, z, nx, ny, nz);
    }

    /** 线段走到多远（0 到 1）时进入碰撞箱。没碰到返回 2。 */
    public static double enter(Box b, double x, double y, double z, double nx, double ny, double nz) {
        if (b.inside(x, y, z)) return 0;
        double lo = 0, hi = 1;
        double[] p = {x, y, z}, q = {nx, ny, nz}, mn = {b.x1, b.y1, b.z1}, mx = {b.x2, b.y2, b.z2};
        for (int i = 0; i < 3; i++) {
            double d = q[i] - p[i];
            if (Math.abs(d) < 1e-12) {
                if (p[i] <= mn[i] || p[i] >= mx[i]) return 2;
            } else {
                double a = (mn[i] - p[i]) / d, c = (mx[i] - p[i]) / d;
                lo = Math.max(lo, Math.min(a, c));
                hi = Math.min(hi, Math.max(a, c));
                if (lo > hi) return 2;
            }
        }
        return lo;
    }
}
