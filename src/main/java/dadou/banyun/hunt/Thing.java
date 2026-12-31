package dadou.banyun.hunt;

/**
 * 能说明「这里有人来过」的东西。
 *
 * 每一样有两个数：一个值几分，最多算几分。有上限是因为同一样东西再多也只说明同一件事，
 * 不同的东西凑在一起才更像基地。
 */
public enum Thing {
    // ---- 存东西的
    SHULKER("潜影盒", 10, 150),
    DOUBLE("大箱子", 5, 150),
    CHEST("小箱子", 2, 40),
    TRAPPED("陷阱箱", 2, 30),
    BARREL("木桶", 2, 60),
    /** 荒野里天然不会有。只有一个，也说明有人在这儿停下来开过。 */
    ENDER("末影箱", 10, 26),
    HOPPER("漏斗", 2, 40),
    DISPENSER("发射器", 2, 12),
    CRAFTER("合成器", 6, 24),
    // ---- 过日子的
    BEACON("信标", 40, 80),
    ANCHOR("重生锚", 12, 24),
    CONDUIT("潮涌核心", 15, 30),
    LODESTONE("磁石", 10, 20),
    ENCHANT("附魔台", 10, 20),
    ANVIL("铁砧", 5, 15),
    BED("床", 4, 16),
    BREW("酿造台", 4, 12),
    FURNACE("熔炉", 2, 12),
    TABLE("工作台", 2, 8),
    // ---- 造出来的
    REDSTONE("红石机器", 1, 30),
    RAIL("动力铁轨", 1, 16),
    FARM("耕地", 0.2, 10),
    LIGHT("火把和灯", 1, 10),
    BUILT("人造的方块", 0.1, 30),
    /** 别人铺的公路。到处都是，只有它的话不算可疑，最多四分。 */
    ROAD("黑曜石路", 0.02, 4),
    // ---- 留下的字和摆设
    SIGN("牌子", 3, 18),
    OLD_SIGN("老牌子", 8, 32),
    MAP("地图画", 3, 45),
    FRAME("展示框", 2, 16),
    STAND("盔甲架", 3, 12),
    PAINTING("画", 3, 9),
    BANNER("旗帜", 3, 12),
    HEAD("头颅", 4, 16),
    // ---- 活的
    VILLAGER("村民", 2, 30),
    NAMED("挂名牌的", 8, 32),
    TAMED("有主人的", 8, 32),
    STRAY("来错世界的", 5, 20),
    GEARED("拿着好装备的怪", 5, 20),
    PENNED("圈养的", 0.5, 12),
    LOADED("背箱子的坐骑", 8, 24),
    CART("箱子船和漏斗车", 6, 24),
    PUMPKIN("戴南瓜头的怪", 3, 9),
    // ---- 藏不住的痕迹
    GATE("下界门", 6, 18),
    HALF("拆剩的门框", 10, 20),
    GHOST("拆掉的下界门", 14, 42),
    TURNED("放反的方块", 2, 20),
    LEAVES("手放的树叶", 0.3, 12);

    public static final Thing[] ALL = values();

    public final String label;
    public final double each, most;

    Thing(String label, double each, double most) {
        this.label = label;
        this.each = each;
        this.most = most;
    }

    /** n 个值几分。 */
    public double worth(int n) {
        return Math.min(most, each * n);
    }

    /** 名字存在文件里。以后改了名字、去掉了哪一样，旧文件照样能读。 */
    static Thing of(String name) {
        for (Thing t : ALL) if (t.name().equals(name)) return t;
        return null;
    }
}
