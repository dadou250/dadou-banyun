package dadou.banyun.hunt;

import java.util.HashMap;
import java.util.Map;

/** 游戏自己会造的那些建筑。认出是哪一种，才知道里面哪些东西本来就有。 */
public enum Land {
    VILLAGE("村庄", 3, "desert meadow plains savanna snowy_plains taiga sunflower_plains"),
    STRONGHOLD("要塞", 2, null),
    MINESHAFT("废弃矿井", 2, null),
    FORTRESS("下界要塞", 2, null),
    BASTION("堡垒遗迹", 2, null),
    END_CITY("末地城", 2, null),
    MONUMENT("海底神殿", 2, "deep_cold_ocean deep_frozen_ocean deep_lukewarm_ocean deep_ocean"),
    MANSION("林地府邸", 3, "dark_forest pale_garden"),
    TRIAL("试炼密室", 2, null),
    ANCIENT("远古城市", 2, null),
    OLD_VILLAGE("老版本的村庄", 3, "desert plains savanna taiga sunflower_plains"),
    DESERT("沙漠神殿", 1, "desert"),
    JUNGLE("丛林神庙", 1, "bamboo_jungle jungle"),
    IGLOO("雪屋", 1, "snowy_plains snowy_slopes snowy_taiga"),
    HUT("沼泽小屋", 1, "swamp"),
    RUINED("废弃传送门", 1, null),
    SHIPWRECK("沉船", 1, "beach snowy_beach cold_ocean deep_cold_ocean deep_frozen_ocean deep_lukewarm_ocean deep_ocean frozen_ocean lukewarm_ocean ocean warm_ocean"),
    OCEAN_RUIN("海底废墟", 1, "cold_ocean deep_cold_ocean deep_frozen_ocean deep_lukewarm_ocean deep_ocean frozen_ocean lukewarm_ocean ocean warm_ocean"),
    OUTPOST("掠夺者前哨站", 1, "cherry_grove desert frozen_peaks grove jagged_peaks meadow plains savanna snowy_plains snowy_slopes stony_peaks taiga"),
    TRAIL("古迹废墟", 1, "jungle old_growth_birch_forest old_growth_pine_taiga old_growth_spruce_taiga snowy_taiga taiga"),
    CAMP("废弃营地", 1, null),
    DUNGEON("地牢", 1, null);

    public static final Land[] ALL = values();

    public final String label;
    /** 认出来以后，周围几个区块也算在里面。 */
    final int reach;
    /** 只会出现在哪些生物群系里，照 1.21.4 自带的数据抄的。空的是哪里都可能有。 */
    private final String homes;

    Land(String label, int reach, String homes) {
        this.label = label;
        this.reach = reach;
        this.homes = homes;
    }

    int bit() {
        return 1 << ordinal();
    }

    /** 小建筑没有特别明显的记号，要整个区块都说得通才算。 */
    boolean small() {
        return compareTo(DESERT) >= 0;
    }

    /** 这两种会不会挨在一起。沼泽小屋旁边不会有雪屋，不能拿它们俩凑在一起去解释别人盖的小木屋。 */
    static boolean pair(Land a, Land b) {
        return a == RUINED || b == RUINED || a == DUNGEON || b == DUNGEON || a == SHIPWRECK && b == OCEAN_RUIN || a == OCEAN_RUIN && b == SHIPWRECK;
    }

    private static final Map<String, Integer> AT = new HashMap<>();

    /** 这种生物群系里可能有哪些建筑，一种一位。 */
    public static synchronized int in(String biome) {
        return AT.computeIfAbsent(biome, k -> {
            int m = 0;
            for (Land l : ALL) if (l.homes == null || (" " + l.homes + " ").contains(" " + k + " ")) m |= l.bit();
            return m;
        });
    }
}
