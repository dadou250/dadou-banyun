package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把天然的扣掉，剩下的才是人放的。
 *
 * 别的插件是看到村庄就把分打个折。这里反过来：先认出是哪种天然建筑，再照图鉴把它本来就该有的一样一样减掉，
 * 多出来的一个都不放过。所以藏在村庄里的基地照样找得到，普通村庄也不会乱报。
 */
public final class Lands {
    /** 记着最近多少个区块。记号后来才认出来的话，要回头重新算。认出来的建筑和交过的结果很小，多记一些。 */
    private static final int KEEP = 6000, LONG = 60_000;

    /** 只有新地形里才有的建筑，和只有老地形里才有的。 */
    private static final int YOUNG = bit(Land.VILLAGE) | bit(Land.BASTION) | bit(Land.RUINED) | bit(Land.SHIPWRECK) | bit(Land.OCEAN_RUIN) | bit(Land.OUTPOST) | bit(Land.TRAIL) | bit(Land.CAMP),
        ELDER = bit(Land.OLD_VILLAGE);

    /** 刚生成的地里，这几样只会是天然建筑多出来的零头。 */
    private static final Set<Thing> SCRAPS = EnumSet.of(Thing.BUILT, Thing.LIGHT, Thing.FARM, Thing.TURNED, Thing.LEAVES);
    /** 这几样天然建筑里也有，零星一两个说明不了什么，要成堆才算。 */
    private static final Set<Thing> COMMON = EnumSet.of(Thing.CHEST, Thing.DOUBLE, Thing.TRAPPED, Thing.BARREL, Thing.HOPPER, Thing.DISPENSER, Thing.BREW, Thing.FURNACE, Thing.TABLE, Thing.REDSTONE, Thing.RAIL);

    private final Atlas atlas;
    private final int obsidian;
    /** 连的是什么服务器。 */
    public Place place = Place.TB;
    private String dim = "";
    private final Map<Long, Raw> raws = recent(KEEP);
    /** 哪个区块里认出了哪几种建筑，一种一位。 */
    private final Map<Long, Integer> signs = recent(LONG);
    /** 上次算出来的结果。没变就不用再交一遍。 */
    private final Map<Long, Map<Thing, Integer>> told = recent(LONG);
    /** 以前交过东西、设置改了以后要重新交一遍的。 */
    private final Set<Long> stale = new HashSet<>();

    public Lands(Atlas atlas) {
        this.atlas = atlas;
        this.obsidian = atlas.id("obsidian");
    }

