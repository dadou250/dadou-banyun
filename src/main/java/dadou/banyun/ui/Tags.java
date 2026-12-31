package dadou.banyun.ui;

import meteordevelopment.meteorclient.utils.render.NametagUtils;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 写在画面上的字：牌子写了什么、门的另一边在哪、动物的主人是谁。隔着墙也看得到。 */
public final class Tags {
    /**
     * 一条。
     *
     * @param who   不是空的话就跟着它走，不然钉在 x、y、z
     * @param text  大一点的那行
     * @param sub   下面一行小的，可以是空的
     * @param brief 平时只写短短一行，准星指着它的时候才写全。一面墙上挂满牌子的时候不会糊成一片
     */
    public record Tag(double x, double y, double z, Entity who, String text, String sub, int color, boolean brief) {
    }

    /** 投到屏幕上的一条。 */
    private record Spot(Tag tag, int x, int y) {
    }

    /** 一帧最多画几条。 */
    private static final int MOST = 16;

    private Tags() {
    }

    /** @param tags 近的排在前面。挤在一起的只画最前面的，走近了、转个角度就看得到后面的 */
    public static void draw(GuiGraphicsExtractor g, List<Tag> tags, float delta) {
        if (tags.isEmpty()) return;
        Size z = Size.now();
        List<Spot> l = new ArrayList<>();
        Spot aim = null;
        double least = z.em(7);
        Vector3d v = new Vector3d();
        for (Tag t : tags) {
            if (t.who == null) v.set(t.x, t.y, t.z);
            else if (t.who.isRemoved()) continue;
            else {
                Vec3 p = t.who.getPosition(delta);
                v.set(p.x, p.y + t.who.getBbHeight() + 0.5, p.z);
            }
            // 在背后，或者在画面外面
            if (!NametagUtils.to2D(v, 1, false) || v.x < -z.em(12) || v.x > z.wide + z.em(12) || v.y < 0 || v.y > z.high + z.em(4)) continue;
            Spot s = new Spot(t, (int) Math.round(v.x), (int) Math.round(v.y));
            l.add(s);
            double d = Math.hypot(v.x - z.wide / 2.0, v.y - z.high / 2.0);
            if (t.brief && d < least) {
                least = d;
                aim = s;
            }
        }
        if (l.isEmpty()) return;
        Brush b = new Brush(g, Look.HUNT, -1, -1);
        List<int[]> taken = new ArrayList<>();
        if (aim != null) one(b, aim, true, taken);
        for (Spot s : l) {
            if (taken.size() >= MOST) break;
            if (s != aim) one(b, s, !s.tag.brief, taken);
        }
        b.done();
    }

    private static void one(Brush b, Spot p, boolean full, List<int[]> taken) {
        Size z = b.z;
        int pad = z.em(0.45), strip = Math.max(2, z.em(0.18)), line = z.smallLine(), most = z.em(full ? 26 : 10);
        String s = cut(z, p.tag.text, most), u = full ? cut(z, p.tag.sub, most) : "";
        int w = Math.max(Ink.width(z.small, s), Ink.width(z.small, u)) + pad * 2 + strip, h = line * (u.isEmpty() ? 1 : 2) + z.em(0.2);
        int x = p.x - w / 2, y = p.y - h;
        if (x + w <= 0 || y + h <= 0 || x >= z.wide || y >= z.high) return;
        for (int[] q : taken) if (x < q[0] + q[2] && q[0] < x + w && y < q[1] + q[3] && q[1] < y + h) return;
        taken.add(new int[]{x, y, w, h});
        b.box(x, y, w, h, z.cut, Look.mix(b.k.ground, b.k.ground & 0xFFFFFF, 0.22));
        b.fill(x, y + z.cut, strip, h - z.cut * 2, p.tag.color);
        b.mid(z.small, s, x + strip + pad, y + z.em(0.1), line, full || p.tag.color == b.k.soft ? b.k.ink : p.tag.color);
        if (!u.isEmpty()) b.mid(z.small, u, x + strip + pad, y + z.em(0.1) + line, line, p.tag.color);
    }

    private static final Map<String, String> CUTS = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> e) {
            return size() > 400;
        }
    };

    /** 太长的后面写成省略号。每帧都要用，算过的记着。 */
    private static String cut(Size z, String s, int most) {
        if (s.length() < 8) return s;
        return CUTS.computeIfAbsent(z.small.px + "," + most + ":" + s, k -> {
            if (Ink.width(z.small, s) <= most) return s;
            int n = s.length();
            while (n > 1 && Ink.width(z.small, s.substring(0, n) + "…") > most) n--;
            return s.substring(0, n) + "…";
        });
    }
}
