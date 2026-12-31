package dadou.banyun.hunt;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 决定哪些发现值得让手机响一下。
 *
 * 单独一块牌子、一根放反的木头只记进本子，不响；凑起来像个基地，或者碰到很难得的线索才响。
 */
public final class Ringer {
    /** 想让手机响到什么程度。 */
    public enum Want {
        NONE("不响"), BASE("只响基地"), KEY("要紧的"), HINT("可疑的也响");

        public final String label;

        Want(String label) {
            this.label = label;
        }
    }

    /** 往手机上发的一条。level 越大越要紧，同一个地方升级了才会再发一次。 */
    public record Ring(int level, String title) {
    }

    private Ringer() {
    }

    /** 这一条值不值得响。不值得返回 null。 */
    public static Ring of(Site s, Want want) {
        if (want == Want.NONE || s.state == Site.State.EMPTY) return null;
        if (s.level() == Site.Level.BIG) return new Ring(3, "找到大基地：" + s.score() + " 分");
        if (s.level() == Site.Level.BASE) return new Ring(2, "找到基地：" + s.score() + " 分");
        if (want == Want.BASE) return null;
        if (s.count(Thing.GHOST) > 0) return new Ring(1, "有人拆过下界门");
        if (s.count(Thing.OLD_SIGN) >= 3) return new Ring(1, "一片 2015 年以前的老牌子");
        if (s.count(Thing.NAMED) + s.count(Thing.TAMED) >= 3) return new Ring(1, "一群有主人的动物");
        return want == Want.HINT && s.level() == Site.Level.HINT ? new Ring(1, "可疑的地方：" + s.score() + " 分") : null;
    }

    /** 发出去的正文。绝不写坐标，牌子上的字也不写，因为那里面可能有坐标。px 是 NaN 表示你已经不在那个世界了。 */
    public static String body(Site s, double px, double pz, boolean tb) {
        List<Map.Entry<Thing, Integer>> l = s.best();
        String what = l.stream().limit(5).map(e -> e.getKey().label + " " + e.getValue()).collect(Collectors.joining("、"));
        // 新地形上的基地多半还有人在用，老地形上的可能是老基地，先说一声
        String land = Age.say(s.ages(), tb);
        return what + (l.size() > 5 ? " 等" : "") + "。" + (land.isEmpty() ? "" : land + "。") + Gate.title(s.dim) + (Double.isNaN(px) ? "" : "，离你 " + Where.far(s.far(px, pz))) + "。在本子第 " + s.no + " 条。";
    }
}
