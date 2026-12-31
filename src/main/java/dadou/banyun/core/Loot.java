package dadou.banyun.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 战利品：一个潜影盒里装的是什么、算哪一类、值不值钱。只认东西的名字，不碰游戏，可以单独测。
 *
 * 用在三个地方：清点（先看看每个箱子里都是什么）、先搬值钱的、按种类放箱子，还有搬完以后的那张清单。
 */
public final class Loot {
    /**
     * 盒子里的一样东西。
     *
     * @param id    名字，比如 totem_of_undying，不带 minecraft:
     * @param block 是方块，不是物品
     */
    public record Stack(String id, int count, boolean block) {
    }

    /** 一个潜影盒算哪一类。排在前面的更值钱，先搬。 */
    public enum Kind {
        ILLEGAL("不该有的东西", 'i'), TOTEM("图腾", 't'), GAPPLE("附魔金苹果", 'g'), ELYTRA("鞘翅", 'e'), NETHERITE("下界合金", 'n'), GEAR("装备", 'a'), PVP("PvP 物资", 'p'), ROCKET("烟花", 'r'),
        BOOK("附魔书", 'b'), POTION("药水", 'o'), RARE("稀有的东西", 'x'), FOOD("食物", 'f'), REDSTONE("红石", 's'), BLOCK("方块材料", 'k'), MISC("别的东西", 'm'), MIXED("混装", 'z'), EMPTY("空盒", 'y');

        public final String label;
        /** 两个号之间传的时候用的一个字母。 */
        public final char code;

        Kind(String label, char code) {
            this.label = label;
            this.code = code;
        }

        /** 值多少：越大越该先搬。空盒是 0。 */
        public int worth() {
            return values().length - 1 - ordinal();
        }

        public static Kind of(char code) {
            for (Kind k : values()) if (k.code == code) return k;
            return null;
        }
    }

    private static final Set<String> ILLEGAL = Set.of("bedrock", "barrier", "command_block", "chain_command_block", "repeating_command_block", "command_block_minecart", "structure_block", "structure_void", "jigsaw",
        "end_portal_frame", "spawner", "trial_spawner", "vault", "light", "debug_stick", "knowledge_book", "reinforced_deepslate", "budding_amethyst", "petrified_oak_slab", "farmland", "dirt_path", "infested_stone",
        "end_portal", "nether_portal", "end_gateway", "test_block", "test_instance_block");
    private static final Set<String> NETHERITE = Set.of("netherite_ingot", "netherite_scrap", "netherite_block", "ancient_debris", "netherite_upgrade_smithing_template");
    private static final Set<String> GEAR = Set.of("bow", "crossbow", "trident", "mace", "shield", "turtle_helmet", "wolf_armor", "spear");
    private static final String[] GEAR_ENDS = {"_helmet", "_chestplate", "_leggings", "_boots", "_sword", "_pickaxe", "_axe", "_shovel", "_hoe", "_spear", "_horse_armor"};
    private static final Set<String> PVP = Set.of("end_crystal", "obsidian", "crying_obsidian", "experience_bottle", "respawn_anchor", "glowstone", "ender_pearl", "chorus_fruit", "golden_apple", "ender_chest",
        "wind_charge", "cobweb", "tnt_minecart", "arrow", "spectral_arrow", "tipped_arrow");
    private static final Set<String> POTION = Set.of("potion", "splash_potion", "lingering_potion", "ominous_bottle");
    private static final Set<String> RARE = Set.of("beacon", "dragon_egg", "dragon_head", "nether_star", "shulker_shell", "sponge", "wet_sponge", "heart_of_the_sea", "conduit", "diamond", "diamond_block", "emerald",
        "emerald_block", "name_tag", "turtle_scute", "armadillo_scute", "sniffer_egg", "echo_shard", "recovery_compass", "heavy_core", "trial_key", "ominous_trial_key", "wither_skeleton_skull", "skeleton_skull", "zombie_head",
        "creeper_head", "piglin_head", "player_head", "enchanting_table", "anvil", "gold_block", "lapis_block", "amethyst_shard", "nautilus_shell", "breeze_rod", "dragon_breath", "ghast_tear");
    private static final Set<String> FOOD = Set.of("golden_carrot", "bread", "cooked_beef", "cooked_porkchop", "cooked_chicken", "cooked_mutton", "cooked_rabbit", "cooked_cod", "cooked_salmon", "baked_potato", "pumpkin_pie",
        "melon_slice", "sweet_berries", "glow_berries", "apple", "carrot", "potato", "beef", "porkchop", "chicken", "mutton", "rabbit", "cod", "salmon", "dried_kelp", "cookie", "cake", "honey_bottle", "suspicious_stew",
        "beetroot", "beetroot_soup", "mushroom_stew", "rabbit_stew", "tropical_fish", "pufferfish", "rotten_flesh", "spider_eye", "poisonous_potato", "milk_bucket", "wheat", "hay_block", "melon", "pumpkin", "egg", "sugar");
    private static final Set<String> REDSTONE = Set.of("redstone", "redstone_block", "repeater", "comparator", "piston", "sticky_piston", "observer", "hopper", "dropper", "dispenser", "redstone_torch", "redstone_lamp", "lever",
        "tripwire_hook", "daylight_detector", "target", "slime_block", "honey_block", "note_block", "rail", "powered_rail", "detector_rail", "activator_rail", "tnt", "sculk_sensor", "calibrated_sculk_sensor", "crafter",
        "copper_bulb", "minecart", "hopper_minecart", "chest_minecart", "trapped_chest", "lightning_rod", "redstone_ore");
    private static final String[] REDSTONE_ENDS = {"_button", "_pressure_plate", "_copper_bulb"};

