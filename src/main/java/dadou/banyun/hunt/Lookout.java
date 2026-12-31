package dadou.banyun.hunt;

import java.util.HashMap;
import java.util.Map;

/** 放哨：有人靠近、东西快用完。同一件事不会一直说，缓过来以后又不行了才会再说。 */
public final class Lookout {
    /** 同一个人十分钟里只说一次。 */
    private static final long AGAIN = 600_000;

    private final Map<String, Long> met = new HashMap<>();
    private final Map<String, Boolean> low = new HashMap<>();
    private boolean totems;

    /** 视野里有这个人。该说的时候返回 true。 */
    public boolean near(String name, long now) {
        Long t = met.get(name);
        met.put(name, now);
        return t == null || now - t > AGAIN;
    }

    /** 一样东西够不够。刚从够变成不够的时候返回 true。 */
    private boolean drop(String what, boolean bad) {
        Boolean was = low.put(what, bad);
        return bad && was != null && !was;
    }

    /**
     * 身上的东西快用完了没有。
     *
     * @param flying  穿着鞘翅
     * @param rockets 还有几个烟花
     * @param want    少于几个要说
     * @param wings   所有鞘翅加起来还剩几成耐久，0 到 1；没有鞘翅是 -1
     * @param totem   还有几个图腾
     * @return 要说的话，没有就是 null
     */
    public String supplies(boolean flying, int rockets, int want, double wings, int totem) {
        String s = null;
        if (flying && want > 0 && drop("烟花", rockets < want)) s = "烟花只剩 " + rockets + " 个了";
        if (flying && wings >= 0 && drop("鞘翅", wings < 0.15)) s = (s == null ? "" : s + "，") + "鞘翅加起来只剩 " + Math.round(wings * 100) + "% 耐久了";
        if (totem > 0) totems = true;
        if (drop("图腾", totems && totem == 0)) s = (s == null ? "" : s + "，") + "图腾用完了";
        return s;
    }

    /** 换了服务器、重新进来，从头开始看。 */
    public void reset() {
        low.clear();
        totems = false;
    }
}
