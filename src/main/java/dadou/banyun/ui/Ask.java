package dadou.banyun.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dadou.banyun.Pace;
import dadou.banyun.flow.Session;
import dadou.banyun.ui.Rows.Act;
import dadou.banyun.ui.Rows.Kind;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 确认窗口。右键牌子时准星在牌子上，珍珠在它下面，所以窗口放在屏幕上方，背景也不变暗：框出来的珍珠一直看得到。
 * 刚弹出的一秒内按钮点不动，防止你正在连点时手滑确认。
 */
public final class Ask extends Screen {
    /** 一行：左边是什么，右边是内容。左边是空的就整行都是内容。color 是 0 就用普通颜色。 */
    public record Line(String key, String text, int color) {
    }

    /** 一个按钮。sure 是推荐点的那个，画得显眼。 */
    public record Choice(String label, boolean sure, Runnable action) {
    }

    private static final int WAIT = 20;

    private final String verdict;
    private final int color;
    private final List<Line> lines;
    private final List<Choice> choices;
    private final Runnable cancel;

    private Size z;
    private final List<List<Ink.Line>> wrapped = new ArrayList<>();
    private List<Ink.Line> big = List.of();
    private int x, y, w, h, keys;
    private int age;

    /**
     * @param verdict 最上面那句大字的结论
     * @param cancel  按 Esc 关掉时做什么
     */
    public Ask(String verdict, int color, List<Line> lines, List<Choice> choices, Runnable cancel) {
        super(Component.literal(verdict));
        this.verdict = verdict;
        this.color = color;
        this.lines = lines;
        this.choices = choices;
        this.cancel = cancel;
    }

    @Override
    protected void init() {
        z = Size.now();
        int edge = z.em(0.7);
        w = Math.min(z.em(46), z.wide - edge * 2);
        keys = 0;
        for (Line l : lines) keys = Math.max(keys, l.key.isEmpty() ? 0 : Ink.width(z.body, l.key) + z.em(1));
        wrapped.clear();
        big = Ink.wrap(z.head, verdict, w - z.em(4));
        h = z.em(1) + big.size() * step() + z.em(0.5);
        for (Line l : lines) {
            List<Ink.Line> t = Ink.wrap(z.body, l.text, w - z.em(2.4) - (l.key.isEmpty() ? 0 : keys));
            wrapped.add(t);
            h += t.size() * z.line();
        }
        h += z.em(0.8) + Rows.tall(z) + z.em(1);
        x = (z.wide - w) / 2;
        y = edge;
    }

    private int step() {
        return z.head.px + z.em(0.35);
    }

    @Override
    public void tick() {
        super.tick();
        age++;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 不模糊也不变暗。 */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
    }

    private Act act(Choice c) {
        return new Act(c.label, "", c.sure ? Kind.MAIN : Kind.PLAIN, age >= WAIT, c.action);
    }

    private int buttonTop() {
        return y + h - z.em(1) - Rows.tall(z);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        long since = Pace.start();
        Look k = Look.of(Session.Role.PEARL); // 只有珍珠号会弹这个窗口
        Brush b = new Brush(g, k, mx, my);
        b.plate(x, y, w, h, z.cut * 2, color, k.ground);
        int s = z.em(0.75), tx = x + z.em(1.2), ty = y + z.em(1);
        b.fill(tx, ty + (step() - s) / 2, s, s, color);
        b.lines(big, tx + z.em(1.4), ty, step(), k.ink);
        ty += big.size() * step() + z.em(0.5);
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            int in = l.key.isEmpty() ? 0 : keys;
            if (in > 0) b.mid(z.body, l.key, tx, ty, z.line(), k.soft);
            b.lines(wrapped.get(i), tx + in, ty, z.line(), l.color == 0 ? k.ink : l.color);
            ty += wrapped.get(i).size() * z.line();
        }
        int bx = tx;
        for (Choice c : choices) {
            Act a = act(c);
            a.draw(b, bx, buttonTop(), a.width(z), Rows.tall(z));
            bx += a.width(z) + z.em(0.6);
        }
        b.done();
        super.extractRenderState(g, mx, my, delta);
        Pace.stop(Pace.Part.POPUP, since);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || age < WAIT) return true;
        int mx = (int) (event.x() * z.grid), my = (int) (event.y() * z.grid), bx = x + z.em(1.2);
        if (my < buttonTop() || my >= buttonTop() + Rows.tall(z)) return true;
        for (Choice c : choices) {
            int bw = act(c).width(z);
            if (mx >= bx && mx < bx + bw) {
                minecraft.gui.setScreen(null);
                c.action.run();
                return true;
            }
            bx += bw + z.em(0.6);
        }
        return true;
    }

    @Override
    public void onClose() {
        super.onClose();
        cancel.run();
    }
}
