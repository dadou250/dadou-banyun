package dadou.banyun.ui;

import dadou.banyun.core.Veil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * 画字专用。自带两种字：正文用思源黑体，标题和数字用像素字，都按屏幕的真实像素画，所以很清楚。
 * 自带的字读不到、或者里面没有某个字（比如牌子上的生僻字），就改用游戏自己的字。
 *
 * 还管着不让画面卡住。一个字第一次出现时，游戏要现做字形、再传给显卡；一页有几百个不同的字，
 * 挤在一帧里做完，画面就会停住。所以：
 *   1. 排版时不去碰字形，每个字多宽是事先记在文件里的
 *   2. 没见过的字分摊开来做：平时每刻做一点点，画的时候每帧也只放几个新字，剩下的下一帧接着画
 *   3. 每帧放几个新字，看上一帧实际花了多久来定。别的模组换过游戏字体的话，画一个新字可能要几十毫秒
 *   4. 排好的行都记着，下一帧直接拿来用
 */
public final class Ink {
    private static final String ID = "dadou-banyun";
    /** 每帧、每刻最多花多久做新字。 */
    private static final long BUDGET = 1_500_000;
    /** 放了新字的那一帧比平时慢了多少纳秒：超过 SLOW 就少放几个，不到 QUICK 就多放几个。 */
    private static final long SLOW = 30_000_000, QUICK = 8_000_000;
    /** 做一个字超过这么多毫秒就算很慢，只在人站着不动的时候才提前做。 */
    private static final double PRICEY = 5;
    /** 一帧最多放几个新字。 */
    private static final int MOST = 60;
    /** 几乎全透明的黑色，用来悄悄画。 */
    private static final int GHOST = 0x05000000;

    // ------------------------------------------------------------------ 字

    /** 自带的字体。每个字多宽从 jar 里的小文件读，0 就是里面没有这个字。 */
    private enum Font {
        /** 正文：思源黑体。 */
        UI("ui", 0.88),
        /** 标题和数字：缝合像素字，大小只能是 12 的倍数。 */
        PX("px", 10 / 12.0);

        final String file;
        /** 一行字的顶到基线，占字高的几成。 */
        final double drop;
        final short[] wide = new short[1 << 16];
        int em = 1000;

        Font(String file, double drop) {
            this.file = file;
            this.drop = drop;
            try (InputStream in = Ink.class.getResourceAsStream("/" + ID + "/" + file + ".width")) {
                if (in == null) return;
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                em = Integer.parseInt(r.readLine().strip());
                for (String s; (s = r.readLine()) != null; ) {
                    int cut = s.indexOf(' ');
                    if (cut < 0) continue;
                    short w = Short.parseShort(s.substring(0, cut));
                    for (int i = cut + 1; i < s.length(); i++) wide[s.charAt(i)] = w;
                }
            } catch (IOException | RuntimeException e) {
                java.util.Arrays.fill(wide, (short) 0);
            }
        }
    }

    /** 一种字：哪个字体、多大。 */
    public static final class Face {
        /** null 就是游戏自己的字。 */
        private final Font font;
        /** 字高，屏幕像素。 */
        public final int px;
        private final Style style;
        private final int drop;
        /** 这种字真的能用。每次打开面板都会再确认一下。 */
        private boolean good;
        private boolean asked;
        /** 字形做好了的、真正画出来过的、排着队的。 */
        private final BitSet made = new BitSet(), shown = new BitSet(), queued = new BitSet();

