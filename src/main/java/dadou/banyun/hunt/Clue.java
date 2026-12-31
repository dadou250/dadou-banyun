package dadou.banyun.hunt;

import java.util.EnumMap;
import java.util.Map;

/**
 * 一条线索：一个区块里有什么、一块牌子、一只动物、一个下界门。
 *
 * key 是它的身份，同一样东西再看到一次，新的直接换掉旧的，不会重复算。
 * 以 c 开头的是一个区块，s 是牌子，e 是动物，p 是下界门。
 */
public final class Clue {
    public String key;
    public int x, y, z;
    /** 有什么，各几个。天然就有的已经扣掉了。 */
    public Map<Thing, Integer> has = new EnumMap<>(Thing.class);
    /** 给人看的一句话，没有就是空的。 */
    public String text = "";
    /** 这块地是什么时候生成的，看不出来就是 null。 */
    public Age age;
    /** 什么时候看到的。 */
    public long at;

    public Clue() {
    }

    public Clue(String key, int x, int y, int z, long at) {
        this.key = key;
        this.x = x;
        this.y = y;
        this.z = z;
        this.at = at;
    }

    public Clue(String key, int x, int y, int z, long at, Thing t, int n, String text) {
        this(key, x, y, z, at);
        has.put(t, n);
        this.text = text;
    }

    public static String chunk(int cx, int cz) {
        return "c" + cx + "," + cz;
    }

    public static String spot(char kind, int x, int y, int z) {
        return kind + "" + x + "," + y + "," + z;
    }

    public double worth() {
        double n = 0;
        for (var e : has.entrySet()) n += e.getKey().worth(e.getValue());
        return n;
    }

    /** 从文件里读出来的，缺的补上，认不得的去掉。 */
    boolean fix() {
        if (key == null) return false;
        Map<Thing, Integer> m = new EnumMap<>(Thing.class);
        if (has != null) has.forEach((t, n) -> {
            if (t != null && n != null && n > 0) m.put(t, n);
        });
        has = m;
        if (text == null) text = "";
        return true;
    }

    boolean same(Clue c) {
        return x == c.x && y == c.y && z == c.z && has.equals(c.has) && text.equals(c.text) && (c.age == null || age == c.age);
    }
}
