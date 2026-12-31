package dadou.banyun.hunt;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 天然图鉴：每个世界里天然有哪些方块，每种天然建筑里一个区块最多有几个什么。
 *
 * 里面的数不是猜的。让真的 26.3 自己生成了一万六千多个区块，二十种建筑每种找好几处，把方块全数了一遍，
 * 再和游戏自带的建筑图纸对过。做图鉴的办法在 tools/natural.py。
 */
public final class Atlas {
    public static final String[] DIMS = {Gate.WORLD, Gate.NETHER, Gate.END};

    private final Map<String, Integer> index = new HashMap<>();
    private final List<String> names = new ArrayList<>();
    private final List<Thing> things = new ArrayList<>();
    /** 每个世界一位：天然就有。往上再三位是 2023 年 8 月以前的老地形。 */
    private final List<Integer> wild = new ArrayList<>();
    /** 每种建筑里，一个区块最多有几个。没有的就是 0。 */
    private final Map<Integer, int[]> most = new HashMap<>();

    private static Atlas now;

    public static synchronized Atlas get() {
        if (now == null) {
            try (InputStream in = Atlas.class.getResourceAsStream("/assets/dadou-banyun/hunt/natural.txt")) {
                if (in == null) throw new IOException("jar 里没有天然图鉴");
                now = new Atlas(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return now;
    }

    Atlas(BufferedReader in) throws IOException {
        int dim = -1;
        Land land = null;
        for (String s; (s = in.readLine()) != null; ) {
            s = s.strip();
            if (s.isEmpty() || s.startsWith("//")) continue;
            if (s.startsWith("@")) {
                // 后面带 _old 的是老地形，记在往上三位
                boolean old = s.endsWith("_old");
                dim = dim(s.substring(1, s.length() - (old ? 4 : 0))) + (old ? 3 : 0);
                land = null;
                continue;
            }
            if (s.startsWith("#")) {
                land = Land.valueOf(s.substring(1));
                dim = -1;
                continue;
            }
            for (String w : s.split(" ")) {
                int c = w.indexOf(':'), i = id(c < 0 ? w : w.substring(0, c));
                if (land != null) most.computeIfAbsent(i, k -> new int[Land.ALL.length])[land.ordinal()] = Integer.parseInt(w.substring(c + 1));
                else if (dim >= 0) wild.set(i, wild.get(i) | 1 << dim);
            }
        }
    }

    public static int dim(String dim) {
        return switch (dim) {
            case Gate.WORLD -> 0;
            case Gate.NETHER -> 1;
            case Gate.END -> 2;
            default -> -1;
        };
    }

    /** 方块的编号。没见过的给一个新的。 */
    public synchronized int id(String name) {
        Integer i = index.get(name);
        if (i != null) return i;
        int n = names.size();
        index.put(name, n);
        names.add(name);
        things.add(name.startsWith("=") ? kind(name.substring(1), true) : thing(name));
        wild.add(0);
        return n;
    }

    public synchronized String name(int id) {
        return names.get(id);
    }

    /** 这种方块在这个世界里天然就有，不用数。 */
    public synchronized boolean wild(int dim, int id) {
        return dim < 0 || (wild.get(id) & 1 << dim) != 0;
    }

    /** 老地形里天然也会有。 */
    public synchronized boolean early(int dim, int id) {
        return dim < 0 || dim == 2 && wild(dim, id) || (wild.get(id) & 8 << dim) != 0;
    }

    synchronized Thing kind(int id) {
        return things.get(id);
    }

    /** 两个小箱子拼成的大箱子单独算一样，编号前面带个等号。 */
    public static Thing kind(String name, boolean twin) {
        if (!twin) return thing(name);
        return name.equals("chest") || name.equals("trapped_chest") ? Thing.DOUBLE : null;
    }

    /** 横着放的另算一份：图鉴里写成 ~方块名。 */
    synchronized int tilted(int id) {
        return id("~" + names.get(id));
    }

    /** 这种建筑里，一个区块里本来最多有几个。 */
    int natural(Land l, int id) {
        int[] m = most.get(id);
        return m == null ? 0 : m[l.ordinal()];
    }

    /** 一种方块说明什么。没有特别说法的都算「人造的方块」。 */
    static Thing thing(String s) {
        if (s.endsWith("shulker_box")) return Thing.SHULKER;
        if (s.equals("trapped_chest")) return Thing.TRAPPED;
        if (s.equals("ender_chest")) return Thing.ENDER;
        if (s.equals("chest") || s.endsWith("copper_chest")) return Thing.CHEST;
        if (s.endsWith("_bed")) return Thing.BED;
        if (s.endsWith("_banner")) return Thing.BANNER;
        if (s.endsWith("_head") && !s.equals("piston_head") || s.endsWith("_skull")) return Thing.HEAD;
        if (s.endsWith("anvil")) return Thing.ANVIL;
        if (s.endsWith("torch") && !s.startsWith("redstone") || s.endsWith("lantern") && !s.startsWith("sea") || s.endsWith("candle") || s.equals("end_rod") || s.endsWith("froglight")) return Thing.LIGHT;
        return switch (s) {
            case "barrel" -> Thing.BARREL;
            case "hopper" -> Thing.HOPPER;
            case "dispenser", "dropper" -> Thing.DISPENSER;
            case "crafter" -> Thing.CRAFTER;
            case "beacon" -> Thing.BEACON;
            case "respawn_anchor" -> Thing.ANCHOR;
            case "conduit" -> Thing.CONDUIT;
            case "lodestone" -> Thing.LODESTONE;
            case "enchanting_table" -> Thing.ENCHANT;
            case "brewing_stand" -> Thing.BREW;
            case "furnace", "blast_furnace", "smoker" -> Thing.FURNACE;
            case "crafting_table" -> Thing.TABLE;
            case "piston", "sticky_piston", "observer", "comparator", "repeater", "slime_block", "honey_block", "redstone_block", "redstone_lamp", "note_block", "daylight_detector", "target" -> Thing.REDSTONE;
            case "powered_rail", "detector_rail", "activator_rail" -> Thing.RAIL;
            case "farmland" -> Thing.FARM;
            default -> s.contains("_sign") || s.endsWith("sign") ? null : Thing.BUILT;
        };
    }
}
