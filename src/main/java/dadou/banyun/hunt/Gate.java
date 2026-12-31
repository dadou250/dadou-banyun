package dadou.banyun.hunt;

/** 下界门换算：看到一扇门，算出另一边在哪，再看本子里有没有正好是一对的。 */
public final class Gate {
    public static final String WORLD = "overworld", NETHER = "the_nether", END = "the_end";

    private Gate() {
    }

    public static String other(String dim) {
        return dim.equals(NETHER) ? WORLD : dim.equals(WORLD) ? NETHER : "";
    }

    public static String title(String dim) {
        return switch (dim) {
            case WORLD -> "主世界";
            case NETHER -> "地狱";
            case END -> "末地";
            default -> dim;
        };
    }

    /** 从这边的 v 换算到另一边。 */
    public static int across(String dim, int v) {
        return dim.equals(NETHER) ? v * 8 : Math.floorDiv(v, 8);
    }

    /**
     * 从这个世界穿过去，游戏在多大范围里找现成的门，单位是另一边的格子。
     * 去地狱只找前后 16 格，回主世界找前后 128 格。
     */
    public static int reach(String dim) {
        return dim.equals(NETHER) ? 128 : 16;
    }

    /** 给人看的一句话。 */
    public static String say(String dim, int x, int z) {
        String o = other(dim);
        return o.isEmpty() ? "" : "另一边在" + title(o) + " " + across(dim, x) + ", " + across(dim, z) + " 附近，前后最多差 " + reach(dim) + " 格";
    }

    /** 从 a 这扇门穿过去，会不会落到 b 那扇门。差得越少越准，对不上返回 -1。 */
    static double pair(String dim, int ax, int az, int bx, int bz) {
        int r = reach(dim), dx = Math.abs(across(dim, ax) - bx), dz = Math.abs(across(dim, az) - bz);
        return dx > r || dz > r ? -1 : Math.sqrt((double) dx * dx + (double) dz * dz);
    }

    /** 本子里和这扇门是一对的那条。没有返回 null。 */
    public static Site match(Book book, String dim, int x, int z) {
        String o = other(dim);
        if (o.isEmpty()) return null;
        Site best = null;
        double d = Double.MAX_VALUE;
        for (Site s : book.near(o, across(dim, x), across(dim, z), reach(dim) * 1.5)) {
            if (s.count(Thing.GATE) == 0) continue;
            for (Clue c : s.clues.values()) {
                if (!c.has.containsKey(Thing.GATE)) continue;
                double q = pair(dim, x, z, c.x, c.z);
                if (q >= 0 && q < d) {
                    d = q;
                    best = s;
                }
            }
        }
        return best;
    }
}
