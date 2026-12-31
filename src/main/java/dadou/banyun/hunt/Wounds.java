package dadou.banyun.hunt;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 记下人是被什么弄伤的。
 *
 * 光看血掉了多少，分不清是着火、被怪打，还是撞了墙，事后就查不出为什么会掉线、会死。
 * 从第一下算起，三秒没再挨打就算一回，合成一句话。
 */
public final class Wounds {
    /** 这么久没再挨打，这一回就算完了。 */
    private static final long CALM = 3000;
    /** 掉得比这还少的不值得写。 */
    private static final double LEAST = 1;

    /**
     * 一回受伤。
     *
     * @param by     被什么打的，各几下
     * @param lost   一共掉了多少，黄血也算
     * @param before 挨第一下之前有多少血
     * @param low    最少的时候剩多少血
     * @param doing  那时候在做什么
     * @param near   旁边有什么，可以是空的
     */
    public record Hurt(long from, long to, Map<String, Integer> by, double lost, float before, float low, String doing, String near) {
        /** 写成一句话，里面没有坐标。 */
        public String say() {
            String what = by.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(4).map(e -> e.getKey() + (e.getValue() > 1 ? " " + e.getValue() + " 下" : "")).collect(Collectors.joining("、"));
            return what + "，一共掉了 " + num(lost) + " 点，血 " + num(before) + " → " + num(low) + (to - from < 1000 ? "" : "，前后 " + num((to - from) / 1000.0) + " 秒") + "。那时候" + doing + (near.isEmpty() ? "" : "，" + near);
        }

        private static String num(double v) {
            String s = String.format(Locale.ROOT, "%.1f", v);
            return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
        }
    }

    private Map<String, Integer> by = new LinkedHashMap<>();
    /** 这一回从什么时候开始，最后一下是什么时候。-1 是现在没事。 */
    private long from = -1, last;
    private float hp = -1, gold, before, low;
    private double lost;
    private String doing = "", near = "";
    /** 最近的一回。 */
    private Hurt done;

    /**
     * 每刻叫一次。
     *
     * @param hit  这一刻新挨了一下的话，是被什么打的；没有就是空的
     * @param doing 在做什么，near 旁边有什么。都只在挨第一下的时候问一次
     * @return 刚刚算完的一回，没有就是 null
     */
    public Hurt tick(float hp, float gold, String hit, Supplier<String> doing, Supplier<String> near, long now) {
        if (this.hp < 0) { // 刚进来，还不知道原来有多少
            this.hp = hp;
            this.gold = gold;
        }
        if (!hit.isEmpty()) {
            if (from < 0) {
                from = now;
                before = low = this.hp;
                lost = 0;
                by = new LinkedHashMap<>();
                this.doing = doing.get();
                this.near = near.get();
            }
            last = now;
            by.merge(hit, 1, Integer::sum);
        }
        if (from >= 0) {
            // 血是跟着「挨打了」那个消息一起来的，有时候晚一两刻。过了半秒还在少的，就是黄血到点了，不算
            double drop = this.hp + this.gold - hp - gold;
            if (drop > 0 && now - last <= 500) lost += drop;
            if (now - last <= CALM) low = Math.min(low, hp);
        }
        this.hp = hp;
        this.gold = gold;
        return from >= 0 && now - last > CALM ? end() : null;
    }

    private Hurt end() {
        if (from < 0) return null;
        Hurt h = new Hurt(from, last, by, lost, before, low, doing, near);
        from = -1;
        if (lost < LEAST) return null;
        done = h;
        return h;
    }

    /** 人不在了：正在挨打的话就算到这里。下次进来血可能是另一个数，不能接着减。 */
    public Hurt leave() {
        Hurt h = end();
        hp = -1;
        return h;
    }

    /** 这么久以内受过的伤，没有就是 null。 */
    public Hurt recent(long within, long now) {
        return done != null && now - done.to <= within ? done : null;
    }

    /** 游戏里给每种伤起的名字，换成人话。who 是谁干的，没有就是空的。 */
    public static String name(String key, String who, boolean player) {
        String of = who.isEmpty() ? "" : (player ? "玩家 " + who : who);
        return switch (key) {
            case "in_fire", "campfire" -> "火";
            case "on_fire" -> "身上着火";
            case "lava" -> "岩浆";
            case "hot_floor" -> "踩到岩浆块";
            case "in_wall" -> "头卡在方块里";
            case "cramming" -> "被挤";
            case "drown" -> "淹水";
            case "starve" -> "饿";
            case "cactus", "sweet_berry_bush" -> "被扎";
            case "fall", "stalagmite" -> "摔";
            case "ender_pearl" -> "末影珍珠";
            case "fly_into_wall" -> "撞墙";
            case "out_of_world", "outside_border" -> "出了世界";
            case "magic", "indirect_magic" -> of.isEmpty() ? "药水" : of + "的药水";
            case "wither" -> "凋零";
            case "dragon_breath" -> "龙息";
            case "freeze" -> "冻伤";
            case "lightning_bolt" -> "雷劈";
            case "falling_block", "falling_anvil", "falling_stalactite" -> "被砸";
            case "thorns" -> of.isEmpty() ? "荆棘" : of + "的荆棘";
            case "arrow", "trident", "mob_projectile", "spit", "wind_charge", "thrown", "sting", "spear" -> of.isEmpty() ? "被射中" : "被" + of + "射中";
            case "fireball", "unattributed_fireball" -> (of.isEmpty() ? "" : of + "的") + "火球";
            case "wither_skull" -> "凋灵的头";
            case "sonic_boom" -> "监守者的声波";
            case "explosion", "player_explosion", "fireworks" -> of.isEmpty() ? "爆炸" : of + "弄的爆炸";
            case "bad_respawn_point" -> "床或者重生锚爆炸";
            case "mob_attack", "mob_attack_no_aggro", "player_attack", "mace_smash" -> of.isEmpty() ? "被打" : "被" + of + "打";
            default -> of.isEmpty() ? key : of + "（" + key + "）";
        };
    }
}
