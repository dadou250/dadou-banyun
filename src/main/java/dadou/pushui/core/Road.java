package dadou.pushui.core;

import dadou.pushui.core.Game.Cell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 方环上的路。环是两格宽的黑曜石：人走外侧那一排，水铺在内侧那一排。
 * 这里把外侧那一排从起点开始一格一格往前编号，到拐角自己拐弯。
 */
public final class Road {
    /** 往里数这么多格都是实的，才算是横着的另一条路（拐角），不会把自己垫的一两块当成路。 */
    private static final int STRIP = 8;

    /** 外侧那一排的一格。go 是走到这一格的方向，in 是内侧在哪边。 */
    public record Step(int i, int x, int z, Dir go, Dir in) {
        /** 内侧那一格，水铺在它上面。 */
        public int ix() {
            return x + in.dx;
        }

        public int iz() {
            return z + in.dz;
        }

        /** 再往里一格，本来是悬空的，水从这里流下去。 */
        public int hx() {
            return x + 2 * in.dx;
        }

        public int hz() {
            return z + 2 * in.dz;
        }

        /** 外侧再往外一格，也是悬空的。 */
        public int ox() {
            return x - in.dx;
        }

        public int oz() {
            return z - in.dz;
        }
    }

    private final Game game;
    /** 黑曜石在哪一层。人站在它上面一层。 */
    public final int floor;
    private final List<Step> steps = new ArrayList<>();
    private final Map<Long, Integer> index = new HashMap<>();
    private final Set<Long> hung = new HashSet<>();
    private int turned = 100;
    /** 路上单独立着的黑曜石。算在路里，走到跟前再挖。 */
    private final Set<Long> strays = new HashSet<>();
    private String end;
    private boolean waiting;

    public Road(Game game, int floor, int x, int z, Dir go, Dir in) {
        this.game = game;
        this.floor = floor;
        add(x, z, go, in);
    }

    private static long key(int x, int z) {
        return (long) x << 32 ^ z & 0xffffffffL;
    }

    private void add(int x, int z, Dir go, Dir in) {
        index.put(key(x, z), steps.size());
        steps.add(new Step(steps.size(), x, z, go, in));
    }

    public Step get(int i) {
        return steps.get(i);
    }

    public int size() {
        return steps.size();
    }

    /** 路到头的原因。还没到头是 null。 */
    public String end() {
        return end;
    }

    /** 自己在路上放的一块，也可以挖。 */
    public void mark(Step s) {
        strays.add(key(s.x, s.z));
    }

    /** 这一格路上立着的那块，是认路时看准了可以挖的。 */
    public boolean stray(Step s) {
        return strays.contains(key(s.x, s.z));
    }

    /**
     * 是不是单独立着的一块黑曜石：前后左右和上面都没有别的方块，过了它还有路。
     * 小屋的墙、台子都是连着的，不算，不会去动。
     */
    public static boolean alone(Game game, int floor, int x, int z, Dir go) {
        if (!game.obsidian(x, floor + 1, z) || game.at(x, floor + 2, z) != Cell.AIR) return false;
        for (Dir d : Dir.values()) {
            Cell c = game.at(x + d.dx, floor + 1, z + d.dz);
            if (c == Cell.SOLID || c == Cell.JUNK || c == Cell.UNKNOWN) return false;
        }
        Cell head = game.at(x + go.dx, floor + 2, z + go.dz);
        return game.at(x + go.dx, floor, z + go.dz) == Cell.SOLID && head != Cell.SOLID && head != Cell.JUNK;
    }

    /** 前面的地图还没加载出来。 */
    public boolean waiting() {
        return waiting;
    }

    // ------------------------------------------------------------------ 看方块

    public boolean solid(int x, int z) {
        return game.at(x, floor, z) == Cell.SOLID;
    }

    /** 往里这一条是不是一整条路。 */
    private boolean strip(int x, int z, Dir in) {
        for (int k = 1; k <= STRIP; k++) if (!solid(x + k * in.dx, z + k * in.dz)) return false;
        return true;
    }

    /** 自己垫的黑曜石记一下，免得以为那里是路。 */
    public void hang(int x, int z) {
        hung.add(key(x, z));
    }

    /** 内侧这一格旁边是悬空的，水能流下去，所以要铺。 */
    public boolean edge(Step s) {
        if (!solid(s.ix(), s.iz())) return false;
        return !solid(s.hx(), s.hz()) || hung.contains(key(s.hx(), s.hz())) || !solid(s.hx() + s.in.dx, s.hz() + s.in.dz);
    }

    public Cell water(Step s) {
        return game.at(s.ix(), floor + 1, s.iz());
    }

    /** 人要走的那一格：脚下是实的，身体和头的位置里有什么。空的才能走。 */
    public Cell lane(Step s) {
        if (!solid(s.x, s.z)) return game.at(s.x, floor, s.z) == Cell.UNKNOWN ? Cell.UNKNOWN : Cell.JUNK;
        Cell feet = game.at(s.x, floor + 1, s.z), head = game.at(s.x, floor + 2, s.z);
        return feet != Cell.AIR ? feet : head;
    }

    // ------------------------------------------------------------------ 往前认路

    /** 往前多认一格。认不下去就返回 false，原因看 end() 和 waiting()。 */
    public boolean grow() {
        if (end != null) return false;
        waiting = false;
        Step s = steps.getLast();
        Dir go = s.go, in = s.in;
        if (turned >= 3 && strip(s.x, s.z, in) && strip(s.x - go.dx, s.z - go.dz, in)) {
            // 站在横着那条路靠外的一排上了，拐进去
            go = s.in;
            in = s.go.back();
            turned = 0;
        }
        int x = s.x + go.dx, z = s.z + go.dz;
        Cell c = game.at(x, floor, z);
        if (c == Cell.UNKNOWN || game.at(x + STRIP * in.dx, floor, z + STRIP * in.dz) == Cell.UNKNOWN) {
            waiting = true;
            if (turned == 0) turned = 100;
            return false;
        }
        if (c != Cell.SOLID) end = "前面没有路了";
        else if (index.containsKey(key(x, z))) end = "转完一整圈了";
        else {
            Cell feet = game.at(x, floor + 1, z), head = game.at(x, floor + 2, z);
            if (feet == Cell.SOLID || feet == Cell.JUNK || head == Cell.SOLID || head == Cell.JUNK) {
                if (alone(game, floor, x, z, go)) strays.add(key(x, z));
                else end = "前面有方块挡着路";
            }
        }
        if (end != null) return false;
        turned++;
        add(x, z, go, in);
        return true;
    }

    /** 离这个位置最近的一格，只在上次那格附近找。 */
    public int near(double x, double z, int hint) {
        int best = hint;
        double d = Double.MAX_VALUE;
        for (int i = Math.max(0, hint - 5); i <= Math.min(size() - 1, hint + 5); i++) {
            Step s = get(i);
            double dx = x - s.x - 0.5, dz = z - s.z - 0.5, q = dx * dx + dz * dz;
            if (q < d) {
                d = q;
                best = i;
            }
        }
        return best;
    }

    /** 从第 i 格挪到第 i+1 格是往哪边走。 */
    public Dir next(int i) {
        return get(i + 1).go;
    }
}
