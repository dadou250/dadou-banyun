package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 一个区块里数出来的、荒野里天然不会有的东西。还没扣掉天然建筑的那一份。 */
public final class Raw {
    public final String dim;
    public final int cx, cz;
    public final long at;
    /** 方块编号 → 几个。 */
    public final Map<Integer, Integer> odd = new TreeMap<>();
    /** 横着放的方块，按种类数。树上天然的横枝已经去掉了。 */
    public final Map<Integer, Integer> turned = new TreeMap<>();
    /** 新地形里天然会有、老地形里不会有的，16 格以上的。这块地和四周都是老的，才算人放的。 */
    public final Map<Integer, Integer> late = new TreeMap<>();
    /** 这块地是什么时候生成的。 */
    public Age age = Age.UNKNOWN;
    /** 这块地刚刚才生成，在你之前没有人来过。 */
    public boolean fresh;
    /** 看这里和四周的生物群系，可能有哪些天然建筑，一种一位。看不全就是都可能。 */
    public int homes = -1;
    /** 手放的树叶。 */
    public int leaves;
    /** 铺成公路的黑曜石有几块，路往哪边走。没有就是 0。 */
    int road, way;
    /** 数出来的那些大概在多高：每 16 格一段，按有多少个来平均。 */
    private long high;
    private int many;
    /** 值得画出来的位置。 */
    public final List<Spot> spots = new ArrayList<>();

    /** 一样东西在哪。 */
    public record Spot(Thing what, int x, int y, int z) {
    }

    /** 一个区块最多记这么多个位置，够画、够算中心就行。 */
    public static final int SPOTS = 48;

    public Raw(String dim, int cx, int cz, long at) {
        this.dim = dim;
        this.cx = cx;
        this.cz = cz;
        this.at = at;
    }

    public void spot(Thing t, int x, int y, int z) {
        if (spots.size() < SPOTS) spots.add(new Spot(t, x, y, z));
    }

    /** 从 y 开始往上 16 格里有 n 个。 */
    public void level(int y, int n) {
        high += (y + 8L) * n;
        many += n;
    }

    /** 大概在多高。 */
    int middle() {
        return many == 0 ? 64 : (int) Math.floorDiv(high, many);
    }
}
