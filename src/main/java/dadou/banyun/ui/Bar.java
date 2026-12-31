package dadou.banyun.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/** 平时屏幕上的那一小条：现在在做什么、搬了多少。 */
public final class Bar {
    /**
     * 要显示的内容。
     *
     * @param color 前面小方块的颜色
     * @param alert 停下来了，整条变红
     * @param main  现在在做什么
     * @param side  跟在后面的数字，可以是空的
     * @param more  下面的小字，一条一行
     */
    public record Info(Look look, int color, boolean alert, String main, String side, List<String> more) {
    }

    private Bar() {
    }

    /**
     * @param place 1 左上，2 中间，3 右上
     * @param top   从多高开始画，0 是贴着最上面
     * @return 画到了多高，下一条可以接着往下排
     */
    public static int draw(GuiGraphicsExtractor g, Info i, int place, int top) {
        Brush b = new Brush(g, i.look, -1, -1);
        Size z = b.z;
        int pad = z.em(0.6), mark = z.em(1.1), most = Math.min(z.em(40), z.wide - z.em(3)) - pad * 2 - mark;
        List<Ink.Line> main = Ink.wrap(z.body, i.main, most);
        int side = i.side.isEmpty() ? 0 : Ink.width(z.body, i.side) + z.em(1.2);
        boolean beside = main.size() == 1 && Ink.width(z.body, i.main) + side <= most;
        int w = 0, h = main.size() * z.line();
        for (Ink.Line l : main) w = Math.max(w, Ink.width(z.body, l.text));
        if (beside) w += side;
        else if (side > 0) h += z.line();
        for (String s : i.more)
            for (Ink.Line l : Ink.wrap(z.small, s, most)) {
                w = Math.max(w, Ink.width(z.small, l.text));
                h += z.smallLine();
            }
        w += pad * 2 + mark;
        h += z.em(0.4);
        int edge = z.em(0.4), x = place == 1 ? edge : place == 3 ? z.wide - w - edge : (z.wide - w) / 2, y = top + edge, s = z.em(0.6);
        b.box(x, y, w, h, z.cut * 2, i.alert ? 0xD04A1C1C : Look.mix(i.look.ground, i.look.ground & 0xFFFFFF, 0.24));
        int tx = x + pad + mark, ty = y + z.em(0.2);
        b.fill(x + pad, ty + (z.line() - s) / 2, s, s, i.color);
        b.lines(main, tx, ty, z.line(), i.look.ink);
        if (beside && side > 0) b.mid(z.body, i.side, tx + Ink.width(z.body, i.main) + z.em(1.2), ty, z.line(), i.look.accent);
        ty += main.size() * z.line();
        if (!beside && side > 0) {
            b.mid(z.body, i.side, tx, ty, z.line(), i.look.accent);
            ty += z.line();
        }
        for (String q : i.more)
            for (Ink.Line l : Ink.wrap(z.small, q, most)) {
                b.text(l, tx, ty + (z.smallLine() - z.small.px) / 2, i.alert ? i.look.ink : i.look.soft);
                ty += z.smallLine();
            }
        b.done();
        return y + h;
    }
}
