package dadou.banyun.ui;

import dadou.banyun.hunt.Gate;
import dadou.banyun.hunt.Site;
import dadou.banyun.hunt.Thing;
import dadou.banyun.hunt.Where;
import dadou.banyun.mc.Shot;
import dadou.banyun.ui.Rows.Act;
import dadou.banyun.ui.Rows.Acts;
import dadou.banyun.ui.Rows.Row;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** 狩猎这边专用的几种行：雷达、一条一条的地方、照片、凭什么这么说。 */
final class Cards {
    private Cards() {
    }

    /** 每一样东西用哪个物品当图标。 */
    static Item icon(Thing t) {
        return switch (t) {
            case SHULKER -> Items.SHULKER_BOX;
            case DOUBLE, CHEST -> Items.CHEST;
            case TRAPPED -> Items.TRAPPED_CHEST;
            case BARREL -> Items.BARREL;
            case ENDER -> Items.ENDER_CHEST;
            case HOPPER -> Items.HOPPER;
            case DISPENSER -> Items.DISPENSER;
            case CRAFTER -> Items.CRAFTER;
            case BEACON -> Items.BEACON;
            case ANCHOR -> Items.RESPAWN_ANCHOR;
            case CONDUIT -> Items.CONDUIT;
            case LODESTONE -> Items.LODESTONE;
            case ENCHANT -> Items.ENCHANTING_TABLE;
            case ANVIL -> Items.ANVIL;
            case BED -> Items.BED.pick(DyeColor.RED);
            case BREW -> Items.BREWING_STAND;
            case FURNACE -> Items.FURNACE;
            case TABLE -> Items.CRAFTING_TABLE;
            case REDSTONE -> Items.REDSTONE;
            case RAIL -> Items.POWERED_RAIL;
            case FARM -> Items.WHEAT;
            case LIGHT -> Items.TORCH;
            case BUILT -> Items.BRICKS;
            case ROAD -> Items.OAK_BOAT;
            case SIGN, OLD_SIGN -> Items.OAK_SIGN;
            case MAP -> Items.FILLED_MAP;
            case FRAME -> Items.ITEM_FRAME;
            case STAND -> Items.ARMOR_STAND;
            case PAINTING -> Items.PAINTING;
            case BANNER -> Items.BANNER.pick(DyeColor.WHITE);
            case HEAD -> Items.SKELETON_SKULL;
            case VILLAGER -> Items.EMERALD;
            case NAMED -> Items.NAME_TAG;
            case TAMED -> Items.BONE;
            case STRAY -> Items.COMPASS;
            case GEARED -> Items.DIAMOND_SWORD;
            case PENNED -> Items.LEAD;
            case LOADED -> Items.SADDLE;
            case CART -> Items.CHEST_MINECART;
            case PUMPKIN -> Items.CARVED_PUMPKIN;
            case GATE -> Items.ENDER_EYE;
            case GHOST -> Items.OBSIDIAN;
            case HALF -> Items.CRYING_OBSIDIAN;
            case TURNED -> Items.OAK_LOG;
            case LEAVES -> Items.OAK_LEAVES;
        };
    }

    static int color(Site s) {
        return s.state == Site.State.EMPTY ? Look.LEVEL[0] : Look.LEVEL[s.level().ordinal()];
    }

    /** 图标只能是 16 的倍数，画出来才不糊。 */
    private static int icon(Size z, double em) {
        return Math.max(16, Math.round(z.em(em) / 16f) * 16);
    }

    // ------------------------------------------------------------------ 雷达

    /** 雷达上要画的东西，几刻算一次，画的时候直接用。 */
    static final class Sweep {
        /** 半径几个区块。 */
        static final int R = 12;
        /** 每一格的颜色，0 是还没看过。 */
        final int[][] cell = new int[R * 2 + 1][R * 2 + 1];
        final String[][] tip = new String[R * 2 + 1][R * 2 + 1];
        /** 地方：在第几格、是哪一条。 */
        final List<Dot> dots = new ArrayList<>();
        int facing;
        boolean on;
    }

    /** @param out 在雷达外面，只在边上指个方向 */
    record Dot(int u, int v, Site site, boolean out) {
    }

