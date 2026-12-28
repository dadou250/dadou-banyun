package dadou.banyun.ui;

import dadou.banyun.core.Qr;
import dadou.banyun.flow.MoverFlow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

/** 面板里的一行行内容。每一行自己会排版、会画、会认点击；坐标都是屏幕像素。 */
final class Rows {
    private Rows() {
    }

    /** 一行内容。点击的坐标是相对这一行左上角的。 */
    abstract static class Row {
        Size z;
        int width, height;

        /** 按给定宽度排好版。 */
        final void place(Size size, int w) {
            z = size;
            width = w;
            layout();
        }

        /** 算出高度。 */
        abstract void layout();

        abstract void draw(Brush b, int x, int y);

        /** 这一行里写了哪些字，提前准备字形用。 */
        abstract void words(Size z, BiConsumer<Ink.Face, String> to);

        boolean click(int mx, int my) {
            return false;
        }
    }

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ------------------------------------------------------------------ 按钮

    enum Kind { MAIN, PLAIN, RISKY }

    /**
     * 一个按钮。
     *
     * @param key 对应的快捷键，写在按钮右边，没有就是空的
     */
    record Act(String label, String key, Kind kind, boolean on, Runnable run) {
        static Act of(String label, Runnable run) {
            return new Act(label, "", Kind.PLAIN, true, run);
        }

        static Act main(String label, Runnable run) {
            return new Act(label, "", Kind.MAIN, true, run);
        }

        static Act risky(String label, Runnable run) {
            return new Act(label, "", Kind.RISKY, true, run);
        }

        Act key(String k) {
            return new Act(label, k, kind, on, run);
        }

        Act when(boolean b) {
            return new Act(label, key, kind, b, run);
        }

        int width(Size z) {
            return Math.max(z.em(5), Ink.width(z.body, label) + z.em(2) + (key.isEmpty() ? 0 : Ink.width(z.small, key) + z.em(0.6)));
        }

        void draw(Brush b, int x, int y, int w, int h) {
            boolean hover = on && b.over(x, y, w, h);
            Look k = b.k;
            int back, ink;
            if (!on) {
                back = Look.mix(k.raised, k.line, 0.25);
                ink = Look.mix(k.soft, k.raised, 0.5);
            } else if (kind == Kind.MAIN) {
                back = hover ? Look.mix(k.accent, 0xFFFFFFFF, 0.35) : k.accent;
                ink = k.dark;
            } else {
                back = hover ? Look.mix(k.line, k.accent, 0.25) : k.line;
                ink = kind == Kind.RISKY ? Look.BAD : k.ink;
            }
            b.box(x, y, w, h, b.z.cut, back);
            int gap = b.z.em(0.6), tw = Ink.width(b.z.body, label), kw = key.isEmpty() ? 0 : Ink.width(b.z.small, key) + gap, tx = x + (w - tw - kw) / 2;
            b.mid(b.z.body, label, tx, y, h, ink);
            if (kw > 0) b.mid(b.z.small, key, tx + tw + gap, y, h, Look.mix(ink, back, 0.4));
        }

        void words(Size z, BiConsumer<Ink.Face, String> to) {
            to.accept(z.body, label);
            if (!key.isEmpty()) to.accept(z.small, key);
        }
    }

    /** 按钮多高。 */
    static int tall(Size z) {
        return z.em(1.9);
    }

    /** 一排按钮，从左往右排，放不下就换行。 */
    static final class Acts {
        private final List<Act> list;
        private final List<int[]> at = new ArrayList<>();
        private Size z;
        int width, height;

        Acts(List<Act> list) {
            this.list = list;
        }

        void layout(Size size, int max) {
            z = size;
            at.clear();
            width = 0;
            int x = 0, y = 0, gap = z.em(0.5);
            for (Act a : list) {
                int w = Math.min(max, a.width(z));
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += tall(z) + gap;
                }
                at.add(new int[]{x, y, w});
                width = Math.max(width, x + w);
                x += w + gap;
            }
            height = list.isEmpty() ? 0 : y + tall(z);
        }

        void draw(Brush b, int x, int y) {
            for (int i = 0; i < at.size(); i++) list.get(i).draw(b, x + at.get(i)[0], y + at.get(i)[1], at.get(i)[2], tall(z));
        }

