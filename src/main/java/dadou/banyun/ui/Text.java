package dadou.banyun.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/** 中文排版：按宽度折行。英文单词不从中间断开，标点不放在行首。 */
public final class Text {
    private static final String NO_START = "，。、；：？！）」』】》…,.;:?!)]}%”’";
    private static final String NO_END = "（「『【《([{“‘";

    private Text() {
    }

    /** @param width 算一段文字有多宽 */
    public static List<String> wrap(String text, int max, ToIntFunction<String> width) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            int used = 0;
            for (String token : tokens(para)) {
                int w = width.applyAsInt(token);
                if (used + w > max && !line.isEmpty()) {
                    out.add(line.toString().stripTrailing());
                    line.setLength(0);
                    used = 0;
                    if (token.isBlank()) continue;
                }
                // 单个词比一整行还宽：硬拆
                while (w > max && token.length() > 1) {
                    int n = 1;
                    while (n < token.length() && width.applyAsInt(token.substring(0, n + 1)) <= max) n++;
                    out.add(token.substring(0, n));
                    token = token.substring(n);
                    w = width.applyAsInt(token);
                }
                line.append(token);
                used += w;
            }
            out.add(line.toString().stripTrailing());
        }
        return out;
    }

    /** 拆成不能再断开的小块。 */
    static List<String> tokens(String s) {
        List<String> l = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            String ch = new String(Character.toChars(c));
            i += ch.length();
            boolean glue = !b.isEmpty() && (NO_START.contains(ch) || NO_END.indexOf(b.charAt(b.length() - 1)) >= 0 || word(c) && word(b.codePointBefore(b.length())));
            if (!glue && !b.isEmpty()) {
                l.add(b.toString());
                b.setLength(0);
            }
            b.append(ch);
        }
        if (!b.isEmpty()) l.add(b.toString());
        return l;
    }

    private static boolean word(int c) {
        return c < 0x2000 && c > ' ';
    }
}
