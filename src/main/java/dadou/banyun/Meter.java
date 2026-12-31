package dadou.banyun;

import dadou.banyun.flow.Session;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;

/** 记着这一轮跑了多久、一小时大概能搬多少盒。暂停的时间不算。 */
public final class Meter {
    /** 只看最近几趟，基地远近、延迟变了也能很快跟上。 */
    private static final int LAST = 6;

    private long ticks;
    private int trips;
    /** 上一刻没在跑。从没在跑到跑起来，就是新的一轮；暂停以后继续的不算。 */
    private boolean idle = true;
    /** 每跑完一趟记一笔：到这时一共跑了多少刻、搬了多少盒。 */
    private final ArrayDeque<long[]> marks = new ArrayDeque<>();

    /** 每刻一次。 */
    void tick(Session s) {
        if (s.role() != Session.Role.MOVER) return;
        if (s.state() == Session.State.IDLE) {
            idle = true;
            return;
        }
        if (s.state() == Session.State.STARTING) return; // 上一轮的数字这时还没清掉
        int now = s.mover.trips();
        if (idle || now < trips) reset();
        idle = false;
        if (s.state() == Session.State.RUNNING) ticks++;
        if (now > trips) {
            trips = now;
            marks.add(new long[]{ticks, s.mover.moved()});
            if (marks.size() > LAST) marks.poll();
        }
    }

    /** 重新开始一轮。 */
    void reset() {
        ticks = 0;
        trips = 0;
        marks.clear();
    }

    /** 跑了多少秒。 */
    public int seconds() {
        return (int) (ticks / 20);
    }

    /** 一小时大概多少盒。还没跑完两趟就先按从头到现在算，一趟都没跑完是 0。 */
    public int perHour() {
        if (marks.isEmpty()) return 0;
        long[] a = marks.size() > 1 ? marks.getFirst() : new long[]{0, 0}, b = marks.getLast();
        return b[0] <= a[0] ? 0 : (int) Math.round((b[1] - a[1]) * 72_000.0 / (b[0] - a[0]));
    }

    /** 一个 dub 是一个大箱子的潜影盒：54 盒。 */
    public static final int DUB = 54;

    /** 多少盒是几个 dub，带一位小数。 */
    public static String dub(long boxes) {
        return boxes % DUB == 0 ? String.valueOf(boxes / DUB) : String.format(java.util.Locale.ROOT, "%.1f", boxes / (double) DUB);
    }

    /**
     * 照现在的速度，还剩这么多盒要搬到几点：{几点, 还要多久}。速度还不知道、已经没有要搬的，是 null。
     * 几点：今天的只写「23:40」，过了半夜写「明天 03:15」，再往后写「后天」或者几月几日。
     */
    public static String[] eta(int left, int perHour, LocalDateTime now) {
        if (left <= 0 || perHour <= 0) return null;
        long sec = Math.round(left * 3600.0 / perHour);
        LocalDateTime at = now.plusSeconds(sec);
        long days = ChronoUnit.DAYS.between(now.toLocalDate(), at.toLocalDate());
        String day = days == 0 ? "" : days == 1 ? "明天 " : days == 2 ? "后天 " : at.getMonthValue() + " 月 " + at.getDayOfMonth() + " 日 ";
        String clock = day + String.format(java.util.Locale.ROOT, "%02d:%02d", at.getHour(), at.getMinute());
        long min = Math.max(1, Math.round(sec / 60.0));
        String span = min < 60 ? min + " 分钟" : min / 60 + " 小时" + (min % 60 == 0 ? "" : " " + min % 60 + " 分钟");
        return new String[]{clock, span};
    }

    /** 把秒数写成人看的。 */
    public static String[] time(int seconds) {
        if (seconds < 60) return new String[]{String.valueOf(seconds), "秒"};
        if (seconds < 6000) return new String[]{String.valueOf(seconds / 60), "分钟"};
        return new String[]{seconds / 3600 + ":" + (seconds / 60 % 60 < 10 ? "0" : "") + seconds / 60 % 60, "小时"};
    }
}
