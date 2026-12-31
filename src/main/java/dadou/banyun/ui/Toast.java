package dadou.banyun.ui;

import dadou.banyun.hunt.Site;
import dadou.banyun.hunt.Thing;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Map;

/** 找到一个地方的时候，从右边滑出来的小卡片。几秒后自己收回去。 */
public final class Toast {
    private static final long SLIDE = 260, STAY = 7000;

    private final Site site;
    private final String where;
    private final long since;

    public Toast(Site site, String where, long now) {
        this.site = site;
        this.where = where;
        this.since = now;
    }

    public boolean over(long now) {
        return now - since > STAY + SLIDE;
    }

    public void draw(GuiGraphicsExtractor g, long now) {
        long t = now - since;
        if (t < 0 || t > STAY + SLIDE) return;
        double in = Math.min(1, Math.min(t, STAY + SLIDE - t) / (double) SLIDE);
        in = 1 - (1 - in) * (1 - in); // 快到位的时候慢下来
        Brush b = new Brush(g, Look.HUNT, -1, -1);
        Size z = b.z;
        int c = Cards.color(site), icon = Math.max(16, Math.round(z.em(1.15) / 16f) * 16), pad = z.em(0.9);
        String title = site.level().found(), score = site.score() + " 分", foot = where + "　本子第 " + site.no + " 条";
        int chips = 0, n = 0;
        for (Map.Entry<Thing, Integer> e : site.best()) {
            if (n++ >= 5) break;
            chips += icon + z.em(0.25) + Ink.width(z.body, String.valueOf(e.getValue())) + z.em(0.9);
        }
        int w = Math.max(Math.max(Ink.width(z.head, title) + z.em(0.8) + Ink.width(z.body, score), chips), Ink.width(z.small, foot)) + pad * 2 + z.em(0.5);
        w = Math.max(w, z.em(16));
        int h = pad + z.head.px + z.em(0.5) + icon + z.em(0.35) + z.smallLine() + z.em(0.6), edge = z.em(0.6);
        int x = (int) (z.wide - (w + edge) * in), y = Math.min(z.high * 64 / 100, z.high - h - z.em(5)); // 右上角常常是功能列表，放在下面一点
        b.box(x, y, w, h, z.cut * 2, Look.mix(Look.HUNT.ground, Look.HUNT.ground & 0xFFFFFF, 0.08));
        b.fill(x, y + z.cut * 2, z.em(0.4), h - z.cut * 4, c);
        int tx = x + pad + z.em(0.3), ty = y + pad;
        b.text(z.head, title, tx, ty, Look.HUNT.ink);
        b.mid(z.body, score, tx + Ink.width(z.head, title) + z.em(0.8), ty + z.em(0.15), z.head.px, c);
        ty += z.head.px + z.em(0.5);
        n = 0;
        int cx = tx;
        for (Map.Entry<Thing, Integer> e : site.best()) {
            if (n++ >= 5) break;
            String s = String.valueOf(e.getValue());
            b.item(Cards.icon(e.getKey()), cx, ty, icon);
            b.mid(z.body, s, cx + icon + z.em(0.25), ty, icon, Look.HUNT.ink);
            cx += icon + z.em(0.25) + Ink.width(z.body, s) + z.em(0.9);
        }
        ty += icon + z.em(0.35);
        b.mid(z.small, foot, tx, ty, z.smallLine(), Look.HUNT.soft);
        b.done();
    }
}
