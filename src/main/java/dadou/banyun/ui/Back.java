package dadou.banyun.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dadou.banyun.flow.Session;
import dadou.banyun.ui.Rows.Act;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** 搬到一半掉线了：写着为什么、还有几秒自己连回去。不想连就点一下。 */
public final class Back extends Screen {
    private static final String TITLE = "掉线了，马上自己连回去";

    private final String why, extra;
    private final int nth;
    private final Runnable go, stay;
    /** 什么时候去连。按真的时间算，窗口在后面、画面慢也不会等得更久。 */
    private final long at;
    private boolean gone;

    private Size z;
    private List<Ink.Line> body = List.of();
    private int x, y, w, h;

    /**
     * @param why   掉线的原因，服务器说的原话
     * @param extra 另外要告诉你的，可以是空的
     * @param nth   第几次
     * @param stay  不连了
     */
    public Back(String why, String extra, int seconds, int nth, Runnable go, Runnable stay) {
        super(Component.literal(TITLE));
        this.why = why;
        this.extra = extra;
        this.nth = nth;
        this.go = go;
        this.stay = stay;
        this.at = System.currentTimeMillis() + seconds * 1000L;
    }

    @Override
    protected void init() {
        z = Size.now();
        w = Math.min(z.em(40), z.wide - z.em(2));
        body = Ink.wrap(z.body, "服务器说：" + why + (extra.isEmpty() ? "" : "\n" + extra) + "\n连回去以后，等两个号都回到自己的位置，会接着刚才的搬。", w - z.em(2.4));
        h = z.em(1) + z.head.px + z.em(0.9) + body.size() * z.line() + z.em(0.9) + Rows.tall(z) + z.em(1);
        x = (z.wide - w) / 2;
        y = Math.max(z.em(1), (z.high - h) / 2);
    }

    private long left() {
        return Math.max(0, (at - System.currentTimeMillis() + 999) / 1000);
    }

    @Override
    public void tick() {
        super.tick();
        if (gone || left() > 0) return;
        gone = true;
        go.run();
    }

    private List<Act> acts() {
        return List.of(Act.main("现在就连", () -> {
            gone = true;
            go.run();
        }), Act.of("不连了", stay));
    }

    private int buttonTop() {
        return y + h - z.em(1) - Rows.tall(z);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        Look k = Look.of(Session.Role.MOVER);
        Brush b = new Brush(g, k, mx, my);
        b.plate(x, y, w, h, z.cut * 2, Look.WARN, k.ground | 0xFF000000);
        int tx = x + z.em(1.2), ty = y + z.em(1), s = z.em(0.75);
        b.fill(tx, ty + (z.head.px - s) / 2, s, s, Look.WARN);
        b.text(z.head, TITLE, tx + z.em(1.4), ty, k.ink);
        ty += z.head.px + z.em(0.9);
        b.lines(body, tx, ty, z.line(), k.soft);
        int bx = tx;
        for (Act a : acts()) {
            a.draw(b, bx, buttonTop(), a.width(z), Rows.tall(z));
            bx += a.width(z) + z.em(0.6);
        }
        b.mid(z.body, left() + " 秒后自己连" + (nth > 1 ? "（第 " + nth + " 次）" : ""), bx + z.em(0.4), buttonTop(), Rows.tall(z), k.accent);
        b.done();
        super.extractRenderState(g, mx, my, delta);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return true;
        int mx = (int) (event.x() * z.grid), my = (int) (event.y() * z.grid), bx = x + z.em(1.2);
        if (my < buttonTop() || my >= buttonTop() + Rows.tall(z)) return true;
        for (Act a : acts()) {
            int bw = a.width(z);
            if (mx >= bx && mx < bx + bw) {
                a.run().run();
                return true;
            }
            bx += bw + z.em(0.6);
        }
        return true;
    }

    @Override
    public void onClose() {
        stay.run();
    }

    /** 这个窗口上的字，提前准备字形用。 */
    static String words() {
        return TITLE + "服务器说：连回去以后，等两个号都到自己的位置会接着刚才搬。现在就不了秒第次（）因为动作太快被踢点格子已经放慢一档按来0123456789";
    }
}