    /**
     * 左边雷达，右边现在怎么样。
     *
     * @param title 右边最大的那句话
     * @param pick  点了雷达上的一个地方
     */
    static Row radar(Sweep s, String title, int color, String sub, List<Act> acts, List<Rows.Fact> facts, Consumer<Site> pick) {
        return new Row() {
            private final Acts buttons = new Acts(acts);
            private List<Ink.Line> big = List.of(), small = List.of();
            private int c, n;

            @Override
            void layout() {
                n = Sweep.R * 2 + 1;
                c = Math.max(3, Math.min(z.em(21), width * 44 / 100) / n);
                int w = width - left();
                big = Ink.wrap(z.head, title, w);
                small = Ink.wrap(z.body, sub, w);
                buttons.layout(z, w);
                height = Math.max(side() + z.em(3.2), top() + buttons.height + z.em(1.4) + facts() + legend()) + z.em(0.8);
            }

            private int side() {
                return c * n;
            }

            private int left() {
                return side() + z.em(2.2);
            }

            private int top() {
                return z.em(0.9) + big.size() * (z.head.px + z.em(0.35)) + small.size() * z.line() + z.em(0.7);
            }

            private int facts() {
                return (facts.size() + 1) / 2 * (z.head.px + z.line() + z.em(0.6));
            }

            private int legend() {
                return z.smallLine() * 2 + z.em(0.6);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int rx = x + z.em(0.6), ry = y + z.em(1.5);
                b.box(x, y, side() + z.em(1.2), height - z.em(0.8), z.cut * 2, b.k.raised);
                b.center(z.small, "北", rx, y + z.em(0.25), side(), z.em(1.2), b.k.soft);
                int mid = Sweep.R, r2 = mid * mid + mid;
                String tip = "";
                for (int v = 0; v < n; v++) for (int u = 0, k; u < n; u = k) {
                    k = u + 1;
                    if (out(u, v, mid, r2)) continue;
                    int q = paint(b.k, u, v, mid);
                    while (k < n && !out(k, v, mid, r2) && paint(b.k, k, v, mid) == q) k++;
                    b.fill(rx + u * c, ry + v * c, (k - u) * c, c, q);
                }
                int mu = b.mx < rx ? -1 : (b.mx - rx) / c, mv = b.my < ry ? -1 : (b.my - ry) / c;
                if (mu >= 0 && mv >= 0 && mu < n && mv < n && b.mx >= 0 && !out(mu, mv, mid, r2)) {
                    b.fill(rx + mu * c, ry + mv * c, c, c, 0x50FFFFFF);
                    if (s.tip[mu][mv] != null) tip = s.tip[mu][mv];
                }
                for (Dot d : s.dots) {
                    int q = Math.max(1, c / 4), w = Brush.wide(Brush.DOT, q), dx = rx + d.u * c + c / 2 - w / 2, dy = ry + d.v * c + c / 2 - w / 2;
                    boolean hot = b.mx >= 0 && Math.abs(b.mx - dx - w / 2) <= c && Math.abs(b.my - dy - w / 2) <= c;
                    int l = color(d.site);
                    b.icon(Brush.DOT, dx - q, dy - q, q + Math.max(1, q / 2), b.k.ground | 0xFF000000);
                    b.icon(Brush.DOT, dx, dy, q, hot ? 0xFFFFFFFF : l);
                    if (hot) tip = d.site.title() + "，" + d.site.score() + " 分";
                }
                String[] a = Brush.ARROW[s.facing];
                int q = Math.max(1, c / 5);
                b.icon(a, rx + mid * c + (c - Brush.wide(a, q)) / 2, ry + mid * c + (c - Brush.high(a, q)) / 2, q, 0xFFFFFFFF);
                b.center(z.small, tip.isEmpty() ? "一格是一个区块，亮的是看过的" : tip, rx, ry + side() + z.em(0.1), side(), z.em(1.4), tip.isEmpty() ? b.k.soft : b.k.ink);

                int tx = x + left(), ty = y + z.em(0.9), step = z.head.px + z.em(0.35), m = z.em(0.75);
                b.fill(tx, ty + (step - m) / 2, m, m, color);
                b.lines(big, tx + z.em(1.4), ty, step, b.k.ink);
                ty += big.size() * step;
                b.lines(small, tx, ty, z.line(), b.k.soft);
                buttons.draw(b, tx, y + top());
                ty = y + top() + buttons.height + z.em(1.2);
                int cw = (width - left()) / 2;
                for (int i = 0; i < facts.size(); i++) {
                    int fx = tx + i % 2 * cw, fy = ty + i / 2 * (z.head.px + z.line() + z.em(0.6));
                    b.text(z.head, facts.get(i).number(), fx, fy, b.k.accent);
                    b.mid(z.body, facts.get(i).unit(), fx, fy + z.head.px, z.line(), b.k.soft);
                }
                ty = y + height - z.em(0.8) - legend() + z.em(0.3);
                String[] names = {"基地", "可疑", "零碎", "天然建筑"};
                int[] cs = {Look.LEVEL[2], Look.LEVEL[1], Look.LEVEL[0], LAND};
                for (int i = 0, fx = tx; i < 4; i++) {
                    int o = z.em(0.6), w = o + z.em(0.4) + Ink.width(z.small, names[i]) + z.em(1);
                    if (fx + w > x + width) {
                        fx = tx;
                        ty += z.smallLine();
                    }
                    b.fill(fx, ty + (z.smallLine() - o) / 2, o, o, cs[i]);
                    b.mid(z.small, names[i], fx + o + z.em(0.4), ty, z.smallLine(), b.k.soft);
                    fx += w;
                }
            }

            private boolean out(int u, int v, int mid, int r2) {
                return (u - mid) * (u - mid) + (v - mid) * (v - mid) > r2;
            }

            private int paint(Look k, int u, int v, int mid) {
                int q = s.cell[u][v];
                if (q == 0) q = 0xFF10140E;
                // 三圈淡淡的线，看得出远近
                double d = Math.sqrt((u - mid) * (u - mid) + (v - mid) * (v - mid));
                return Math.abs(d - mid / 3.0) < 0.5 || Math.abs(d - mid * 2 / 3.0) < 0.5 || d > mid - 0.5 ? Look.mix(q, k.soft, 0.16) : q;
            }

            @Override
            boolean click(int mx, int my) {
                if (buttons.click(mx - left(), my - top())) return true;
                int rx = z.em(0.6), ry = z.em(1.5);
                for (Dot d : s.dots)
                    if (Math.abs(mx - rx - d.u * c - c / 2) <= c && Math.abs(my - ry - d.v * c - c / 2) <= c) {
                        pick.accept(d.site);
                        return true;
                    }
                return false;
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.head, title + "0123456789");
                to.accept(z.body, sub);
                to.accept(z.small, "北一格是一个区块，亮的是看过的基地可疑零碎大天然建筑分");
                for (Rows.Fact f : facts) to.accept(z.body, f.unit());
                for (Thing t : Thing.ALL) to.accept(z.small, t.label);
                buttons.words(z, to);
            }
        };
    }

    /** 雷达上天然建筑的颜色。 */
    static final int LAND = 0xFF4F6F86;

    // ------------------------------------------------------------------ 一条地方

    /** 那里有什么：图标加数字，一个挨一个，放不下就不画了。鼠标放上去写着是什么。 */
    private static void chips(Brush b, Site s, int x, int y, int w, int icon) {
        Size z = b.z;
        int cx = x, at = 0;
        String tip = null;
        for (Map.Entry<Thing, Integer> e : s.best()) {
            String n = String.valueOf(e.getValue());
            int cw = icon + z.em(0.25) + Ink.width(z.body, n) + z.em(0.9);
            if (cx + cw - z.em(0.9) > x + w) break;
            b.item(icon(e.getKey()), cx, y, icon);
            b.mid(z.body, n, cx + icon + z.em(0.25), y, icon, b.k.ink);
            if (b.over(cx, y, cw, icon)) {
                tip = e.getKey().label + " " + n;
                at = cx;
            }
            cx += cw;
        }
        if (tip == null) return;
        int tw = Ink.width(z.small, tip) + z.em(0.9), th = z.smallLine() + z.em(0.2);
        at = Math.min(at, x + w - tw);
        b.plate(at, y - th - z.em(0.15), tw, th, z.cut, b.k.accent, b.k.ground | 0xFF000000);
        b.mid(z.small, tip, at + z.em(0.45), y - th - z.em(0.15), th, b.k.ink);
    }

    /**
     * 一条地方：左边照片，中间写着是什么、在哪、有什么，点一下看详细的。
     *
     * @param where 离这里多远；不在这个世界就是空的
     */
    static Row site(Site s, String where, Function<String, Shot.Picture> pictures, Runnable open) {
        return new Row() {
            private int icon;

            @Override
            void layout() {
                icon = icon(z, 1.15);
                height = body() + z.em(0.5);
            }

            private int body() {
                return z.em(0.55) + z.line() + z.smallLine() + z.em(0.2) + Math.max(icon, z.line()) + z.em(0.55);
            }

            private int photo() {
                return body() * 16 / 9;
            }

            @Override
            void draw(Brush b, int x, int y) {
                boolean hover = b.over(x, y, width, body());
                int c = color(s), h = body(), pw = photo();
                b.box(x, y, width, h, z.cut * 2, hover ? b.k.line : b.k.raised);
                frame(b, s, pictures, x, y, pw, h);
                int tx = x + pw + z.em(0.9), ty = y + z.em(0.55), right = x + width - z.em(0.9);
                b.mid(z.body, s.title(), tx, ty, z.line(), b.k.ink);
                String score = s.score() + " 分";
                int sx = tx + Ink.width(z.body, s.title()) + z.em(0.8);
                b.mid(z.body, score, sx, ty, z.line(), c);
                String tag = s.state.label;
                b.mid(z.small, tag, right - Ink.width(z.small, tag), ty, z.line(), s.state == Site.State.NEW ? b.k.accent : b.k.soft);
                ty += z.line();
                String at = Gate.title(s.dim) + "　" + s.x() + ", " + s.z() + (where.isEmpty() ? "" : "　" + where), ago = Where.ago(System.currentTimeMillis() - s.found);
                b.mid(z.small, at, tx, ty, z.smallLine(), b.k.soft);
                int aw = Ink.width(z.small, ago);
                if (tx + Ink.width(z.small, at) + z.em(1) < right - aw) b.mid(z.small, ago, right - aw, ty, z.smallLine(), Look.mix(b.k.soft, b.k.ground | 0xFF000000, 0.35));
                ty += z.smallLine() + z.em(0.2);
                chips(b, s, tx, ty, right - tx, icon);
            }

            @Override
            boolean click(int mx, int my) {
                if (my >= body()) return false;
                open.run();
                return true;
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, s.title() + "分0123456789");
                to.accept(z.small, Gate.title(s.dim) + where + s.state.label + "刚刚分钟小时天前");
            }
        };
    }

    /** 照片。还没拍的话画一块带图标的底，颜色跟着是哪个世界走。 */
    private static void frame(Brush b, Site s, Function<String, Shot.Picture> pictures, int x, int y, int w, int h) {
        Size z = b.z;
        Shot.Picture p = s.pic.isEmpty() ? null : pictures.apply(s.pic);
        int c = color(s);
        if (p != null) b.picture(p, x + z.cut * 2, y + z.cut * 2, w - z.cut * 4, h - z.cut * 4);
        else {
            int back = switch (s.dim) {
                case Gate.NETHER -> 0xFF3A1B18;
                case Gate.END -> 0xFF35304A;
                default -> 0xFF22382A;
            };
            b.fill(x + z.cut * 2, y + z.cut * 2, w - z.cut * 4, h - z.cut * 4, back);
            List<Map.Entry<Thing, Integer>> l = s.best();
            int i = icon(z, h > z.em(8) ? 4 : 2.2);
            if (!l.isEmpty()) b.item(icon(l.get(0).getKey()), x + (w - i) / 2, y + (h - i) / 2, i);
        }
        // 左上角一小条颜色，一眼看出要不要紧
        b.fill(x + z.cut * 2, y + z.cut * 2, z.em(0.35), h - z.cut * 4, c);
    }

    // ------------------------------------------------------------------ 看详细的

    /** 大照片，左下角写着是什么。 */
    static Row photo(Site s, Function<String, Shot.Picture> pictures, String note) {
        return new Row() {
            @Override
            void layout() {
                height = high() + z.em(0.8);
            }

            private int high() {
                return Math.min(width * 9 / 16, z.em(17));
            }

            private int wide() {
                return Math.min(width, high() * 16 / 9);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int h = high(), w = wide();
                b.box(x, y, width, h, z.cut * 2, b.k.raised);
                frame(b, s, pictures, x, y, w, h);
                if (s.pic.isEmpty()) {
                    int nw = Ink.width(z.small, note);
                    b.mid(z.small, note, x + Math.max(z.em(1), (w - nw) / 2), y + h - z.em(2), z.smallLine(), b.k.soft);
                }
                // 照片右边剩下的地方放分数
                int left = x + w + z.em(1.2), room = x + width - left;
                if (room < z.em(6)) return;
                int ty = y + z.em(1);
                b.mid(z.small, "像基地的程度", left, ty, z.smallLine(), b.k.soft);
                ty += z.smallLine() + z.em(0.2);
                b.text(z.head, String.valueOf(s.score()), left, ty, color(s));
                b.mid(z.body, "分", left + Ink.width(z.head, String.valueOf(s.score())) + z.em(0.3), ty, z.head.px, b.k.soft);
                ty += z.head.px + z.em(0.5);
                b.mid(z.body, s.level().label, left, ty, z.line(), b.k.ink);
                ty += z.line() + z.em(0.8);
                for (String t : new String[]{Where.ago(System.currentTimeMillis() - s.found) + "找到", s.by.isEmpty() ? "" : s.by}) {
                    if (t.isEmpty() || Ink.width(z.small, t) > room) continue;
                    b.mid(z.small, t, left, ty, z.smallLine(), b.k.soft);
                    ty += z.smallLine();
                }
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.small, note + "像基地的程度刚刚分钟小时天前找到");
                to.accept(z.head, "0123456789");
                for (Site.Level l : Site.Level.values()) to.accept(z.body, l.label + "分");
            }
        };
    }

    /** 凭什么：一样东西一行，图标、几个、值几分，后面一条横杠。 */
    static Row proof(Site s) {
        return new Row() {
            private int icon;

            @Override
            void layout() {
                icon = icon(z, 1.15);
                height = s.best().size() * step() + z.em(0.4);
            }

            private int step() {
                return Math.max(icon, z.line()) + z.em(0.25);
            }

            @Override
            void draw(Brush b, int x, int y) {
                double most = 1;
                int name = 0, number = 0;
                for (Map.Entry<Thing, Integer> e : s.best()) {
                    most = Math.max(most, e.getKey().worth(e.getValue()));
                    name = Math.max(name, Ink.width(z.body, e.getKey().label));
                    number = Math.max(number, Ink.width(z.body, String.valueOf(e.getValue())));
                }
                int score = Ink.width(z.small, "150 分"), bx = x + z.em(0.4) + icon + z.em(0.6) + name + z.em(1) + number + z.em(1), bw = x + width - z.em(0.8) - score - bx, i = 0;
                for (Map.Entry<Thing, Integer> e : s.best()) {
                    int ty = y + i++ * step(), h = step() - z.em(0.25);
                    double v = e.getKey().worth(e.getValue());
                    b.item(icon(e.getKey()), x + z.em(0.4), ty + (h - icon) / 2, icon);
                    b.mid(z.body, e.getKey().label, x + z.em(0.4) + icon + z.em(0.6), ty, h, b.k.ink);
                    String n = String.valueOf(e.getValue());
                    b.mid(z.body, n, bx - z.em(1) - Ink.width(z.body, n), ty, h, b.k.ink);
                    int t = Math.max(3, z.em(0.5));
                    b.fill(bx, ty + (h - t) / 2, bw, t, b.k.raised);
                    b.fill(bx, ty + (h - t) / 2, Math.max(2, (int) (bw * v / most)), t, color(s));
                    b.mid(z.small, (v < 1 ? "不到 1" : String.valueOf(Math.round(v))) + " 分", bx + bw + z.em(0.5), ty, h, b.k.soft);
                }
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                for (Thing t : Thing.ALL) to.accept(z.body, t.label + "0123456789");
                to.accept(z.small, "不到分0123456789");
            }
        };
    }

    /** 一个功能的开关，前面带图标。 */
    static Row feature(Item item, String label, String what, Rows.Control c) {
        Row r = Rows.setting(label, what, c);
        return new Row() {
            private int icon;

            @Override
            void layout() {
                icon = icon(z, 2.2);
                r.place(z, width - in());
                height = Math.max(r.height, icon + z.em(0.9));
            }

            private int in() {
                return icon(z, 2.2) + z.em(0.8);
            }

            @Override
            void draw(Brush b, int x, int y) {
                b.item(item, x + z.em(0.2), y + (height - z.em(0.9) - icon) / 2, icon);
                r.draw(b, x + in(), y);
            }

            @Override
            boolean click(int mx, int my) {
                return r.click(mx - in(), my);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                r.words(z, to);
            }
        };
    }
}