    /** 只记最近用过的这么多个，挂机飞一整夜也不会越占越多。 */
    private static <T> Map<Long, T> recent(int most) {
        return new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, T> e) {
                return size() > most;
            }
        };
    }

    static long at(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    private void enter(String d) {
        if (d.equals(dim)) return;
        dim = d;
        raws.clear();
        signs.clear();
        told.clear();
        stale.clear();
    }

    /** 换了服务器：同样的坐标已经是另一个地方了。 */
    void forget() {
        dim = "";
        enter("?");
    }

    /** 设置改了：以前交过的都要重新交一遍，哪怕现在是空的。 */
    public void again() {
        stale.addAll(told.keySet());
        told.clear();
    }

    /** 这个区块里值得画出来的位置，只要还算数的那几样。 */
    List<Raw.Spot> spots(int cx, int cz, Set<Thing> only) {
        Raw r = raws.get(at(cx, cz));
        return r == null ? List.of() : r.spots.stream().filter(s -> only.contains(s.what())).toList();
    }

    /** 数好了一个区块。返回要交给本子的线索，可能连带着旁边几个区块的。 */
    public List<Clue> put(Raw r) {
        enter(r.dim);
        long k = at(r.cx, r.cz);
        raws.put(k, r);
        List<Clue> out = new ArrayList<>();
        if (!sign(r.cx, r.cz, strong(r) | small(r, zones(r.cx, r.cz) & can(r)), out)) look(r, out);
        return out;
    }

    /** 这块地上可能有哪些建筑。海底神殿、要塞、矿井这些新老地形都有；试炼密室、远古城市在 0 格以下，老区块补下半截的时候也会有。 */
    private int can(Raw r) {
        // 2b2t 是从 1.12 一步换到 1.19 的，所以老地形里一定没有新建筑；别的服务器中间可能还停过几版，两种都留着
        return ~((!place.tb() ? 0 : r.age.old() ? YOUNG : r.age.late() ? ELDER : 0) | (place.modern() ? 0 : bit(Land.CAMP)));
    }

    /** 这个区块里自己认得出来的，要生物群系也对得上才算。从旁边伸过来的不看这个，村庄会伸到森林里去。 */
    private int home(Raw r) {
        return can(r) & r.homes;
    }

    /** 这块地是什么时候生成的。 */
    public Age age(String d, int cx, int cz) {
        Raw r = d.equals(dim) ? raws.get(at(cx, cz)) : null;
        if (r == null) return Age.UNKNOWN;
        // 2b2t 上有试炼密室的新地形，一定是换到 1.21.4 以后生成的
        return place.tb() && r.age.late() && (signs.getOrDefault(at(cx, cz), 0) & bit(Land.TRIAL)) != 0 ? Age.FIFTH : r.age;
    }

    /** 记下新认出来的建筑，旁边受影响的区块重新算一遍。 */
    private boolean sign(int cx, int cz, int mask, List<Clue> out) {
        int old = signs.getOrDefault(at(cx, cz), 0), add = mask & ~old;
        if (add == 0) return false;
        signs.put(at(cx, cz), old | mask);
        int far = 0;
        for (Land l : Land.ALL) if ((add & 1 << l.ordinal()) != 0) far = Math.max(far, l.reach);
        for (int x = cx - far; x <= cx + far; x++) for (int z = cz - far; z <= cz + far; z++) {
            Raw r = raws.get(at(x, z));
            if (r != null) look(r, out);
        }
        return true;
    }

    /** 这个区块在哪几种天然建筑里。 */
    int zones(int cx, int cz) {
        int m = 0;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            Integer s = signs.get(at(cx + dx, cz + dz));
            if (s == null) continue;
            int d = Math.max(Math.abs(dx), Math.abs(dz));
            for (Land l : Land.ALL) if ((s & 1 << l.ordinal()) != 0 && d <= l.reach) m |= 1 << l.ordinal();
        }
        return m;
    }

    /** 这个区块在不在某种天然建筑里。 */
    public boolean in(String d, int cx, int cz, Land l) {
        if (!d.equals(dim)) return false;
        Raw r = raws.get(at(cx, cz));
        return (zones(cx, cz) & (r == null ? -1 : can(r)) & bit(l)) != 0;
    }

    /** 这里是什么天然建筑，给人看的。不是就返回空的。 */
    public String name(String d, int cx, int cz) {
        if (!d.equals(dim)) return "";
        Raw r = raws.get(at(cx, cz));
        int m = signs.getOrDefault(at(cx, cz), 0) & (r == null ? -1 : can(r));
        for (Land l : Land.ALL) if ((m & 1 << l.ordinal()) != 0) return l.label;
        return "";
    }

    private void look(Raw r, List<Clue> out) {
        long k = at(r.cx, r.cz);
        int zones = zones(r.cx, r.cz) & can(r);
        zones |= small(r, zones);
        zones |= fringe(r, zones);
        Map<Thing, Integer> has = left(r, zones);
        if (!stale.remove(k) && has.equals(told.getOrDefault(k, Map.of()))) return;
        told.put(k, has);
        out.add(clue(r, has, zones));
    }

    /** 扣掉天然的，还剩什么。 */
    private Map<Thing, Integer> left(Raw r, int zones) {
        Map<Thing, Integer> has = new EnumMap<>(Thing.class);
        for (var e : r.odd.entrySet()) {
            Thing t = atlas.kind(e.getKey());
            if (t == null) continue;
            int n = e.getValue() - allow(zones, e.getKey(), t == Thing.BUILT) - (e.getKey() == obsidian ? r.road : 0);
            if (n > 0) has.merge(t, n, Integer::sum);
        }
        if (r.road > 0) has.put(Thing.ROAD, r.road);
        int turned = 0;
        for (var e : r.turned.entrySet()) turned += Math.max(0, e.getValue() - allow(zones, atlas.tilted(e.getKey()), true));
        if (turned > 0) has.put(Thing.TURNED, turned);
        int leaves = r.leaves - allow(zones, atlas.id("=leaves"), true);
        if (leaves > 0) has.put(Thing.LEAVES, leaves);
        // 零零碎碎的几块不值得记：末影人会搬方块，路过的人也会随手垫一块
        if (has.getOrDefault(Thing.BUILT, 0) < 5) has.remove(Thing.BUILT);
        if (has.getOrDefault(Thing.LEAVES, 0) < 4) has.remove(Thing.LEAVES);
        if (has.getOrDefault(Thing.FARM, 0) < 5) has.remove(Thing.FARM);
        // 刚生成的地，在你之前没有人来过。多出来的几块砖、几盏灯、一个箱子，只能是天然建筑里没量到的。
        // 末影箱、潜影盒、成堆的箱子还是留着：说不定有人这会儿就在这里
        if (r.fresh) {
            has.keySet().removeAll(SCRAPS);
            double worth = 0;
            for (var e : has.entrySet()) worth += COMMON.contains(e.getKey()) ? e.getKey().worth(e.getValue()) : 100;
            if (worth < Site.Level.HINT.from) has.clear();
        }
        return has;
    }

    /** 一个区块为什么这么算：认成了什么建筑，扣完以后每种方块还剩几个。查误报用。 */
    public String why(int cx, int cz) {
        Raw r = raws.get(at(cx, cz));
        if (r == null) return "没看过";
        int zones = zones(cx, cz) & can(r);
        zones |= small(r, zones);
        zones |= fringe(r, zones);
        StringBuilder b = new StringBuilder(r.age.label(true)).append(r.fresh ? " 刚生成 " : " ");
        for (Land l : Land.ALL) if ((zones & bit(l)) != 0) b.append(l.label).append(' ');
        b.append('|');
        for (var e : r.odd.entrySet()) {
            Thing t = atlas.kind(e.getKey());
            int n = t == null ? 0 : e.getValue() - allow(zones, e.getKey(), t == Thing.BUILT);
            if (n > 0) b.append(' ').append(atlas.name(e.getKey())).append(' ').append(n).append('/').append(e.getValue());
        }
        r.turned.forEach((i, n) -> b.append(" 横的").append(atlas.name(i)).append(' ').append(n));
        return b.append(r.leaves > 0 ? " 树叶" + r.leaves : "").toString();
    }

    private int allow(int zones, int id, boolean loose) {
        int n = 0;
        for (int m = zones; m != 0; m &= m - 1) n = Math.max(n, atlas.natural(Land.ALL[Integer.numberOfTrailingZeros(m)], id));
        // 量到的最多几个，真的世界里可能还会多一点。箱子这种要紧的只多让一个
        return n == 0 ? 0 : loose ? n * 2 + 8 : n + 1;
    }

    private Clue clue(Raw r, Map<Thing, Integer> has, int zones) {
        double w = 0, x = 0, y = 0, z = 0;
        for (Raw.Spot s : r.spots) {
            if (!has.containsKey(s.what())) continue;
            double v = s.what().each;
            w += v;
            x += s.x() * v;
            y += s.y() * v;
            z += s.z() * v;
        }
        Clue c = w > 0 ? new Clue(Clue.chunk(r.cx, r.cz), (int) Math.round(x / w), (int) Math.round(y / w), (int) Math.round(z / w), r.at)
            : new Clue(Clue.chunk(r.cx, r.cz), r.cx * 16 + 8, r.middle(), r.cz * 16 + 8, r.at);
        c.has.putAll(has);
        if (!has.isEmpty() && zones != 0) {
            Land l = Land.ALL[Integer.numberOfTrailingZeros(zones)];
            c.text = "这里有天然的" + l.label + "，它本来就有的已经扣掉了";
        }
        if (has.containsKey(Thing.ROAD)) c.text += (c.text.isEmpty() ? "" : "。") + "一条黑曜石铺的路，" + Road.WAY[r.way] + "，顺着走也许能走到谁的家";
        return c;
    }

    // ------------------------------------------------------------------ 认建筑

    private static int n(Atlas a, Raw r, String... names) {
        int n = 0;
        for (String s : names) n += r.odd.getOrDefault(a.id(s), 0);
        return n;
    }

    /** 有很明显的记号，一看就知道的那几种。 */
    int strong(Raw r) {
        int m = 0;
        Atlas a = atlas;
        // 废弃传送门十有八九带着哭泣的黑曜石；没有的话，外面会有一片下界岩
        if (n(a, r, "crying_obsidian") > 0 || r.dim.equals(Gate.WORLD) && n(a, r, "obsidian") > 0 && n(a, r, "netherrack", "magma_block") >= 4
            || r.dim.equals(Gate.NETHER) && n(a, r, "obsidian") > 0 && n(a, r, "polished_blackstone_brick_stairs", "polished_blackstone_brick_slab", "blackstone_slab", "polished_blackstone_bricks") >= 2) m |= bit(Land.RUINED);
        switch (r.dim) {
            case Gate.WORLD -> {
                int path = town(r) >= 2 || n(a, r, "hay_block") > 0 ? n(a, r, "dirt_path") : 0;
                if (n(a, r, "bell") > 0 || path >= 6
                    // 沙漠里的村庄路是平滑砂岩铺的，没有土径。房子的门和按钮都是丛林木的
                    || n(a, r, "smooth_sandstone") >= 20 && n(a, r, "jungle_door", "jungle_trapdoor", "jungle_button") > 0) m |= bit(Land.VILLAGE);
                // 老版本的村庄没有钟，也不一定有土径，但是路灯都是一根栅栏顶着黑羊毛，四面插火把
                if (path >= 12 || n(a, r, "black_wool") > 0 && n(a, r, "oak_fence", "acacia_fence", "spruce_fence") >= 3 && n(a, r, "torch", "wall_torch") >= 2) m |= ELDER;
                int brick = n(a, r, "stone_bricks"), moss = n(a, r, "mossy_stone_bricks"), crack = n(a, r, "cracked_stone_bricks");
                if (n(a, r, "end_portal_frame") > 0 || brick + moss + crack >= 30 && (n(a, r, "infested_stone_bricks", "infested_mossy_stone_bricks", "infested_cracked_stone_bricks", "infested_chiseled_stone_bricks") >= 3 || moss >= 12 && crack >= 8))
                    m |= bit(Land.STRONGHOLD);
                int plank = n(a, r, "oak_planks", "dark_oak_planks"), web = n(a, r, "cobweb"), rail = n(a, r, "rail");
                // 矿井边上只伸进来一小截的，东西很少，但是在地底下又有木板又有栅栏，还带着铁轨、蜘蛛网
                if (web >= 3 && (plank >= 4 || rail >= 3) || rail >= 4 && plank >= 6 || web >= 12 || web + rail >= 2 && plank + n(a, r, "oak_fence", "dark_oak_fence") >= 5 && r.middle() < 50) m |= bit(Land.MINESHAFT);
                if (n(a, r, "prismarine", "prismarine_bricks") >= 30) m |= bit(Land.MONUMENT);
                if (n(a, r, "dark_oak_planks") >= 60 && n(a, r, "birch_planks") >= 30 && n(a, r, "cobblestone_stairs", "cobblestone_wall") >= 8) m |= bit(Land.MANSION);
                if (n(a, r, "trial_spawner", "vault") > 0 || n(a, r, "tuff_bricks") >= 60 && r.middle() < 16 || n(a, r, "tuff_bricks") >= 40 && n(a, r, "waxed_copper_block", "waxed_oxidized_copper", "chiseled_tuff_bricks") >= 8) m |= bit(Land.TRIAL);
                if (n(a, r, "reinforced_deepslate") > 0 || r.middle() < -30 && n(a, r, "polished_deepslate", "cobbled_deepslate", "deepslate_tiles", "deepslate_bricks") >= 20 || n(a, r, "cracked_deepslate_tiles", "cracked_deepslate_bricks") >= 8 && n(a, r, "deepslate_tiles", "deepslate_bricks") >= 15) m |= bit(Land.ANCIENT);
            }
            case Gate.NETHER -> {
                if (n(a, r, "nether_bricks") >= 40) m |= bit(Land.FORTRESS);
                if (n(a, r, "gilded_blackstone") > 0 || n(a, r, "polished_blackstone_bricks") >= 30 && n(a, r, "cracked_polished_blackstone_bricks") >= 8) m |= bit(Land.BASTION);
            }
            case Gate.END -> {
                if (n(a, r, "purpur_block", "purpur_stairs", "purpur_pillar") >= 10) m |= bit(Land.END_CITY);
            }
            default -> {
            }
        }
        return m & home(r);
    }

    /** 村里才常见的东西有几种：门、台阶、篱笆、玻璃、田。光有一条土径不是村庄，自己家门口也会铺。 */
    private int town(Raw r) {
        int m = 0;
        for (int i : r.odd.keySet()) {
            String s = atlas.name(i);
            m |= s.endsWith("_door") ? 1 : s.endsWith("_stairs") ? 2 : s.endsWith("_wall") ? 4 : s.endsWith("_fence") ? 8 : s.endsWith("_slab") ? 16 : s.endsWith("_planks") ? 32 : s.endsWith("glass_pane") ? 64
                : s.equals("farmland") ? 128 : s.equals("hay_block") ? 256 : s.startsWith("stripped_") ? 512 : s.equals("wheat") || s.equals("carrots") || s.equals("potatoes") || s.equals("beetroots") || s.endsWith("_stem") ? 1024 : 0;
        }
        return Integer.bitCount(m);
    }

    private static int bit(Land l) {
        return 1 << l.ordinal();
    }

    /**
     * 小建筑没有特别明显的记号，要这个区块里剩下的东西几乎都说得通才算。
     * 两座挨在一起也常有（沉船边上一座海底废墟），所以最多可以由两座合起来解释。
     */
    private int small(Raw r, int zones) {
        int all = 0;
        for (var e : r.odd.entrySet()) all += e.getValue() * weight(e.getKey());
        int rest = rest(r, zones), can = home(r);
        if (all == 0 || rest <= all * 0.02) return 0;
        int got = 0;
        Land first = null;
        for (int i = 0; i < 2; i++) {
            Land best = null;
            int least = rest;
            for (Land l : Land.ALL) {
                if (!l.small() || ((zones | got) & bit(l)) != 0 || (can & bit(l)) == 0 || first != null && !Land.pair(first, l) || !mark(r, l)) continue;
                int left = rest(r, zones | got | bit(l));
                if (left < least) {
                    least = left;
                    best = l;
                }
            }
            if (best == null) return 0;
            got |= bit(best);
            first = best;
            rest = least;
            if (rest <= all * 0.08) return got;
        }
        return 0;
    }

    /**
     * 要塞、堡垒遗迹伸到这个区块里的一个角：主体在还没加载、或者飞过去了也没看到的地方，所以认不出来。
     * 剩下的东西一样不差全说得通，才算它的。只管这一个区块，不往旁边带。
     */
    private int fringe(Raw r, int zones) {
        if (!r.dim.equals(Gate.NETHER) || rest(r, zones) <= 0) return 0;
        int can = can(r);
        if ((can & bit(Land.FORTRESS)) != 0 && n(atlas, r, "nether_bricks", "nether_brick_fence", "nether_brick_stairs") > 0 && fits(r, zones | bit(Land.FORTRESS))) return bit(Land.FORTRESS);
        if ((can & bit(Land.BASTION)) != 0 && n(atlas, r, "polished_blackstone_bricks", "cracked_polished_blackstone_bricks", "polished_blackstone_brick_stairs", "blackstone_slab", "blackstone_stairs", "blackstone_wall") > 0 && fits(r, zones | bit(Land.BASTION))) return bit(Land.BASTION);
        return 0;
    }

    /** 扣完以后一样都不剩。 */
    private boolean fits(Raw r, int zones) {
        for (var e : r.odd.entrySet()) {
            Thing t = atlas.kind(e.getKey());
            if (t != null && e.getValue() > allow(zones, e.getKey(), t == Thing.BUILT)) return false;
        }
        return true;
    }

    /** 这些建筑说不通的还剩多少。 */
    private int rest(Raw r, int zones) {
        int n = 0;
        for (var e : r.odd.entrySet()) n += Math.max(0, e.getValue() - allow(zones, e.getKey(), true)) * weight(e.getKey());
        return n;
    }

    /** 一个箱子、一个刷怪笼说不通，比几十块木板说不通要紧得多。 */
    private int weight(int id) {
        Thing t = atlas.kind(id);
        return t == null ? 0 : t == Thing.BUILT && !atlas.name(id).equals("spawner") || t == Thing.LIGHT || t == Thing.FARM || t == Thing.RAIL ? 1 : 30;
    }

    private boolean mark(Raw r, Land l) {
        if (l == Land.RUINED ? r.dim.equals(Gate.END) : !r.dim.equals(Gate.WORLD)) return false;
        Atlas a = atlas;
        return switch (l) {
            case DESERT -> n(a, r, "chiseled_sandstone", "cut_sandstone") >= 4;
            case JUNGLE -> n(a, r, "tripwire_hook") > 0 || n(a, r, "cobblestone_stairs") >= 5;
            case IGLOO -> n(a, r, "white_carpet", "light_gray_carpet") > 0 || n(a, r, "stone_bricks", "infested_stone_bricks", "mossy_stone_bricks", "infested_mossy_stone_bricks") >= 4;
            case HUT -> n(a, r, "cauldron", "potted_red_mushroom") > 0 || n(a, r, "spruce_planks", "spruce_stairs") >= 4;
            // 光有黑曜石不算：那是别人自己搭的门。天然的旁边总有下界岩、哭泣的黑曜石或者一段破石头台阶
            case RUINED -> n(a, r, "crying_obsidian", "netherrack", "magma_block", "blackstone_slab", "stone_brick_stairs", "stone_brick_slab", "mossy_stone_brick_slab", "polished_blackstone_brick_stairs", "polished_blackstone_brick_slab") > 0;
            case SHIPWRECK -> r.odd.keySet().stream().anyMatch(i -> a.name(i).endsWith("_planks") || a.name(i).endsWith("_stairs") || a.name(i).endsWith("_trapdoor") || a.name(i).endsWith("_fence"));
            case OCEAN_RUIN -> n(a, r, "suspicious_gravel", "suspicious_sand", "mossy_stone_bricks", "stone_bricks", "cracked_stone_bricks", "cut_sandstone", "chiseled_sandstone", "polished_granite", "polished_diorite") > 0;
            case OUTPOST -> n(a, r, "white_wall_banner", "carved_pumpkin", "dark_oak_planks", "dark_oak_fence", "dark_oak_slab", "dark_oak_stairs", "birch_planks") > 0;
            case TRAIL -> n(a, r, "suspicious_gravel", "mud_bricks", "packed_mud", "mud_brick_stairs", "bricks") > 0 || r.odd.keySet().stream().anyMatch(i -> a.name(i).endsWith("terracotta"));
            case CAMP -> n(a, r, "straw_bed", "white_wool_stairs", "campfire", "oxidized_copper_chest", "barrel", "dirt_path") > 0;
            case DUNGEON -> n(a, r, "spawner") > 0;
            default -> false;
        };
    }
}
