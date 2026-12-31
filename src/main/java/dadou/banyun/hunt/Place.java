package dadou.banyun.hunt;

/**
 * 现在连的是什么服务器。
 *
 * @param tb     是不是 2b2t。只有它的牌子和地形能对上年份
 * @param modern 是不是比 1.21.4 还新。新版本会生成倒下的树、废弃营地，1.21.4 上看到这些一定是人摆的
 */
public record Place(boolean tb, boolean modern) {
    public static final Place TB = new Place(true, false);
}
