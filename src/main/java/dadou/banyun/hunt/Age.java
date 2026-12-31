package dadou.banyun.hunt;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 一块地形是哪一段时间生成的。
 *
 * 2b2t 现在是 1.21.4，但它换过好几次大版本，每次都只给新去的地方用新地形，老地方留着原样，
 * 所以把石头数一数就知道这块地是什么时候生成的：
 * 2015 年 1 月从 1.7 换到 1.8，地下开始有花岗岩、闪长岩、安山岩；
 * 2023 年 8 月从 1.12 换到 1.19，0 格往上几格石头里掺着深板岩，地狱里多了下界金矿；
 * 2024 年 3 月换到 1.20，有了樱花林；2025 年 6 月换到 1.21.4，有了苍白花园。
 *
 * 老区块在 2023 年以后第一次有人去的时候，游戏会给它补上 0 格以下的那一截，还会把底下的基岩换成深板岩，
 * 所以只有 5 到 7 格高那三层靠得住。
 */
public enum Age {
    FIRST("2015 年以前", "1.7 以前"),
    SECOND("2015 到 2023 年", "1.8 到 1.17"),
    OLD("2023 年 8 月以前", "1.17 以前"),
    THIRD("2023 年 8 月以后", "1.18 以后"),
    FOURTH("2024 年 3 月以后", "1.20 以后"),
    FIFTH("2025 年 6 月以后", "1.21.4 以后"),
    UNKNOWN("", "");

    private final String year, version;

    Age(String year, String version) {
        this.year = year;
        this.version = version;
    }

    /** 2023 年 8 月以前生成的。 */
    public boolean old() {
        return compareTo(OLD) <= 0;
    }

    public boolean late() {
        return this != UNKNOWN && !old();
    }

    /**
     * 主世界的一个区块。
     *
     * @param deep  5 到 7 格高的三层里有几块深板岩
     * @param flat  同样三层里有几块石头
     * @param mixed 16 到 127 格高里有几块花岗岩、闪长岩、安山岩
     * @param rock  同样高度里有几块石头
     */
    public static Age world(int deep, int flat, int mixed, int rock) {
        // 新地形里这三层平均四块就有一块深板岩；老地形里一块都没有，除非有人放
        if (deep >= 8 && deep * 10 >= flat) return THIRD;
        if (flat < 60 || deep * 40 >= flat) return UNKNOWN;
        // 量过的老区块最少也有两百多块；1.7 的区块里只会从旁边漏进来一点点
        if (mixed >= 150 && mixed * 30 >= rock) return SECOND;
        return mixed < 60 && rock >= 3000 && mixed * 50 < rock ? FIRST : OLD;
    }

    /**
     * 地狱的一个区块。
     *
     * @param fresh 新地狱才有的：下界金矿、远古残骸、灵魂土、两种菌岩
     * @param built 玄武岩、黑石。新地狱里有，老地狱里也常有人拿来盖东西
     * @param rack  下界岩
     */
    public static Age nether(int fresh, int built, int rack) {
        return fresh >= 5 ? THIRD : fresh == 0 && rack >= 4000 && built < 400 ? OLD : UNKNOWN;
    }

    /**
     * 自己看不准、或者和四周对不上的时候，听四周的。
     *
     * @param near 四周八个区块里，每一种各有几个，按这里的顺序排
     */
    static Age settle(Age mine, String dim, int[] near) {
        int first = near[FIRST.ordinal()], second = near[SECOND.ordinal()], old = first + second + near[OLD.ordinal()];
        int late = near[THIRD.ordinal()] + near[FOURTH.ordinal()] + near[FIFTH.ordinal()];
        if (mine == UNKNOWN) return old >= 5 && late == 0 ? OLD : late >= 5 && old == 0 ? THIRD : UNKNOWN;
        if (dim.equals(Gate.NETHER)) return mine.old() && old < late ? UNKNOWN : mine;
        // 挨着新地形的老区块，新那边的花岗岩会漏过来几百块，光看自己会把 2015 年以前的认成后来的
        if (late == 0 || mine != SECOND && mine != OLD) return mine;
        return first > 0 && second == 0 ? FIRST : mine == SECOND && second > 0 && first == 0 ? SECOND : OLD;
    }

    public String label(boolean tb) {
        return tb ? year : version;
    }

    /** 本子里写的那句话。 */
    public static String say(Collection<Age> all, boolean tb) {
        Set<Age> s = EnumSet.noneOf(Age.class);
        for (Age a : all) if (a != null && a != UNKNOWN) s.add(a);
        if (s.isEmpty()) return "";
        // 只知道是老的，旁边又有说得更准的，就只说准的那个
        if (s.contains(FIRST) || s.contains(SECOND)) s.remove(OLD);
        List<Age> l = List.copyOf(s);
        Age a = l.getFirst(), b = l.getLast();
        if (l.size() == 1) return "这里的地形是 " + a.label(tb) + (a.late() ? "才生成的，基地不会比它更早" : a == FIRST ? "生成的，可能是很老的基地" : "生成的");
        if (a.late()) return "这里的地形都是 " + a.label(tb) + "才生成的，基地不会比它更早";
        return "新老地形都有，最老的是 " + a.label(tb) + "，最新的是 " + b.label(tb) + "生成的";
    }
}
