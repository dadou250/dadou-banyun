package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;

/**
 * 一趟挂机：从你最后一次碰键盘鼠标算起，飞了多久多远、补了几次烟花、卡了几次、掉线多久。
 * 你回来的时候说给你听，不用自己去翻日志。
 */
public final class Trip {
    /** 走开不到这么久、飞了不到这么久的，不用说。 */
    private static final long AWAY = 600_000, LEAST = 300_000;

    private long from = -1, last;
    private long flew;
    private double far;
    private int used, refills;
    /** 开始的时候已经卡过几次、救回来几次、看过几个新地旧地、找到几处。 */
    private int stuck0, saved0, stuck, saved, bases, hints;
    private int drops;
    private long off, offAt = -1;
    private String why = "";
    private Wounds.Hurt worst;
    private double x = Double.NaN, z;
    private int rockets = -1;

    /** 重新开始数：你碰了键盘或者鼠标。 */
    public void start(long now, int stuck, int saved) {
        from = last = now;
        flew = off = 0;
        far = 0;
        used = refills = drops = bases = hints = 0;
        stuck0 = this.stuck = stuck;
        saved0 = this.saved = saved;
        if (offAt >= 0) offAt = now;
        why = "";
        worst = null;
        x = Double.NaN;
        rockets = -1;
    }

    /** 每秒一次，在游戏里的时候才叫。 */
    public void second(boolean flying, double px, double pz, int have, int stuck, int saved, long now) {
        if (from < 0) start(now, stuck, saved);
        long gone = Math.min(3000, Math.max(0, now - last));
        last = now;
        this.stuck = stuck;
        this.saved = saved;
        double d = Double.isNaN(x) ? 0 : Math.hypot(px - x, pz - z);
        x = px;
        z = pz;
        if (flying) {
            flew += gone;
            if (d < 150) far += d; // 一下子跳出去很远的，是传送
        }
        if (rockets >= 0) {
            if (have < rockets) used += rockets - have;
            else if (have - rockets >= 64) refills++;
        }
        rockets = have;
    }

    /** 掉线了。 */
    public void left(String why, long now) {
        if (offAt >= 0) return;
        drops++;
        offAt = now;
        this.why = why;
        x = Double.NaN;
        rockets = -1;
    }

    /** 又进来了。 */
    public void back(long now) {
        if (offAt >= 0) off += now - offAt;
        offAt = -1;
        last = now;
        x = Double.NaN;
        rockets = -1;
    }

    public void found(boolean base) {
        if (base) bases++;
        else hints++;
    }

    public void hurt(Wounds.Hurt h) {
        if (worst == null || h.low() < worst.low()) worst = h;
    }

    /** 飞了多久，毫秒。 */
    public long flew() {
        return flew;
    }

    /** 该说的话，一行一句。走开得不久、没怎么飞的话是空的。 */
    public List<String> say(long now) {
        List<String> l = new ArrayList<>();
        if (from < 0 || now - from < AWAY || flew < LEAST) return l;
        l.add("你走开的 " + time(now - from) + "里，飞了 " + time(flew) + "，" + dist(far) + "，用了 " + used + " 个烟花，补了 " + refills + " 次。");
        int s = stuck - stuck0, r = saved - saved0;
        StringBuilder b = new StringBuilder(s == 0 ? "没有卡住过。" : "卡住 " + s + " 次，" + (r >= s ? "都自己救回来了。" : "自己救回来 " + r + " 次。"));
        long out = off + (offAt >= 0 ? now - offAt : 0);
        if (drops > 0) b.append("掉线 ").append(drops).append(" 次，一共在外面 ").append(time(out)).append(why.isEmpty() ? "。" : "，最后一次是因为：" + why + "。");
        l.add(b.toString());
        if (worst != null) l.add("伤得最重的一次：" + worst.say() + "。");
        l.add(bases + hints == 0 ? "没找到可疑的地方。" : "找到 " + (bases > 0 ? bases + " 个基地" : "") + (bases > 0 && hints > 0 ? "、" : "") + (hints > 0 ? hints + " 个可疑的地方" : "") + "，都在本子里。");
        return l;
    }

    public static String time(long ms) {
        long m = Math.round(ms / 60_000.0);
        return m < 60 ? Math.max(1, m) + " 分钟" : m / 60 + " 小时" + (m % 60 == 0 ? "" : " " + m % 60 + " 分钟");
    }

    public static String dist(double d) {
        return d < 10_000 ? Math.round(d) + " 格" : String.format(java.util.Locale.ROOT, "%.1f 万格", d / 10_000);
    }
}
