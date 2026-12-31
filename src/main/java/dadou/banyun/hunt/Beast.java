package dadou.banyun.hunt;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 哪些活物不该出现在这个世界里，哪些东西怪自己不会有。按名字认，不碰游戏。 */
public final class Beast {
    /** 每个世界里天然会有的。 */
    private static final Map<String, Set<String>> HOME = Map.of(
        Gate.NETHER, Set.of("ghast", "happy_ghast", "ghastling", "blaze", "magma_cube", "wither_skeleton", "skeleton", "zombified_piglin", "piglin", "piglin_brute", "hoglin", "strider", "enderman", "chicken"),
        Gate.END, Set.of("enderman", "endermite", "shulker", "ender_dragon", "phantom"));
    /** 只在另外两个世界里有的。 */
    private static final Set<String> AWAY = Set.of("ghast", "blaze", "magma_cube", "wither_skeleton", "piglin", "piglin_brute", "hoglin", "zoglin", "strider", "zombified_piglin", "shulker");
    /** 养来吃、养来用的。一大群挤在一起多半是圈养。 */
    private static final Set<String> FARM = Set.of("cow", "pig", "sheep", "chicken", "rabbit", "mooshroom", "bee", "turtle", "llama", "goat", "horse", "donkey", "mule", "camel", "axolotl", "frog", "cat", "wolf", "parrot", "iron_golem", "snow_golem", "allay", "fox", "armadillo", "sniffer");

    private static final Map<String, String> NAMES = Map.ofEntries(Map.entry("cow", "牛"), Map.entry("pig", "猪"), Map.entry("sheep", "羊"), Map.entry("chicken", "鸡"), Map.entry("rabbit", "兔子"), Map.entry("mooshroom", "哞菇"),
        Map.entry("bee", "蜜蜂"), Map.entry("turtle", "海龟"), Map.entry("llama", "羊驼"), Map.entry("trader_llama", "行商羊驼"), Map.entry("goat", "山羊"), Map.entry("horse", "马"), Map.entry("donkey", "驴"), Map.entry("mule", "骡子"),
        Map.entry("camel", "骆驼"), Map.entry("axolotl", "美西螈"), Map.entry("frog", "青蛙"), Map.entry("cat", "猫"), Map.entry("ocelot", "豹猫"), Map.entry("wolf", "狼"), Map.entry("parrot", "鹦鹉"), Map.entry("iron_golem", "铁傀儡"), Map.entry("snow_golem", "雪傀儡"),
        Map.entry("allay", "悦灵"), Map.entry("fox", "狐狸"), Map.entry("armadillo", "犰狳"), Map.entry("sniffer", "嗅探兽"), Map.entry("villager", "村民"), Map.entry("zombie_villager", "僵尸村民"), Map.entry("wandering_trader", "流浪商人"), Map.entry("zombie", "僵尸"),
        Map.entry("husk", "尸壳"), Map.entry("drowned", "溺尸"), Map.entry("skeleton", "骷髅"), Map.entry("stray", "流浪者"), Map.entry("bogged", "沼骸"), Map.entry("wither_skeleton", "凋灵骷髅"), Map.entry("zombified_piglin", "僵尸猪灵"), Map.entry("piglin", "猪灵"),
        Map.entry("piglin_brute", "猪灵蛮兵"), Map.entry("hoglin", "疣猪兽"), Map.entry("zoglin", "僵尸疣猪兽"), Map.entry("strider", "炽足兽"), Map.entry("ghast", "恶魂"), Map.entry("happy_ghast", "快乐恶魂"), Map.entry("blaze", "烈焰人"), Map.entry("magma_cube", "岩浆怪"),
        Map.entry("shulker", "潜影贝"), Map.entry("enderman", "末影人"), Map.entry("creeper", "苦力怕"), Map.entry("spider", "蜘蛛"), Map.entry("cave_spider", "洞穴蜘蛛"), Map.entry("witch", "女巫"), Map.entry("slime", "史莱姆"), Map.entry("squid", "鱿鱼"),
        Map.entry("glow_squid", "发光鱿鱼"), Map.entry("bat", "蝙蝠"), Map.entry("dolphin", "海豚"), Map.entry("panda", "熊猫"), Map.entry("polar_bear", "北极熊"), Map.entry("skeleton_horse", "骷髅马"), Map.entry("zombie_horse", "僵尸马"), Map.entry("wither", "凋灵"),
        Map.entry("warden", "监守者"), Map.entry("guardian", "守卫者"), Map.entry("elder_guardian", "远古守卫者"), Map.entry("pillager", "掠夺者"), Map.entry("vindicator", "卫道士"), Map.entry("evoker", "唤魔者"), Map.entry("vex", "恼鬼"), Map.entry("ravager", "劫掠兽"),
        Map.entry("phantom", "幻翼"), Map.entry("silverfish", "蠹虫"), Map.entry("endermite", "末影螨"), Map.entry("cod", "鳕鱼"), Map.entry("salmon", "鲑鱼"), Map.entry("tropical_fish", "热带鱼"), Map.entry("pufferfish", "河豚"), Map.entry("tadpole", "蝌蚪"));

    private Beast() {
    }

    /** 中文名。没有收进来的就用游戏里的名字。 */
    public static String title(String type, String game) {
        return NAMES.getOrDefault(type, game);
    }

    /** 不该在这个世界里。 */
    public static boolean stray(String dim, String type) {
        Set<String> home = HOME.get(dim);
        return home != null ? !home.contains(type) : dim.equals(Gate.WORLD) && AWAY.contains(type);
    }

    /** 会不会被圈起来养。 */
    public static boolean farm(String type) {
        return FARM.contains(type);
    }

    /** 一个区块里有这么多同一种的，超出天然的几只。天然一群最多八九只。 */
    public static int penned(int n) {
        return n >= 16 ? n - 9 : 0;
    }

    /**
     * 怪手里、身上的东西里，最不可能是它自己的那一样。都正常的话返回 null。
     *
     * 天然的怪最多穿到钻石甲，而且两件以上的机会不到万分之一；下界合金、鞘翅、图腾、潜影盒都只能是捡来的。
     */
    public static String gear(List<String> items) {
        int diamond = 0;
        String best = null;
        for (String s : items) {
            if (s.startsWith("netherite_") || s.equals("elytra") || s.equals("totem_of_undying") || s.endsWith("shulker_box") || s.equals("mace") || s.equals("end_crystal") || s.equals("enchanted_golden_apple")
                || s.equals("player_head") || s.equals("ender_chest") || s.equals("experience_bottle") || s.equals("ender_pearl") || s.equals("firework_rocket") || s.equals("golden_apple")) return s;
            if (s.equals("diamond_sword") || s.equals("diamond_pickaxe") || s.equals("diamond_axe") || s.equals("diamond_shovel") || s.equals("diamond_hoe") || s.equals("diamond_spear")) best = s;
            else if (s.startsWith("diamond_") && ++diamond >= 2 && best == null) best = s;
        }
        return best;
    }

    /** 戴着南瓜头：只有万圣节那天生成的怪才会戴，说明那天有人在附近。 */
    public static boolean pumpkin(String head) {
        return head.equals("carved_pumpkin") || head.equals("jack_o_lantern");
    }
}