    private Loot() {
    }

    /** 一样东西算哪一类。 */
    public static Kind of(String raw, boolean block) {
        String id = raw == null ? "" : raw.startsWith("minecraft:") ? raw.substring(10) : raw;
        if (id.isEmpty() || id.equals("air")) return Kind.EMPTY;
        if (ILLEGAL.contains(id) || id.endsWith("_spawn_egg")) return Kind.ILLEGAL;
        if (id.equals("totem_of_undying")) return Kind.TOTEM;
        if (id.equals("enchanted_golden_apple")) return Kind.GAPPLE;
        if (id.equals("elytra")) return Kind.ELYTRA;
        if (NETHERITE.contains(id)) return Kind.NETHERITE;
        if (GEAR.contains(id)) return Kind.GEAR;
        for (String e : GEAR_ENDS) if (id.endsWith(e)) return Kind.GEAR;
        if (PVP.contains(id) || id.endsWith("_bed")) return Kind.PVP;
        if (id.equals("firework_rocket")) return Kind.ROCKET;
        if (id.equals("enchanted_book")) return Kind.BOOK;
        if (POTION.contains(id)) return Kind.POTION;
        if (RARE.contains(id) || id.startsWith("music_disc_") || id.endsWith("_smithing_template") || id.endsWith("_banner_pattern") || id.endsWith("_pottery_sherd")) return Kind.RARE;
        if (FOOD.contains(id)) return Kind.FOOD;
        if (REDSTONE.contains(id)) return Kind.REDSTONE;
        for (String e : REDSTONE_ENDS) if (id.endsWith(e)) return Kind.REDSTONE;
        return block ? Kind.BLOCK : Kind.MISC;
    }

    /** 一个潜影盒算哪一类：里面的东西（按格子数）过半是哪一类，就算哪一类；哪一类都没过半就是混装；什么都没有是空盒。 */
    public static Kind box(List<Stack> inside) {
        if (inside == null || inside.isEmpty()) return Kind.EMPTY;
        int[] n = new int[Kind.values().length];
        int all = 0;
        for (Stack s : inside) {
            Kind k = of(s.id, s.block);
            if (k == Kind.EMPTY || s.count <= 0) continue;
            n[k.ordinal()]++;
            all++;
        }
        if (all == 0) return Kind.EMPTY;
        for (Kind k : Kind.values()) if (n[k.ordinal()] * 2 > all) return k;
        return Kind.MIXED;
    }

    /** 一批潜影盒：每一类几盒，每样东西一共多少个。 */
    public static final class Tally {
        private final int[] boxes = new int[Kind.values().length];
        private final Map<String, Long> items = new LinkedHashMap<>();
        private int all;

        public void add(List<Stack> inside) {
            boxes[box(inside).ordinal()]++;
            all++;
            if (inside != null) for (Stack s : inside) if (s.count > 0 && !s.id.isEmpty()) items.merge(s.id.startsWith("minecraft:") ? s.id.substring(10) : s.id, (long) s.count, Long::sum);
        }

        public void add(Tally o) {
            for (int i = 0; i < boxes.length; i++) boxes[i] += o.boxes[i];
            all += o.all;
            o.items.forEach((k, v) -> items.merge(k, v, Long::sum));
        }

        public int boxes() {
            return all;
        }

        public int boxes(Kind k) {
            return boxes[k.ordinal()];
        }

        /** 这一批值多少：每盒按它那一类的分数加起来。 */
        public int worth() {
            int w = 0;
            for (Kind k : Kind.values()) w += boxes[k.ordinal()] * k.worth();
            return w;
        }

        /**
         * 平均每盒值多少。排箱子先后用的是这个，不是加起来的总数：
         * 一趟能带的盒数是死的，所以要先去「每一盒都值钱」的箱子。按总数排的话，54 盒圆石会排到 10 盒图腾前面。
         */
        public double rate() {
            return all == 0 ? 0 : worth() / (double) all;
        }

        /** 最多的几样东西，多的在前：{名字, 个数}。 */
        public List<Map.Entry<String, Long>> top(int n) {
            List<Map.Entry<String, Long>> l = new ArrayList<>(items.entrySet());
            l.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()));
            return l.subList(0, Math.min(n, l.size()));
        }

        /** 一句话：图腾 12 盒、鞘翅 3 盒……只说有的，值钱的在前。 */
        public String say() {
            StringBuilder b = new StringBuilder();
            for (Kind k : Kind.values()) if (boxes[k.ordinal()] > 0) b.append(b.isEmpty() ? "" : "、").append(k.label).append(' ').append(boxes[k.ordinal()]).append(" 盒");
            return b.toString();
        }

        /** 存进文件、两个号之间传的时候用：每一类几盒，用空格隔开。 */
        public int[] counts() {
            return boxes.clone();
        }
    }
}
