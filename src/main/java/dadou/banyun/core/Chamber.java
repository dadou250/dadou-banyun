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
    /** 一个放货的箱子只放哪一类。 */
    public static final class Sort {
        public Chest chest;
        /** {@link Loot.Kind} 的那个字母。 */
        public String kind = "";
    }

    /** 按种类放：哪几个放货的箱子定了只放哪一类。没在这里面的箱子什么都可以放。 */
    public List<Sort> sorts = new ArrayList<>();
    /** 上面那些里，搬运号说已经放满了的。换一个号来搬、游戏重开以后，不用再把满的挨个打开看。 */
    public List<Chest> full = new ArrayList<>();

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

    /** 放货箱子这一串的记号。两边对得上，才说明说的是同一串。 */
    public static int mark(List<Chest> l) {
        int h = l.size();
        for (Chest x : l) for (Pos p : new Pos[]{x.a(), x.b()}) h = ((h * 31 + p.x()) * 31 + p.y()) * 31 + p.z();
        return h;
    }

    /** 搬运号报来哪些放满了：照 {@link #outputs} 的顺序，1 是满了。和现在选的对不上就不理。有变化返回 true。 */
    public boolean fill(int mark, String marks) {
        if (marks.length() != outputs.size() || mark != mark(outputs)) return false;
        List<Chest> l = new ArrayList<>();
        for (int i = 0; i < marks.length(); i++) if (marks.charAt(i) == '1') l.add(outputs.get(i));
        if (l.equals(full)) return false;
        full = l;
        return true;
    }

    /** 这个放货的箱子只放哪一类。都可以放、不是放货的箱子，是 null。 */
    public Loot.Kind kind(Chest x) {
        if (!outputs.contains(x)) return null;
        for (Sort s : sorts) if (x.equals(s.chest)) return s.kind == null || s.kind.length() != 1 ? null : Loot.Kind.of(s.kind.charAt(0));
        return null;
    }

    /** 给一个放货的箱子定种类，null 是都可以放。有变化返回 true。 */
    public boolean kind(Chest x, Loot.Kind k) {
        if (!outputs.contains(x) || kind(x) == k) return false;
        sorts.removeIf(s -> x.equals(s.chest));
        if (k != null) {
            Sort s = new Sort();
            s.chest = x;
            s.kind = String.valueOf(k.code);
            sorts.add(s);
        }
        return true;
    }

    /** 有没有哪个箱子定了种类。 */
    public boolean sorted() {
        for (Chest x : outputs) if (kind(x) != null) return true;
        return false;
    }

    public String title() {
        for (String s : signText) if (s != null && !s.isBlank()) return s.strip();
        return "活板门 " + door;
    }
}
