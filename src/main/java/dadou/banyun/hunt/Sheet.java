package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个区块的底稿：每一格大概是什么，一格只占半个字节。
 *
 * 门、大橡树的横枝都会跨到旁边的区块里去，要等四周的底稿都有了才能看准，所以先留着。
 */
public final class Sheet {
    /** 前面几种和 Frames 里的一样。后面这几种是给认树用的。 */
    public static final byte OAK_LEAF = 7, CHERRY_LEAF = 8, POPLAR_LEAF = 9, STUMP = 10;

    /** 一根横着的原木，还不知道是不是树上天然的横枝。tree 是哪一类树的叶子，0 是不会长横枝的树。 */
    public record Log(int x, int y, int z, int block, byte tree, boolean alongX) {
    }

    public final String dim;
    public final int cx, cz, minY;
    private final byte[][] cells;
    /** 没留底稿的那一段：整段都是什么。UNKNOWN 就是各种都有，但是没有值得细看的。 */
    private final byte[] whole;
    public final List<Log> logs = new ArrayList<>();
    public final List<int[]> obsidian = new ArrayList<>(), portals = new ArrayList<>();
    /** 哪几段里有普通空气或者黑曜石，哪几段里有洞穴空气。拆掉的门两样都要有。只有地狱才记。 */
    public final boolean[] airy, cavey;
    /** 这个区块里的牌子。哪年放的要看脚下的地形，所以也等四周看齐了再读。 */
    public List<Slate.Board> boards = List.of();
    /** 数好的东西。后面看准了横着的原木，再补进去。 */
    public final Raw raw;
    public final long at;
    /** 只看自己这一块，像是什么时候生成的。和四周对过以后的结果在 raw 里。 */
    public Age age = Age.UNKNOWN;
    /** 这个区块的生物群系里可能有哪些天然建筑。 */
    public int homes = -1;
    /** 这块地刚刚才生成，在你之前没有人来过。 */
    public boolean fresh;
    /** 四周看齐以后要做的那一步做完了。 */
    public boolean done;

    public Sheet(Raw raw, int minY, int sections, long at) {
        this.raw = raw;
        this.dim = raw.dim;
        this.cx = raw.cx;
        this.cz = raw.cz;
        this.minY = minY;
        this.cells = new byte[sections][];
        this.whole = new byte[sections];
        this.airy = new boolean[sections];
        this.cavey = new boolean[sections];
        this.at = at;
    }

    public void whole(int section, byte what) {
        whole[section] = what;
    }

    public void open(int section) {
        cells[section] = new byte[2048];
    }

    public void set(int section, int i, byte what) {
        cells[section][i >> 1] |= (byte) ((i & 1) == 0 ? what : what << 4);
    }

    /** 这一段在 minY 往上第几个 16 格。i 是 y 高四位、z、x 各四位。 */
    public byte at(int x, int y, int z) {
        int s = y - minY >> 4;
        if (s < 0 || s >= cells.length) return Frames.UNKNOWN;
        byte[] c = cells[s];
        if (c == null) return whole[s];
        int i = (y - minY & 15) << 8 | (z & 15) << 4 | x & 15;
        return (byte) ((i & 1) == 0 ? c[i >> 1] & 15 : c[i >> 1] >> 4 & 15);
    }

    /** 门只分得清空的和实心的：树叶算空的，树桩算实心的。 */
    static byte frame(byte b) {
        return b < OAK_LEAF ? b : b == STUMP ? Frames.SOLID : Frames.OPEN;
    }
}
