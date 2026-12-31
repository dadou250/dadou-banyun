package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 读牌子：写了什么、大概哪年放的、上面有没有坐标。
 *
 * 2b2t 现在是 1.21.4，中间换过几次大版本，每次存牌子的格式都不一样，从格式就能看出是哪一段时间放的：
 * 2015 年 1 月换到 1.8，到 2023 年 8 月离开 1.12，这中间放的牌子，每一行外面都多包了一层空的。
 * 更早的和更晚的长得一样，只能再看木头、颜色、背面有没有字、脚下的地形和写的日期。
 */
public final class Slate {
    public enum Era {
        OLD("2015 年以前的"), LIKELY("像是 2015 年以前的"), MIDDLE("2015 到 2023 年的"), LATE("2023 年 8 月以后的"), NEW("2024 年 3 月以后的"), LAST("2025 年 6 月以后的"), UNSURE("看不出哪年的");

        public final String label;

        Era(String label) {
            this.label = label;
        }
    }

    /**
     * 从游戏里看到的一块牌子。
     *
     * @param lines   正面的字
     * @param back    背面的字
     * @param wrapped 每一行外面多包了一层空的
     * @param wood    这种牌子是哪个版本才有的，普通橡木牌子一直都有，写 UNKNOWN
     * @param painted 染过色、涂过发光墨、打过蜡
     * @param land    脚下这块地是什么时候生成的
     * @param tb      是不是在 2b2t 上。别的服务器换版本的时间不一样，对不上年份
     */
    public record Raw(List<String> lines, List<String> back, boolean wrapped, Age wood, boolean painted, Age land, boolean tb) {
    }

    /** 从方块的名字看这种牌子是哪个版本才有的。 */
    public static Age wood(String block) {
        if (block.startsWith("pale_oak")) return Age.FIFTH;
        if (block.contains("hanging") || block.startsWith("cherry") || block.startsWith("bamboo")) return Age.FOURTH;
        return block.equals("oak_sign") || block.equals("oak_wall_sign") ? Age.UNKNOWN : Age.THIRD;
    }

    public record Read(String text, Era era, List<int[]> spots) {
    }

    /** 从游戏里抄下来的一块牌子：在哪、正反面的字、外面多包了一层没有、是哪个版本才有的木头、有没有染过色。 */
    public record Board(int x, int y, int z, List<String> front, List<String> back, boolean wrapped, Age wood, boolean painted) {
        public Read read(Age land, boolean tb) {
            return Slate.read(new Raw(front, back, wrapped, wood, painted, land, tb));
        }
    }

    private Slate() {
    }

    public static Read read(Raw r) {
        String text = join(r.lines), back = join(r.back);
        if (!back.isEmpty()) text = text.isEmpty() ? back : text + " ／ " + back;
        return new Read(text, era(r, text, !back.isEmpty()), spots(text));
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) {
            // 颜色代码、看不见的字都去掉
            String t = s.replaceAll("§.", "").replaceAll("[\\p{Cntrl}\\p{Co}\\p{Cn}]", "").strip();
            if (t.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(t);
        }
        return b.length() > 200 ? b.substring(0, 200) + "…" : b.toString();
    }

    private static Era era(Raw r, String text, boolean back) {
        int y = year(text);
        if (!r.tb) return y > 0 && y < 2015 ? Era.OLD : Era.UNSURE;
        if (r.wood == Age.FIFTH) return Era.LAST;
        if (r.wood == Age.FOURTH) return Era.NEW;
        if (r.wrapped && r.wood == Age.UNKNOWN) return Era.MIDDLE;
        if (r.land == Age.FIFTH) return Era.LAST;
        if (back || r.land == Age.FOURTH) return Era.NEW; // 1.20 开始背面才能写字
        if (r.wood == Age.THIRD || r.land == Age.THIRD || r.painted) return Era.LATE;
        if (text.isEmpty()) return Era.UNSURE; // 空牌子没有字，看不出外面包没包
        if (y >= 2015) return Era.LATE;
        if (y > 0) return Era.OLD;
        // 地是 2015 到 2023 年生成的，那几年放的牌子外面都会多包一层，没包就是后来放的
        return r.land == Age.SECOND ? Era.LATE : r.land == Age.FIRST ? Era.LIKELY : Era.UNSURE;
    }

    private static final Pattern YEAR = Pattern.compile("(?<![\\d.,-])(20[12]\\d)(?![\\d.,]*\\d)"),
        DAY = Pattern.compile("(?<!\\d)\\d{1,2}[./-]\\d{1,2}[./-](\\d{2}|20\\d{2})(?!\\d)");

    /** 牌子上写的是哪一年。没写返回 0。写了好几个的话看最晚的。 */
    static int year(String s) {
        int y = 0;
        for (Matcher m = YEAR.matcher(s); m.find(); ) y = Math.max(y, Integer.parseInt(m.group(1)));
        for (Matcher m = DAY.matcher(s); m.find(); ) {
            int v = Integer.parseInt(m.group(1));
            if (v < 100) v += 2000;
            if (v >= 2010 && v <= 2029) y = Math.max(y, v);
        }
        return y >= 2010 && y <= 2029 ? y : 0;
    }

    private static final String NUM = "([-−]?\\d{1,3}(?:[,，]\\d{3})+|[-−]?\\d{1,8}(?:\\.\\d{1,3})?)\\s*([kKmM万]?)(?![\\d%])";
    private static final Pattern NUMBER = Pattern.compile("(?<![\\d.A-Za-z:])(?:[xyzXYZ]\\s*[:=：]?\\s*)?" + NUM);
    /** 两个数字之间只能有这些，隔着别的字就不是一组。 */
    private static final Pattern BETWEEN = Pattern.compile("[\\s,，/;；|xyzXYZ:：=()（）~]*");

    /**
     * 牌子上写的坐标，一组两个数：x 和 z。
     *
     * 要两个或者三个数字挨在一起，其中至少一个过百。日期、价钱、单个数字不算。
     */
    static List<int[]> spots(String s) {
        List<int[]> l = new ArrayList<>();
        String t = DAY.matcher(s).replaceAll(" # ");
        List<double[]> run = new ArrayList<>();
        int end = -1;
        for (Matcher m = NUMBER.matcher(t); m.find(); ) {
            if (end >= 0 && !BETWEEN.matcher(t.substring(end, m.start())).matches()) {
                close(run, l);
                run.clear();
            }
            double v = Double.parseDouble(m.group(1).replace('−', '-').replaceAll("[,，]", ""));
            String k = m.group(2).toLowerCase();
            run.add(new double[]{v * (k.equals("k") ? 1000 : k.equals("m") ? 1_000_000 : k.equals("万") ? 10_000 : 1)});
            end = m.end();
        }
        close(run, l);
        return l;
    }

    private static void close(List<double[]> run, List<int[]> to) {
        if (run.size() != 2 && run.size() != 3) return;
        double x = run.get(0)[0], z = run.get(run.size() - 1)[0];
        if (run.size() == 3 && (run.get(1)[0] < -64 || run.get(1)[0] > 320)) return;
        if (Math.max(Math.abs(x), Math.abs(z)) < 100 || Math.max(Math.abs(x), Math.abs(z)) > 30_000_000) return;
        // 「2012 2013」这种是年份
        if (run.size() == 2 && x >= 2010 && x <= 2029 && z >= 0 && z <= 2029) return;
        to.add(new int[]{(int) x, (int) z});
    }
}