        private Face(Font font, int px) {
            this.font = font;
            this.px = px;
            this.style = font == null ? Style.EMPTY : Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath(ID, font.file + px)));
            this.drop = font == null ? 7 : (int) Math.round(font.drop * px);
        }

        /** 这个字自带的字体里有没有。 */
        private boolean has(char c) {
            return font != null && good() && font.wide[c] != 0;
        }

        private boolean good() {
            if (plain) return false;
            if (!asked) {
                asked = true;
                good = works();
            }
            return good;
        }

        /** 量一个「中」，宽度正好等于字高，就说明这个字体真的装上了。 */
        private boolean works() {
            if (font == null || font.wide['中'] == 0) return false;
            int want = Math.round((float) font.wide['中'] * px / font.em);
            return Math.abs(mc.font.width(seq("中")) - want) <= 1;
        }

        private FormattedCharSequence seq(String s) {
            return font == null ? Component.literal(s).getVisualOrderText() : Component.literal(s).withStyle(style).getVisualOrderText();
        }

        /** 用游戏自己的字代替时，放大几倍。 */
        private int zoom() {
            return Math.max(1, Math.round(px / 8f));
        }

        private void forget() {
            asked = false;
            made.clear();
            shown.clear();
            queued.clear();
        }
    }

    /** 你选了不用自带的字。 */
    private static boolean plain;

    /** 用不用游戏原来的字。换了就返回 true，字形要重新准备。 */
    public static boolean plain(boolean on) {
        if (plain == on) return false;
        plain = on;
        return true;
    }

    private static final Map<Integer, Face> faces = new HashMap<>();
    /** 游戏自己的字。 */
    private static final Face GAME = new Face(null, 8);

    /** 正文字，px 是字高。 */
    static Face ui(int px) {
        return faces.computeIfAbsent(px, k -> new Face(Font.UI, px));
    }

    /** 像素字，px 要是 12 的倍数。 */
    static Face pixel(int px) {
        return faces.computeIfAbsent(-px, k -> new Face(Font.PX, px));
    }

    /** 自带的字体能不能用。 */
    public static boolean own() {
        return Size.now().body.good();
    }

    // ------------------------------------------------------------------ 排好的一行

    /** 一段用同一种字的字。 */
    private record Run(FormattedCharSequence seq, boolean own, int x) {
    }

    /** 排好的一行字。 */
    public static final class Line {
        final Face face;
        final String text;
        private List<Run> runs;
        private boolean ready;

        private Line(Face face, String text) {
            this.face = face;
            this.text = text;
        }

        private List<Run> runs() {
            if (runs != null) return runs;
            List<Run> l = new ArrayList<>();
            double x = 0;
            for (int i = 0, n; i < text.length(); i = n) {
                boolean own = face.has(text.charAt(i));
                n = i + 1;
                while (n < text.length() && face.has(text.charAt(n)) == own) n++;
                String s = text.substring(i, n);
                l.add(new Run((own ? face : GAME).seq(s), own, (int) Math.round(x)));
                x += wide(face, s);
            }
            return runs = List.copyOf(l);
        }
    }

    private record Want(Face face, char c) {
    }

    /** 等着做字形的，和做好了但还没真正画过的。 */
    private static final ArrayDeque<Want> queue = new ArrayDeque<>(), unseen = new ArrayDeque<>();
    /** Meteor 菜单里也会出现的字。那边的字大小不一样，要多画一次。 */
    private static final BitSet menu = new BitSet();

    private static final Map<String, List<Line>> wrapped = keep(800);
    private static final Map<String, Line> single = keep(500);
    /** 游戏自己的字：英文多宽、汉字多宽。 */
    private static final int[] ascii = new int[128];
    private static int broad;

    private static long rest = System.nanoTime();
    private static long spent;
    private static int count;

    private static long until;
    private static boolean first;
    /** 一帧能放几个新字、这一帧还剩几个。 */
    private static int allow = 3, room = 3;
    /** 面板这一帧放了几个、上一帧放了几个，上一帧悄悄画了几个。 */
    private static int drew, before, ghosts;
    /** 这一帧还有字等着画，份额不够。 */
    private static boolean hungry;
    /** 人站着没动，卡一下也看不出来。 */
    private static boolean still;
    /** 悄悄画的时候发现过很慢。之后一次只画一个，而且只在人站着没动的时候画。 */
    private static boolean pricey;
    /** 上一帧是什么时候、平时一帧多久、什么时候可以再悄悄画。 */
    private static long last, usual = 16_000_000, calm;
    private static long drawSpent;
    private static int drawn;

    private Ink() {
    }

    private static <V> Map<String, V> keep(int max) {
        return new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> e) {
                return size() > max;
            }
        };
    }

    // ------------------------------------------------------------------ 量宽度、排版

    /** 打开面板时再确认一下。和上次不一样说明字体换过了，做好的字形也都作废，从头来。 */
    public static void remeasure() {
        int now = mc.font.width("中"), a = mc.font.width("A") + 1;
        boolean changed = broad != 0 && broad != now || ascii['A'] != 0 && ascii['A'] != a;
        for (Face f : faces.values()) changed |= f.asked && f.good != f.works();
        if (changed) forget();
        broad = now;
        ascii['A'] = a;
    }

    /** 游戏自己的字里，一个字多宽。汉字和全角符号都按「中」的宽度算，不会触发做字形。 */
    private static int plain(char c) {
        if (c < 128) {
            if (ascii[c] == 0) ascii[c] = mc.font.width(String.valueOf(c)) + 1;
            return ascii[c] - 1;
        }
        if (broad == 0) broad = mc.font.width("中");
        return broad;
    }

    private static double wide(Face f, String s) {
        double w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            w += f.has(c) ? Math.round((float) f.font.wide[c] * f.px / f.font.em) : plain(c) * (f.font == null ? 1 : f.zoom());
        }
        return w;
    }

    /** 一段文字有多宽，屏幕像素。 */
    public static int width(Face f, String s) {
        return (int) Math.ceil(wide(f, Veil.mask(s)));
    }

    private static String key(Face f, String s) {
        return (f.font == Font.PX ? -f.px : f.px) + ":" + s;
    }

    public static List<Line> wrap(Face f, String raw, int width) {
        // 录制的时候，坐标在这里就盖掉了：先盖再量、再换行，排出来才不会乱
        String s = Veil.mask(raw);
        return wrapped.computeIfAbsent(width + ":" + key(f, s), k -> {
            List<Line> l = new ArrayList<>();
            for (String t : Text.wrap(s, width, q -> width(f, q))) l.add(new Line(f, t));
            return List.copyOf(l);
        });
    }

    // ------------------------------------------------------------------ 提前准备

    private static boolean skip(Face f, char c) {
        return c <= ' ' || f.font == null && c < 128;
    }

    /** 排队准备这些字。 */
    public static void prepare(Face f, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            Face q = f.has(c) ? f : GAME;
            if (skip(q, c) || q.made.get(c) || q.queued.get(c)) continue;
            q.queued.set(c);
            queue.add(new Want(q, c));
        }
    }

    /**
     * 每刻一次：做几个排队的字。
     *
     * @param playing 正在游戏里玩。这时最多占用十分之一的时间，做得特别慢的话，等人站着不动了再做
     */
    public static void tick(boolean playing) {
        long now = System.nanoTime();
        if (queue.isEmpty() || playing && (now - rest < 0 || !still && cost() > PRICEY)) return;
        do {
            Want w = queue.poll();
            make(w.face, w.c);
        } while (!queue.isEmpty() && System.nanoTime() - now < BUDGET);
        long end = System.nanoTime();
        rest = end + (end - now) * 9;
    }

    /** 这些字在 Meteor 菜单里也会出现。 */
    public static void menu(String s) {
        prepare(GAME, s);
        for (int i = 0; i < s.length(); i++) menu.set(s.charAt(i));
    }

    /** 还有几个字没做字形。 */
    public static int waiting() {
        return queue.size();
    }

    /** 还有几个字没准备好：没做字形的，加上做了但没画过的。 */
    public static int left() {
        return queue.size() + unseen.size();
    }

    /** 字形全部作废，从头来。 */
    public static void forget() {
        for (Face f : faces.values()) f.forget();
        GAME.forget();
        queue.clear();
        unseen.clear();
        wrapped.clear();
        single.clear();
        java.util.Arrays.fill(ascii, 0);
        broad = 0;
    }

    private static void make(Face f, char c) {
        if (f.made.get(c)) return;
        long since = System.nanoTime();
        if (f.font == null) mc.font.width(String.valueOf(c));
        else mc.font.width(f.seq(String.valueOf(c)));
        spent += System.nanoTime() - since;
        count++;
        f.made.set(c);
        if (!f.shown.get(c)) unseen.add(new Want(f, c));
    }

    /** 做过多少个字。 */
    public static int count() {
        return count;
    }

    /** 做一个字平均要多少毫秒。 */
    public static double cost() {
        return count == 0 ? 0 : spent / 1e6 / count;
    }

    /** 最近两帧里放了几个从没画过的字。 */
    public static int fresh() {
        return drew + before + ghosts;
    }

    /** 第一次把一个字画出来，平均让那一帧慢了多少毫秒。 */
    public static double drawCost() {
        return drawn == 0 ? 0 : drawSpent / 1e6 / drawn;
    }

    // ------------------------------------------------------------------ 画

    /**
     * 每一帧一次，插件没开也要叫：看上一帧放的新字让游戏慢了多少，定下接下来一帧放几个。
     * 面板不缺份额的时候，再悄悄画几个还没画过的字。有的模组要到真正画出来时才做字形，光量宽度没用。
     *
     * @param idle 人站着没动。画得很慢的话，只在这种时候悄悄画
     */
    public static void frame(GuiGraphicsExtractor g, boolean idle) {
        long now = System.nanoTime(), gap = now - last;
        boolean start = last == 0;
        last = now;
        still = idle;
        // 面板是在这之前排好、在这之后才真正画的，所以它两帧放的都要算上
        int fresh = fresh();
        drawn += drew + ghosts;
        if (start) usual = 16_000_000;
        else if (fresh == 0) {
            if (gap < 250_000_000) usual += (gap - usual) / 16;
        } else {
            long extra = Math.clamp(gap - usual, 0, 2_000_000_000L); // 换世界时会隔很久，那不是画字造成的
            drawSpent += extra;
            if (extra > SLOW) allow = Math.max(1, allow / 4);
            else if (extra < QUICK) allow = Math.min(MOST, allow * 3 / 2 + 1);
            if (ghosts > 0) pricey |= extra / 1e6 / ghosts > PRICEY;
            calm = Math.max(calm, now + extra * 9); // 悄悄画的时候，最多占用十分之一的时间
        }
        before = drew;
        drew = ghosts = 0;
        boolean wait = hungry || now < calm || pricey && !still;
        hungry = false;
        refill(now);
        if (wait) return;
        float k = Math.max(2, mc.getWindow().getGuiScale());
        for (int n = pricey ? 1 : Math.max(1, allow / 2); n > 0 && !unseen.isEmpty(); ) {
            Want w = unseen.poll();
            if (w.face.shown.get(w.c)) continue;
            if (w.face.font != null) ghost(g, w, 1f / Math.max(1, mc.getWindow().getGuiScale()));
            else {
                ghost(g, w, k);
                if (k != 2 && menu.get(w.c)) ghost(g, w, 2);
            }
            w.face.shown.set(w.c);
            ghosts++;
            n--;
        }
    }

    /** 在屏幕角上画一个几乎全透明的字，大小和真正用的时候一样。 */
    private static void ghost(GuiGraphicsExtractor g, Want w, float scale) {
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        g.text(mc.font, w.face.seq(String.valueOf(w.c)), 1, 1, GHOST, false);
        g.pose().popMatrix();
    }

    private static void refill(long now) {
        until = now + BUDGET;
        first = true;
        room = allow;
    }

    /** 面板、窗口、状态栏每次开画前叫一下。份额一般每帧已经发过了，这里只防着上面那一步没跑到。 */
    static void begin() {
        long now = System.nanoTime();
        if (now - last > 250_000_000) refill(now);
    }

    /** 这一行现在能画到第几个字。新字的份额用完了，剩下的等下一帧。 */
    private static int admit(Face f, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            Face q = f.has(c) ? f : GAME;
            if (skip(q, c) || q.shown.get(c)) continue;
            if (room <= 0 || !q.made.get(c) && !first && System.nanoTime() > until) {
                hungry = true;
                return i;
            }
            q.shown.set(c);
            if (!q.made.get(c)) {
                first = false;
                make(q, c);
            }
            room--;
            drew++;
        }
        return s.length();
    }

    /** 坐标是屏幕像素，y 是字的顶。要在 Brush 摆好的比例下叫。 */
    static void text(GuiGraphicsExtractor g, Line l, int x, int y, int color) {
        if (!l.ready) {
            int n = admit(l.face, l.text);
            if (n < l.text.length()) {
                if (n > 0) put(g, new Line(l.face, l.text.substring(0, n)), x, y, color);
                return;
            }
            l.ready = true;
        }
        put(g, l, x, y, color);
    }

    private static void put(GuiGraphicsExtractor g, Line l, int x, int y, int color) {
        for (Run r : l.runs()) {
            // 游戏画字时，基线总在给它的坐标往下 7 格
            if (r.own) g.text(mc.font, r.seq, x + r.x, y + l.face.drop - 7, color, false);
            else {
                int k = l.face.zoom();
                g.pose().pushMatrix();
                g.pose().translate(x + r.x, y + l.face.drop - 7 * k);
                g.pose().scale(k, k);
                g.text(mc.font, r.seq, 0, 0, color, false);
                g.pose().popMatrix();
            }
        }
    }

    static void text(GuiGraphicsExtractor g, Face f, String raw, int x, int y, int color) {
        String s = Veil.mask(raw);
        text(g, single.computeIfAbsent(key(f, s), k -> new Line(f, s)), x, y, color);
    }
}
