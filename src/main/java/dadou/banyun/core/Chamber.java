package dadou.banyun.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 珍珠点（滞留珍珠机关）。从上到下是：
 *   牌子：插在水柱旁边凸起的方块上（或者就在水柱正上方）
 *   盖子：水面上方的活板门，碰不到珍珠，可能没有，也可能不止一块
 *   触发门：珍珠上下浮动的位置那一块活板门，通常泡在水里、平时竖着。一翻过来就砸到珍珠
 *   水柱：底下是灵魂沙，气泡把珍珠一直往上托
 * 之后所有动作只认这里记下的坐标，绝不去点别的活板门。
 */
public final class Chamber {
    public String dim = "";
    /** 告示牌位置。直接右键活板门选点时可能没有。 */
    public Pos sign;
    /** 选点时牌子上的字，拉之前会核对，字变了就拒绝拉。 */
    public List<String> signText = new ArrayList<>();
    /** 触发用的那一块活板门。 */
    public Pos door;
    /** 上面的盖子，从上到下。没有就是空的。 */
    public List<Pos> lids = new ArrayList<>();
    /** 选点时盖子是盖着的。全部结束后会照原样盖回去。 */
    public boolean lidsShut;
    /** 待命时活板门是打开的还是关上的。一般是打开，一关就砸到珍珠。 */
    public boolean armedOpen = true;
    /** 珍珠号选点时站的位置，离得太远时会走回这里。 */
    public Pos botStand;
    /** 认得的珍珠（实体 UUID）：选点时你确认过的，或者看到是搬运号亲手扔的。只拉认得的。 */
    public List<String> trusted = new ArrayList<>();
    /** 选点时你确认的那颗珍珠的坐标，只用来显示。 */
    public String pearlAt = "";
    /** 可选：珍珠号指定的存放箱子。空着就自动找。 */
    public List<Chest> outputs = new ArrayList<>();

    /**
     * 某一时刻看到的机关状态。
     *
     * @param lidsOpen 盖子都掀开了（没有盖子也算）
     * @param clear  水柱里和正上方没有人
     * @param pearls 里面有几颗珍珠
     * @param mine   其中几颗的主人是我自己
     * @param known  其中几颗是认得的
     */
    public record View(boolean loaded, boolean signOk, boolean doorOk, boolean doorOpen, boolean lidsOpen, boolean clear, int pearls, int mine, int known) {
        public static final View UNLOADED = new View(false, false, false, false, false, false, 0, 0, 0);
    }

    /** 记住一颗珍珠，最多记 20 颗。新认得返回 true。 */
    public boolean trust(String uuid) {
        if (trusted.contains(uuid)) return false;
        trusted.add(uuid);
        while (trusted.size() > 20) trusted.remove(0);
        return true;
    }

    public String title() {
        for (String s : signText) if (s != null && !s.isBlank()) return s.strip();
        return "活板门 " + door;
    }
}
