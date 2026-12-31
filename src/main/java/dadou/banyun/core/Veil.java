package dadou.banyun.core;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 录制模式：录视频、开直播的时候，把这个插件写在屏幕上的坐标都盖住。
 *
 * 不是一处一处去改，而是守在出口：面板、屏幕上的条、画面上的字、聊天栏里插件自己说的话，写出来以前都从这里过一遍，
 * 长得像坐标的数字换成一串黑块。宁可多盖几个不相干的数字，也不能漏掉一个坐标。日志文件里照常写真坐标，那个别人看不到。
 * 只管这个插件自己写的字。F3、小地图、别的端显示的坐标要你自己关。
 */
public final class Veil {
    /** 盖住以后显示成什么。 */
    public static final String BLOCK = "███";

    private static volatile boolean on;
    /** 盖过的句子记下来，同一句话每一帧都要画，不用每次重新找。 */
    private static final Map<String, String> seen = new HashMap<>();

    /** 数字：可以带负号、小数。 */
    private static final String N = "-?\\d+(?:\\.\\d+)?";
    private static final Pattern[] RULES = {
        // 三个数连在一起，中间是逗号、顿号、斜杠或者空格：x y z
        Pattern.compile("[（(]?" + N + "\\s*[,，、/ ]\\s*" + N + "\\s*[,，、/ ]\\s*" + N + "[）)]?"),
        // 两个数，中间是逗号：x, z
        Pattern.compile("[（(]?" + N + "\\s*[,，]\\s*" + N + "[）)]?"),
        // 两个数，中间只有空格：至少三位，或者后一个带负号。「搬了 620 盒」这种中间有字的不算
        Pattern.compile("-?\\d{3,}(?:\\.\\d+)?\\s+-?\\d{3,}(?:\\.\\d+)?|-?\\d{2,}(?:\\.\\d+)?\\s+-\\d{2,}(?:\\.\\d+)?"),
        // 写明了是 x、y、z 的：x=100、Z: -200、x 300
        Pattern.compile("(?<![A-Za-z])[xXyYzZ]\\s*[:=：]?\\s*" + N + "(?![A-Za-z])"),
    };

    private Veil() {
    }

    public static boolean on() {
        return on;
    }

    public static void set(boolean now) {
        if (on == now) return;
        on = now;
        synchronized (seen) {
            seen.clear();
        }
    }

    /** 要写到屏幕上的一句话。没开录制就原样还回去，一点不耽误。 */
    public static String mask(String s) {
        if (!on || s == null || s.length() < 3) return s;
        synchronized (seen) {
            String had = seen.get(s);
            if (had != null) return had;
            String out = hide(s);
            if (seen.size() > 4000) seen.clear();
            seen.put(s, out);
            return out;
        }
    }

    /** 不管开没开，把长得像坐标的都盖住。 */
    public static String hide(String s) {
        // 没有数字的句子里不会有坐标
        boolean digit = false;
        for (int i = 0; i < s.length() && !digit; i++) digit = s.charAt(i) >= '0' && s.charAt(i) <= '9';
        if (!digit) return s;
        String out = s;
        for (Pattern p : RULES) out = p.matcher(out).replaceAll(BLOCK);
        return out;
    }
}