        boolean click(int mx, int my) {
            for (int i = 0; i < at.size(); i++)
                if (list.get(i).on && in(mx, my, at.get(i)[0], at.get(i)[1], at.get(i)[2], tall(z))) {
                    list.get(i).run.run();
                    return true;
                }
            return false;
        }

        void words(Size size, BiConsumer<Ink.Face, String> to) {
            for (Act a : list) a.words(size, to);
        }
    }

    // ------------------------------------------------------------------ 总览

    /** 最上面一大块：现在怎么样、接下来点哪里。 */
    static Row hero(String title, int color, String sub, List<Act> acts) {
        return new Row() {
            private final Acts buttons = new Acts(acts);
            private List<Ink.Line> big = List.of(), small = List.of();
            /** 窗口太窄，按钮排到文字下面。 */
            private boolean below;
            private int text;

            @Override
            void layout() {
                int pad = z.em(1), room = width - pad * 2 - z.em(1.5);
                buttons.layout(z, width - pad * 2);
                int beside = room - buttons.width - z.em(1);
                below = beside < Math.min(z.em(18), Ink.width(z.head, title));
                int w = below ? room : beside;
                big = Ink.wrap(z.head, title, w);
                small = sub.isEmpty() ? List.of() : Ink.wrap(z.body, sub, w);
                text = big.size() * step() + small.size() * z.line();
                height = pad * 2 + (below ? text + z.em(0.7) + buttons.height : Math.max(text, buttons.height)) + z.em(0.8);
            }

            private int step() {
                return z.head.px + z.em(0.35);
            }

            /** 这一块真正画出来多高，下面留了一点空。 */
            private int body() {
                return height - z.em(0.8);
            }

            private int left() {
                return below ? z.em(1) : width - z.em(1) - buttons.width;
            }

            private int top() {
                return below ? body() - z.em(1) - buttons.height : (body() - buttons.height) / 2;
            }

            @Override
            void draw(Brush b, int x, int y) {
                boolean bad = color == Look.BAD;
                b.box(x, y, width, body(), z.cut * 2, bad ? Look.mix(b.k.raised, Look.BAD, 0.22) : b.k.raised);
                int pad = z.em(1), s = z.em(0.75), tx = x + pad + z.em(1.5), ty = y + (below ? pad : (body() - text) / 2);
                b.fill(x + pad, ty + (step() - s) / 2, s, s, color);
                b.lines(big, tx, ty, step(), b.k.ink);
                b.lines(small, tx, ty + big.size() * step(), z.line(), bad ? b.k.ink : b.k.soft);
                buttons.draw(b, x + left(), y + top());
            }

            @Override
            boolean click(int mx, int my) {
                return buttons.click(mx - left(), my - top());
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.head, title);
                to.accept(z.body, sub);
                buttons.words(z, to);
            }
        };
    }

    /** 一趟要走的六站。 */
    enum Stop {
        LOAD("装货"), PULL("珍珠拉回家"), PEARL("放珍珠"), UNLOAD("卸货"), CHECK("核对"), BACK("自杀回去");

        final String label;

        Stop(String label) {
            this.label = label;
        }

        /** 搬运号正在做的事属于哪一站。看不出来就是 null。 */
        static Stop of(MoverFlow.Phase p) {
            return switch (p) {
                case LOAD, STASH, STRIP, FETCH, BED, STAY -> LOAD;
                case CALL, WAIT -> PULL;
                case SETTLE, EXIT, PEARL, TAKE, THROW -> PEARL;
                case UNLOAD, UNSTASH -> UNLOAD;
                case WATCH, CHECK, AUDIT, HIDE -> CHECK;
                case KILL, RESPAWN -> BACK;
                default -> null;
            };
        }

        /** 从另一个号传来的那句「第 3 趟：放珍珠」里看出是哪一站。 */
        static Stop of(String doing) {
            String s = doing.replaceAll("（.*）$", ""); // 后面可能还跟着为什么在等、要等多久
            for (MoverFlow.Phase p : MoverFlow.Phase.values()) if (s.endsWith("：" + p.label)) return of(p);
            return null;
        }
    }

    /**
     * 路线图：左边目标基地，右边自己基地，中间去的时候靠珍珠、回来靠自杀。现在走到哪一站，哪一站就亮着。
     *
     * @param now        现在在哪一站，没在跑就是 null
     * @param pearlFirst 到家先放珍珠
     */
    static Row route(Stop now, int color, boolean pearlFirst) {
        return new Row() {
            private int icon;

            @Override
            void layout() {
                icon = Math.min(16 * z.grid, z.em(3) / 16 * 16);
                height = plate() + z.em(0.8);
            }

            private int plate() {
                return z.em(0.55) + z.smallLine() + icon + z.em(0.35) + z.line() + z.em(0.45);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int left = width * 23 / 100, right = width * 51 / 100, h = plate();
                island(b, x, y, left, h, "目标基地", new Stop[]{Stop.LOAD}, Items.SHULKER_BOX);
                island(b, x + width - right, y, right, h, "自己基地", pearlFirst ? new Stop[]{Stop.PEARL, Stop.UNLOAD, Stop.CHECK} : new Stop[]{Stop.UNLOAD, Stop.PEARL, Stop.CHECK},
                    pearlFirst ? Items.ENDER_PEARL : Items.CHEST, pearlFirst ? Items.CHEST : Items.ENDER_PEARL, Items.ENDER_EYE);
                int gx = x + left + z.em(0.7), gw = width - left - right - z.em(1.4), row = z.smallLine() + z.em(0.3), mid = y + h / 2;
                lane(b, gx, mid - z.em(0.45) - row, gw, row, Stop.PULL, true);
                lane(b, gx, mid + z.em(0.45), gw, row, Stop.BACK, false);
            }

            private void island(Brush b, int x, int y, int w, int h, String name, Stop[] stops, Item... items) {
                b.box(x, y, w, h, z.cut * 2, b.k.raised);
                b.text(z.small, name, x + z.em(0.8), y + z.em(0.55) + (z.smallLine() - z.small.px) / 2, b.k.soft);
                int cw = (w - z.em(0.8)) / stops.length, ty = y + z.em(0.55) + z.smallLine();
                for (int i = 0; i < stops.length; i++) {
                    int cx = x + z.em(0.4) + i * cw;
                    boolean on = stops[i] == now;
                    int tw = Math.min(cw - z.em(0.3), Math.max(icon, Ink.width(z.body, stops[i].label)) + z.em(1.4)), th = icon + z.em(0.35) + z.line();
                    if (on) b.box(cx + (cw - tw) / 2, ty, tw, th, z.cut, color);
                    b.item(items[i], cx + (cw - icon) / 2, ty + z.em(0.1), icon);
                    b.center(z.body, stops[i].label, cx, ty + icon + z.em(0.2), cw, z.line(), on ? b.k.dark : now == null ? b.k.soft : b.k.ink);
                }
            }

            /** 两个基地之间的一条路。 */
            private void lane(Brush b, int x, int y, int w, int h, Stop s, boolean go) {
                boolean on = s == now;
                int c = on ? color : b.k.line, cell = Math.max(1, z.em(0.13)), ah = Brush.high(Brush.RIGHT, cell), aw = Brush.wide(Brush.RIGHT, cell), t = Math.max(z.hair, cell);
                int text = Ink.width(z.small, s.label), ly = go ? y + h - ah / 2 : y + ah / 2;
                b.text(z.small, s.label, x + (w - text) / 2, go ? y + h - ah - z.small.px : y + ah, on ? color : b.k.soft);
                b.fill(go ? x : x + aw, ly - t / 2, w - aw, t, c);
                b.icon(go ? Brush.RIGHT : Brush.LEFT, go ? x + w - aw : x, ly - ah / 2, cell, c);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.small, "目标基地自己基地");
                for (Stop s : Stop.values()) {
                    to.accept(z.body, s.label);
                    to.accept(z.small, s.label);
                }
            }
        };
    }

    /** 一个数字和它后面的单位。 */
    record Fact(String number, String unit) {
    }

    /** 一行数字：搬了多少、跑了几趟、一小时多少。 */
    static Row facts(List<Fact> l) {
        return new Row() {
            @Override
            void layout() {
                height = z.head.px + z.em(1.1);
            }

            @Override
            void draw(Brush b, int x, int y) {
                // 数字和单位的底对齐
                int cw = width / Math.max(1, l.size()), ty = y + z.em(0.2), base = ty + z.head.px - z.em(0.12) - z.body.px;
                for (int i = 0; i < l.size(); i++) {
                    int cx = x + z.em(0.4) + i * cw;
                    b.text(z.head, l.get(i).number, cx, ty, b.k.accent);
                    b.text(z.body, l.get(i).unit, cx + Ink.width(z.head, l.get(i).number) + z.em(0.45), base, b.k.soft);
                }
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.head, "0123456789:-");
                for (Fact f : l) to.accept(z.body, f.unit);
            }
        };
    }

    /** 前面一个小方块的一行：另一个号是谁、在干什么。 */
    static Row who(int color, String name, String doing) {
        return new Row() {
            private List<Ink.Line> l = List.of();

            private int left() {
                return z.em(1.5) + Ink.width(z.body, name) + z.em(1);
            }

            @Override
            void layout() {
                l = Ink.wrap(z.body, doing, width - left() - z.em(0.4));
                height = l.size() * z.line() + z.em(0.6);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int s = z.em(0.55);
                b.fill(x + z.em(0.4), y + (z.line() - s) / 2, s, s, color);
                b.mid(z.body, name, x + z.em(1.5), y, z.line(), b.k.ink);
                b.lines(l, x + left(), y, z.line(), b.k.soft);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, name + doing);
            }
        };
    }

    /** 一条消息：几点几分，说了什么。 */
    static Row note(String time, String s, int color) {
        return new Row() {
            private List<Ink.Line> l = List.of();

            private int left() {
                return z.em(0.4) + Ink.width(z.small, "00:00:00") + z.em(0.9);
            }

            @Override
            void layout() {
                l = Ink.wrap(z.small, s, width - left() - z.em(0.4));
                height = l.size() * z.smallLine() + z.em(0.15);
            }

            @Override
            void draw(Brush b, int x, int y) {
                b.mid(z.small, time, x + z.em(0.4), y, z.smallLine(), Look.mix(b.k.soft, b.k.ground | 0xFF000000, 0.35));
                b.lines(l, x + left(), y, z.smallLine(), color == 0 ? b.k.soft : color);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.small, time + s);
            }
        };
    }

    // ------------------------------------------------------------------ 要做的事

    /** 一条检查：打勾、打叉、或者提醒一下。右边可以带一个按钮，点了就去弄。 */
    static Row issue(int color, String s, Act fix) {
        return new Row() {
            private final Acts buttons = new Acts(fix == null ? List.of() : List.of(fix));
            private List<Ink.Line> l = List.of();

            @Override
            void layout() {
                buttons.layout(z, width);
                l = Ink.wrap(z.body, s, width - z.em(2) - (fix == null ? 0 : buttons.width + z.em(1)));
                height = Math.max(l.size() * z.line(), buttons.height) + z.em(fix == null ? 0.25 : 0.5);
            }

            private int inner() {
                return Math.max(l.size() * z.line(), buttons.height);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int ty = y + (inner() - l.size() * z.line()) / 2, cell = Math.max(1, z.em(0.13));
                b.icon(color == Look.GOOD ? Brush.TICK : color == Look.WARN ? Brush.DOT : Brush.CROSS, x + z.em(0.2), ty, z.em(1.2), z.line(), cell, color);
                b.lines(l, x + z.em(2), ty, z.line(), color == Look.GOOD ? b.k.soft : b.k.ink);
                buttons.draw(b, x + width - buttons.width, y + (inner() - buttons.height) / 2);
            }

            @Override
            boolean click(int mx, int my) {
                return buttons.click(mx - width + buttons.width, my - (inner() - buttons.height) / 2);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, s);
                buttons.words(z, to);
            }
        };
    }

    /**
     * 「准备」里的一步。
     *
     * @param done  弄好了没有
     * @param state 现在选的是什么，可以是空的
     */
    static Row step(int no, boolean done, boolean must, String title, String what, String state, List<Act> acts) {
        return new Row() {
            private final Acts buttons = new Acts(acts);
            private List<Ink.Line> lw = List.of(), ls = List.of();

            @Override
            void layout() {
                int w = width - left() - z.em(1);
                lw = what.isEmpty() ? List.of() : Ink.wrap(z.body, what, w);
                ls = state.isEmpty() ? List.of() : Ink.wrap(z.body, state, w);
                buttons.layout(z, w);
                height = z.em(0.7) + tag() + z.em(0.2) + (lw.size() + ls.size()) * z.line() + (acts.isEmpty() ? 0 : buttons.height + z.em(0.5)) + z.em(0.8) + z.em(0.6);
            }

            private int left() {
                return z.em(1) + tag() + z.em(0.8);
            }

            private int tag() {
                return Math.max(z.head.px, z.em(1.5)) + z.em(0.3);
            }

            private int top() {
                return z.em(0.7) + tag() + z.em(0.2) + (lw.size() + ls.size()) * z.line() + z.em(0.4);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int h = height - z.em(0.6), t = tag(), ty = y + z.em(0.7);
                b.box(x, y, width, h, z.cut * 2, b.k.raised);
                boolean need = !done && must;
                b.box(x + z.em(1), ty, t, t, z.cut, need ? b.k.accent : b.k.line);
                if (done) b.icon(Brush.TICK, x + z.em(1), ty, t, t, Math.max(1, t / 11), Look.GOOD);
                else b.center(z.head, String.valueOf(no), x + z.em(1), ty, t, t, need ? b.k.dark : b.k.ink);
                int tx = x + left(), cy = ty + t + z.em(0.2);
                b.mid(z.body, title, tx, ty, t, b.k.ink);
                b.lines(lw, tx, cy, z.line(), b.k.soft);
                b.lines(ls, tx, cy + lw.size() * z.line(), z.line(), done ? Look.GOOD : must ? Look.WARN : b.k.ink);
                buttons.draw(b, tx, y + top());
            }

            @Override
            boolean click(int mx, int my) {
                return buttons.click(mx - left(), my - top());
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.head, "123456789");
                to.accept(z.body, title + what + state);
                buttons.words(z, to);
            }
        };
    }

    /** 二选一的一张卡片。 */
    record Card(Item item, int color, int dark, String title, String what, boolean on, Runnable pick) {
    }

    /** 并排两张大卡片，点哪张就选哪张。 */
    static Row cards(Card a, Card c) {
        return new Row() {
            private final Card[] both = {a, c};
            private final List<List<Ink.Line>> l = new ArrayList<>();
            private int icon;

            private int half() {
                return (width - z.em(0.8)) / 2;
            }

            private int left() {
                return z.em(0.9) + icon + z.em(0.8);
            }

            @Override
            void layout() {
                icon = Math.min(16 * z.grid, z.em(3) / 16 * 16);
                l.clear();
                int most = 0;
                for (Card q : both) {
                    l.add(Ink.wrap(z.body, q.what, half() - left() - z.em(0.8)));
                    most = Math.max(most, l.getLast().size());
                }
                height = z.em(0.8) + z.line() + z.em(0.1) + most * z.line() + z.em(0.8) + z.em(0.6);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int h = height - z.em(0.6);
                for (int i = 0; i < 2; i++) {
                    Card q = both[i];
                    int cx = x + i * (half() + z.em(0.8));
                    boolean hover = b.over(cx, y, half(), h);
                    if (q.on) b.box(cx, y, half(), h, z.cut * 2, q.color);
                    else b.plate(cx, y, half(), h, z.cut * 2, hover ? q.color : b.k.line, b.k.raised);
                    b.item(q.item, cx + z.em(0.9), y + (h - icon) / 2, icon);
                    b.mid(z.body, q.title, cx + left(), y + z.em(0.8), z.line(), q.on ? q.dark : q.color);
                    b.lines(l.get(i), cx + left(), y + z.em(0.9) + z.line(), z.line(), q.on ? q.dark : b.k.soft);
                    if (q.on) b.icon(Brush.TICK, cx + half() - z.em(2), y + z.em(0.8), z.em(1.2), z.line(), Math.max(1, z.em(0.14)), q.dark);
                }
            }

            @Override
            boolean click(int mx, int my) {
                if (my >= height - z.em(0.6)) return false;
                int i = mx < half() ? 0 : mx >= half() + z.em(0.8) ? 1 : -1;
                if (i < 0 || both[i].on) return false;
                both[i].pick.run();
                return true;
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                for (Card q : both) to.accept(z.body, q.title + q.what);
            }
        };
    }

    // ------------------------------------------------------------------ 参数

    /** 一项参数右边的那个东西：开关、几选一、加减数字。 */
    interface Control {
        int width(Size z);

        void draw(Brush b, int x, int y, int h);

        boolean click(Size z, int mx, int my, int h);

        void words(Size z, BiConsumer<Ink.Face, String> to);
    }

    static Control toggle(boolean on, Runnable flip) {
        return new Control() {
            @Override
            public int width(Size z) {
                return z.em(2.8);
            }

            @Override
            public void draw(Brush b, int x, int y, int h) {
                Size z = b.z;
                int w = width(z), t = z.em(1.5), ty = y + (h - t) / 2, in = Math.max(2, z.em(0.16)), knob = t - in * 2;
                boolean hover = b.over(x, y, w, h);
                b.box(x, ty, w, t, z.cut, on ? b.k.accent : hover ? Look.mix(b.k.line, b.k.accent, 0.25) : b.k.line);
                b.box(on ? x + w - in - knob : x + in, ty + in, knob, knob, z.cut / 2, on ? b.k.dark : b.k.soft);
            }

            @Override
            public boolean click(Size z, int mx, int my, int h) {
                flip.run();
                return true;
            }

            @Override
            public void words(Size z, BiConsumer<Ink.Face, String> to) {
            }
        };
    }

    /** 几选一，现在选的那个亮着。at 是负数就是哪个都没选。 */
    static Control cells(List<String> labels, int at, IntConsumer pick) {
        return new Control() {
            private int cell(Size z, int i) {
                return Ink.width(z.body, labels.get(i)) + z.em(1.3);
            }

            @Override
            public int width(Size z) {
                int w = 0;
                for (int i = 0; i < labels.size(); i++) w += cell(z, i);
                return w;
            }

            @Override
            public void draw(Brush b, int x, int y, int h) {
                Size z = b.z;
                int t = tall(z), ty = y + (h - t) / 2;
                b.box(x, ty, width(z), t, z.cut, b.k.line);
                for (int i = 0; i < labels.size(); i++) {
                    int w = cell(z, i);
                    boolean on = i == at;
                    if (on) b.box(x, ty, w, t, z.cut, b.k.accent);
                    b.center(z.body, labels.get(i), x, ty, w, t, on ? b.k.dark : b.over(x, ty, w, t) ? b.k.ink : b.k.soft);
                    x += w;
                }
            }

            @Override
            public boolean click(Size z, int mx, int my, int h) {
                for (int i = 0; i < labels.size(); i++) {
                    int w = cell(z, i);
                    if (mx < w) {
                        if (i == at) return false;
                        pick.accept(i);
                        return true;
                    }
                    mx -= w;
                }
                return false;
            }

            @Override
            public void words(Size z, BiConsumer<Ink.Face, String> to) {
                labels.forEach(s -> to.accept(z.body, s));
            }
        };
    }

    /** 加减数字。 */
    static Control count(String value, Runnable less, Runnable more) {
        return new Control() {
            @Override
            public int width(Size z) {
                return tall(z) * 2 + z.em(4.6);
            }

            @Override
            public void draw(Brush b, int x, int y, int h) {
                Size z = b.z;
                int t = tall(z), ty = y + (h - t) / 2, w = width(z);
                key(b, Brush.MINUS, x, ty, t);
                b.center(z.body, value, x + t, ty, w - t * 2, t, b.k.accent);
                key(b, Brush.PLUS, x + w - t, ty, t);
            }

            private void key(Brush b, String[] icon, int x, int y, int t) {
                boolean hover = b.over(x, y, t, t);
                b.box(x, y, t, t, b.z.cut, hover ? Look.mix(b.k.line, b.k.accent, 0.25) : b.k.line);
                b.icon(icon, x, y, t, t, Math.max(1, b.z.em(0.12)), b.k.ink);
            }

            @Override
            public boolean click(Size z, int mx, int my, int h) {
                int t = tall(z);
                if (mx < t) less.run();
                else if (mx >= width(z) - t) more.run();
                else return false;
                return true;
            }

            @Override
            public void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, value);
            }
        };
    }

    static Control button(Act a) {
        return new Control() {
            @Override
            public int width(Size z) {
                return a.width(z);
            }

            @Override
            public void draw(Brush b, int x, int y, int h) {
                a.draw(b, x, y + (h - tall(b.z)) / 2, width(b.z), tall(b.z));
            }

            @Override
            public boolean click(Size z, int mx, int my, int h) {
                if (!a.on) return false;
                a.run.run();
                return true;
            }

            @Override
            public void words(Size z, BiConsumer<Ink.Face, String> to) {
                a.words(z, to);
            }
        };
    }

    /** 一项参数：左边是名字和说明，右边是控制。 */
    static Row setting(String label, String what, Control c) {
        return new Row() {
            private List<Ink.Line> l = List.of();

            private int text() {
                return width - c.width(z) - z.em(2);
            }

            @Override
            void layout() {
                l = what.isEmpty() ? List.of() : Ink.wrap(z.small, what, text());
                height = Math.max(z.line() + l.size() * z.smallLine(), tall(z)) + z.em(0.9);
            }

            private int inner() {
                return height - z.em(0.9);
            }

            @Override
            void draw(Brush b, int x, int y) {
                int ty = y + (inner() - z.line() - l.size() * z.smallLine()) / 2;
                b.text(z.body, label, x + z.em(0.4), ty + (z.line() - z.body.px) / 2, b.k.ink);
                b.lines(l, x + z.em(0.4), ty + z.line(), z.smallLine(), b.k.soft);
                c.draw(b, x + width - c.width(z), y, inner());
                b.fill(x + z.em(0.4), y + height - z.em(0.45), width - z.em(0.4), z.hair, b.k.raised);
            }

            @Override
            boolean click(int mx, int my) {
                int x = width - c.width(z), t = tall(z), y = (inner() - t) / 2;
                return in(mx, my, x, y, c.width(z), t) && c.click(z, mx - x, my - y, t);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, label);
                to.accept(z.small, what);
                c.words(z, to);
            }
        };
    }

    // ------------------------------------------------------------------ 手机通知

    /**
     * 怎么在手机上收：左边一个二维码，右边一步一步写着，要填的那串字写得很大。
     *
     * @param q     二维码，没有就是 null
     * @param big   要填的那串字
     * @param steps 分三段：大字前面的、大字后面的、按钮上面的
     */
    static Row phone(Qr q, String big, List<String> steps, List<Act> acts) {
        return new Row() {
            private final Acts buttons = new Acts(acts);
            private final List<List<Ink.Line>> l = new ArrayList<>();
            /** 二维码一格多少像素。 */
            private int cell;

            /** 二维码四周要留白，不然认不出来。 */
            private int side() {
                return q == null ? 0 : (q.size + 6) * cell;
            }

            private int left() {
                return z.em(1) + (q == null ? 0 : side() + z.em(1));
            }

            @Override
            void layout() {
                cell = q == null ? 0 : Math.max(2, z.em(10) / (q.size + 6));
                if (q != null && width - side() - z.em(3) < z.em(14)) cell = 0; // 太窄了，二维码不画
                int w = width - left() - z.em(1);
                l.clear();
                for (String s : steps) l.add(s.isEmpty() ? List.of() : Ink.wrap(z.body, s, w));
                buttons.layout(z, w);
                height = Math.max(text() + buttons.height + z.em(0.5), side()) + z.em(1.6) + z.em(0.6);
            }

            private int text() {
                int n = 0;
                for (List<Ink.Line> x : l) n += x.size() * z.line();
                return n + bigHigh();
            }

            private int bigHigh() {
                return z.head.px + z.em(0.8);
            }

            private int top() {
                return z.em(0.8) + text() + z.em(0.5);
            }

            @Override
            void draw(Brush b, int x, int y) {
                b.box(x, y, width, height - z.em(0.6), z.cut * 2, b.k.raised);
                if (cell > 0) {
                    int sx = x + z.em(1), sy = y + z.em(0.8);
                    b.fill(sx, sy, side(), side(), 0xFFFFFFFF);
                    for (int r = 0; r < q.size; r++)
                        for (int i = 0, n; i < q.size; i += Math.max(1, n)) { // 一行里连着的黑格一次画完
                            for (n = 0; q.dark(i + n, r); n++) ;
                            if (n > 0) b.fill(sx + (i + 3) * cell, sy + (r + 3) * cell, n * cell, cell, 0xFF000000);
                        }
                }
                int tx = x + left(), ty = y + z.em(0.8);
                for (int i = 0; i < l.size(); i++) {
                    b.lines(l.get(i), tx, ty, z.line(), b.k.soft);
                    ty += l.get(i).size() * z.line();
                    if (i > 0) continue;
                    b.text(z.head, big, tx, ty + z.em(0.4), b.k.accent);
                    ty += bigHigh();
                }
                buttons.draw(b, tx, y + top());
            }

            @Override
            boolean click(int mx, int my) {
                return buttons.click(mx - left(), my - top());
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.head, big + "abcdefghijklmnopqrstuvwxyz0123456789-_");
                for (String s : steps) to.accept(z.body, s);
                buttons.words(z, to);
            }
        };
    }

    // ------------------------------------------------------------------ 文字

    /** 小标题。 */
    static Row head(String s) {
        return new Row() {
            @Override
            void layout() {
                height = z.em(0.5) + z.line() + z.em(0.2);
            }

            @Override
            void draw(Brush b, int x, int y) {
                b.text(z.body, s, x + z.em(0.4), y + z.em(0.5) + (z.line() - z.body.px) / 2, b.k.accent);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, s);
            }
        };
    }

    /** 一段文字。color 是 0 就用浅一点的颜色。 */
    static Row text(String s, int color) {
        return new Row() {
            private List<Ink.Line> l = List.of();

            @Override
            void layout() {
                l = Ink.wrap(z.body, s, width - z.em(0.8));
                height = l.size() * z.line() + z.em(0.4);
            }

            @Override
            void draw(Brush b, int x, int y) {
                b.lines(l, x + z.em(0.4), y, z.line(), color == 0 ? b.k.soft : color);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, s);
            }
        };
    }

    /** 可以点开、收起的一条。 */
    static Row fold(String s, boolean open, Runnable flip) {
        return new Row() {
            @Override
            void layout() {
                height = z.em(2.3) + z.em(0.4);
            }

            private int body() {
                return z.em(2.3);
            }

            @Override
            void draw(Brush b, int x, int y) {
                boolean hover = b.over(x, y, width, body());
                b.box(x, y, width, body(), z.cut * 2, hover ? b.k.line : b.k.raised);
                b.icon(open ? Brush.DOWN : Brush.RIGHT, x + z.em(0.5), y, z.em(1.4), body(), Math.max(1, z.em(0.12)), b.k.accent);
                b.mid(z.body, s, x + z.em(2.3), y, body(), b.k.ink);
            }

            @Override
            boolean click(int mx, int my) {
                if (my >= body()) return false;
                flip.run();
                return true;
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, s);
            }
        };
    }

    /** 点开以后里面的一条：前面带个序号或者小方块，往里缩一点。 */
    static Row item(String mark, String s) {
        return new Row() {
            private List<Ink.Line> l = List.of();

            @Override
            void layout() {
                l = Ink.wrap(z.body, s, width - z.em(4.4));
                height = l.size() * z.line() + z.em(0.35);
            }

            @Override
            void draw(Brush b, int x, int y) {
                if (mark.isEmpty()) {
                    int q = Math.max(2, z.em(0.25));
                    b.fill(x + z.em(2.45), y + (z.line() - q) / 2, q, q, b.k.accent);
                } else b.text(z.body, mark, x + z.em(2.3), y + (z.line() - z.body.px) / 2, b.k.accent);
                b.lines(l, x + z.em(3.4), y, z.line(), b.k.soft);
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, mark + s);
            }
        };
    }

    /** 留一点空。 */
    static Row space(double em) {
        return new Row() {
            @Override
            void layout() {
                height = z.em(em);
            }

            @Override
            void draw(Brush b, int x, int y) {
            }

            @Override
            void words(Size z, BiConsumer<Ink.Face, String> to) {
            }
        };
    }
}
