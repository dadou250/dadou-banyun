package dadou.banyun;

import dadou.banyun.core.Veil;

/** 录制模式：坐标一个都不能漏，平常的数字尽量别盖。 */
public final class VeilTest {
    private static int bad, all;

    private static void check(boolean ok, String what) {
        all++;
        if (ok) return;
        bad++;
        System.out.println("不对：" + what);
    }

    public static void main(String[] args) {
        // 这些里面的坐标都要盖住：盖完以后不能再有两位以上的数字
        String[] hide = {"10480, -2600", "1　甲　10480, -2600　离你", "箱子 100004 64 -3 先跳过", "在 (-12, 70, 1999)", "活板门在 -50000 70 2000，开着", "（1.5, 64.0, -2.25）", "x 100 y 64 z -200", "X: 10283 Y: 80 Z: -2713",
            "x=10200 z=-2800", "去 10300 -2500", "比如 1200 -3400", "主世界 82437, 92, -21829", "在这边是 1310，-325", "走不到 10300, 97, -2532：宽 9", "10300, 97, -2532　｜　10308, 97, -2538", "人在地狱，10330, 81, -2760，血 20",
            "牌子上写着 base at 123456 -654321", "-88 -1200", "第 2 段：去 10200, -2800，离这里 30 格", "Z-2713", "0, 64, 5"};
        for (String s : hide) {
            String m = Veil.hide(s);
            check(m.contains(Veil.BLOCK), "没盖：" + s);
            // 剩下的数字里，不能有哪个还是原来坐标里的（三位以上的）
            java.util.regex.Matcher q = java.util.regex.Pattern.compile("\\d{3,}").matcher(m);
            check(!q.find(), "没盖干净：" + s + " → " + m);
        }
        // 这些不是坐标，不该动
        String[] keep = {"搬了 620 盒，跑完 10 趟，每小时 1200 盒", "死的时候掉了 36 盒，捡回来 30 盒", "连着 3 次去目标基地都碰到人，躲 10 分钟", "第 3/5 段", "还剩大约 1234 盒，预计 23:40 搬完（还要 2 小时 10 分钟）",
            "血 20，烟花 205", "离出生点 5000 格以内不记", "这一段还有 1200 格，大约 3 分钟", "2015 年以前的老牌子", "Singularity 197", "一共搬过 12420 盒，也就是 230 个 dub", "02:18 到 02:24", "每 60 分钟报一次", "没有数字的一句话",
            "1　手机装一个 ntfy", "第 12 趟　620 盒　1500 盒/时", "看过 297 区块", "max 10", "宽 9，头顶空 11"};
        for (String s : keep) check(Veil.hide(s).equals(s), "不该盖：" + s + " → " + Veil.hide(s));
        // 开关：没开的时候一个字都不动
        Veil.set(false);
        check(Veil.mask("10480, -2600").equals("10480, -2600") && !Veil.on(), "没开录制不该盖");
        Veil.set(true);
        check(Veil.mask("10480, -2600").equals(Veil.BLOCK) && Veil.mask("10480, -2600").equals(Veil.BLOCK) && Veil.on(), "开了录制该盖");
        check(Veil.mask(null) == null && Veil.mask("").isEmpty(), "空的不能出错");
        Veil.set(false);
        check(Veil.mask("10480, -2600").equals("10480, -2600"), "关了以后要恢复");
        System.out.println(bad == 0 ? "全部通过，查了 " + all + " 处" : "有 " + bad + " 处不对");
        if (bad > 0) System.exit(1);
    }
}
