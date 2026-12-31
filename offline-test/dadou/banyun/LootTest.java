package dadou.banyun;

import dadou.banyun.core.Loot;
import dadou.banyun.core.Loot.Kind;
import dadou.banyun.core.Loot.Stack;

import java.util.ArrayList;
import java.util.List;

/** 战利品分类：一样东西算哪一类、一个盒子算哪一类、清单加得对不对。 */
public final class LootTest {
    private static int bad, all;

    private static void check(boolean ok, String what) {
        all++;
        if (ok) return;
        bad++;
        System.out.println("不对：" + what);
    }

    private static List<Stack> box(Object... of) {
        List<Stack> l = new ArrayList<>();
        for (int i = 0; i + 1 < of.length; i += 2) for (int j = 0; j < (int) of[i + 1]; j++) l.add(new Stack((String) of[i], 1, of[i].equals("cobblestone") || of[i].equals("obsidian")));
        return l;
    }

    public static void main(String[] args) {
        Object[][] one = {{"totem_of_undying", Kind.TOTEM}, {"minecraft:totem_of_undying", Kind.TOTEM}, {"enchanted_golden_apple", Kind.GAPPLE}, {"golden_apple", Kind.PVP}, {"elytra", Kind.ELYTRA}, {"netherite_ingot", Kind.NETHERITE},
            {"ancient_debris", Kind.NETHERITE}, {"netherite_sword", Kind.GEAR}, {"diamond_chestplate", Kind.GEAR}, {"netherite_pickaxe", Kind.GEAR}, {"bow", Kind.GEAR}, {"mace", Kind.GEAR}, {"end_crystal", Kind.PVP},
            {"obsidian", Kind.PVP}, {"experience_bottle", Kind.PVP}, {"respawn_anchor", Kind.PVP}, {"red_bed", Kind.PVP}, {"ender_pearl", Kind.PVP}, {"firework_rocket", Kind.ROCKET}, {"enchanted_book", Kind.BOOK},
            {"splash_potion", Kind.POTION}, {"beacon", Kind.RARE}, {"music_disc_pigstep", Kind.RARE}, {"shulker_shell", Kind.RARE}, {"golden_carrot", Kind.FOOD}, {"cooked_beef", Kind.FOOD}, {"redstone", Kind.REDSTONE},
            {"observer", Kind.REDSTONE}, {"stone_button", Kind.REDSTONE}, {"bedrock", Kind.ILLEGAL}, {"barrier", Kind.ILLEGAL}, {"zombie_spawn_egg", Kind.ILLEGAL}, {"end_portal_frame", Kind.ILLEGAL}, {"stick", Kind.MISC},
            {"", Kind.EMPTY}, {"air", Kind.EMPTY}, {"netherite_upgrade_smithing_template", Kind.NETHERITE}, {"sentry_armor_trim_smithing_template", Kind.RARE}};
        for (Object[] o : one) check(Loot.of((String) o[0], false) == o[1], o[0] + " 该是 " + ((Kind) o[1]).label + "，认成了 " + Loot.of((String) o[0], false).label);
        check(Loot.of("cobblestone", true) == Kind.BLOCK && Loot.of("unknown_new_thing", true) == Kind.BLOCK && Loot.of("unknown_new_thing", false) == Kind.MISC, "不认识的东西：方块算方块材料，别的算别的东西");
        // 一个盒子
        check(Loot.box(List.of()) == Kind.EMPTY && Loot.box(null) == Kind.EMPTY, "空盒");
        check(Loot.box(box("totem_of_undying", 27)) == Kind.TOTEM, "一盒图腾");
        check(Loot.box(box("totem_of_undying", 14, "cobblestone", 13)) == Kind.TOTEM, "过半是图腾");
        check(Loot.box(box("totem_of_undying", 13, "cobblestone", 13)) == Kind.MIXED, "正好一半算混装");
        check(Loot.box(box("totem_of_undying", 5, "elytra", 5, "cobblestone", 5)) == Kind.MIXED, "三样各占一点是混装");
        check(Loot.box(box("netherite_sword", 3, "diamond_helmet", 3, "bow", 2, "stick", 1)) == Kind.GEAR, "不同的装备加起来过半");
        check(Loot.box(List.of(new Stack("totem_of_undying", 0, false))) == Kind.EMPTY, "个数是 0 的不算");
        // 值多少：排在前面的更值钱
        for (int i = 1; i < Kind.values().length; i++) check(Kind.values()[i - 1].worth() > Kind.values()[i].worth(), "先后乱了");
        check(Kind.EMPTY.worth() == 0 && Kind.TOTEM.worth() > Kind.GEAR.worth() && Kind.GEAR.worth() > Kind.BLOCK.worth(), "值多少");
        java.util.Set<Character> codes = new java.util.HashSet<>();
        for (Kind k : Kind.values()) check(codes.add(k.code) && Kind.of(k.code) == k, "字母重了：" + k);
        check(Kind.of('?') == null, "不认识的字母");
        // 清单
        Loot.Tally t = new Loot.Tally();
        t.add(box("totem_of_undying", 27));
        t.add(box("totem_of_undying", 20, "cobblestone", 7));
        t.add(List.of(new Stack("firework_rocket", 64, false), new Stack("minecraft:firework_rocket", 64, false)));
        t.add(List.of());
        check(t.boxes() == 4 && t.boxes(Kind.TOTEM) == 2 && t.boxes(Kind.ROCKET) == 1 && t.boxes(Kind.EMPTY) == 1, "每一类几盒");
        check(t.top(2).get(0).getKey().equals("firework_rocket") && t.top(2).get(0).getValue() == 128 && t.top(2).get(1).getKey().equals("totem_of_undying") && t.top(2).get(1).getValue() == 47, "最多的东西：" + t.top(3));
        check(t.say().equals("图腾 2 盒、烟花 1 盒、空盒 1 盒"), "一句话：" + t.say());
        check(t.worth() == 2 * Kind.TOTEM.worth() + Kind.ROCKET.worth(), "一批值多少");
        check(Math.abs(t.rate() - t.worth() / 4.0) < 1e-9 && new Loot.Tally().rate() == 0, "平均每盒值多少");
        // 10 盒图腾要排在 54 盒圆石前面：看平均每盒，不看总数
        Loot.Tally few = new Loot.Tally(), many = new Loot.Tally();
        for (int i = 0; i < 10; i++) few.add(box("totem_of_undying", 27));
        for (int i = 0; i < 54; i++) many.add(box("cobblestone", 27));
        check(few.rate() > many.rate() && few.worth() < many.worth(), "值钱的箱子看的是平均每盒");
        Loot.Tally u = new Loot.Tally();
        u.add(t);
        u.add(t);
        check(u.boxes() == 8 && u.boxes(Kind.TOTEM) == 4 && u.top(1).get(0).getValue() == 256, "两批加起来");
        System.out.println(bad == 0 ? "全部通过，查了 " + all + " 处" : "有 " + bad + " 处不对");
        if (bad > 0) System.exit(1);
    }
}
