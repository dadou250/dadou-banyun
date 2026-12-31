package dadou.banyun;

import java.time.LocalDateTime;

/** 预计几点搬完、几个 dub：算得对不对。 */
public final class MeterTest {
    public static void main(String[] a) {
        LocalDateTime n = LocalDateTime.of(2026, 12, 31, 22, 10);
        Object[][] t = {{620, 6200, "22:16", "6 分钟"}, {620, 620, "23:10", "1 小时"}, {3000, 1000, "明天 01:10", "3 小时"}, {30000, 1000, "后天 04:10", "30 小时"},
            {54000, 1000, "1 月 3 日 04:10", "54 小时"}, {1, 7000, "22:10", "1 分钟"}, {1750, 1000, "23:55", "1 小时 45 分钟"}, {1900, 1000, "明天 00:04", "1 小时 54 分钟"}};
        int bad = 0;
        for (Object[] r : t) {
            String[] e = Meter.eta((int) r[0], (int) r[1], n);
            if (e == null || !e[0].equals(r[2]) || !e[1].equals(r[3])) {
                bad++;
                System.out.println("不对：" + r[0] + " 盒，每小时 " + r[1] + " 盒 → " + (e == null ? "null" : e[0] + " | " + e[1]) + "，该是 " + r[2] + " | " + r[3]);
            }
        }
        if (Meter.eta(0, 100, n) != null || Meter.eta(100, 0, n) != null || Meter.eta(-1, 100, n) != null) {
            bad++;
            System.out.println("不对：没有要搬的、还不知道速度的时候，该是 null");
        }
        if (!Meter.dub(54).equals("1") || !Meter.dub(81).equals("1.5") || !Meter.dub(0).equals("0") || !Meter.dub(12420).equals("230") || !Meter.dub(100).equals("1.9")) {
            bad++;
            System.out.println("不对：dub 算错了");
        }
        System.out.println(bad == 0 ? "全部通过，查了 " + (t.length + 8) + " 处" : "有 " + bad + " 处不对");
        if (bad > 0) System.exit(1);
    }
}
