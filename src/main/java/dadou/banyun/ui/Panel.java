package dadou.banyun.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dadou.banyun.Account;
import dadou.banyun.BanyunModule;
import dadou.banyun.Hub;
import dadou.banyun.Meter;
import dadou.banyun.Pace;
import dadou.banyun.Phone;
import dadou.banyun.Picker;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Link;
import dadou.banyun.core.Qr;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.flow.Cfg;
import dadou.banyun.flow.MoverFlow;
import dadou.banyun.flow.PearlFlow;
import dadou.banyun.flow.Session;
import dadou.banyun.ui.Rows.Act;
import dadou.banyun.ui.Rows.Card;
import dadou.banyun.ui.Rows.Control;
import dadou.banyun.ui.Rows.Fact;
import dadou.banyun.ui.Rows.Kind;
import dadou.banyun.ui.Rows.Row;
import dadou.banyun.ui.Rows.Stop;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

import static dadou.banyun.ui.Look.BAD;
import static dadou.banyun.ui.Look.GOOD;
import static dadou.banyun.ui.Look.WARN;
import static dadou.banyun.ui.Rows.cells;
import static dadou.banyun.ui.Rows.count;
import static dadou.banyun.ui.Rows.fold;
import static dadou.banyun.ui.Rows.head;
import static dadou.banyun.ui.Rows.issue;
import static dadou.banyun.ui.Rows.item;
import static dadou.banyun.ui.Rows.setting;
import static dadou.banyun.ui.Rows.space;
import static dadou.banyun.ui.Rows.step;
import static dadou.banyun.ui.Rows.text;
import static dadou.banyun.ui.Rows.toggle;

/** 中文面板。五页：总览（现在怎么样、点哪里）、准备（一步一步选好）、应急（碰到事怎么办）、参数、说明。 */
public final class Panel extends Screen {
    private enum Page {
        MAIN("总览"), SETUP("准备"), CARE("应急"), PARAMS("参数"), HELP("说明");

        final String label;

        Page(String label) {
            this.label = label;
        }
    }

    private static final String TITLE = "大豆的物资搬运助手";
    /** 「最近的消息」里常见的字，提前准备字形用。 */
    private static final String SAID = "已和直连通搬运号到家了珍珠拉好，活板门恢复正在核对过（）第趟装满背包盒末影箱叫没装满最后一回目标基地跑新放稳复自杀卸完全部共时间暂停开始继续掉线暂等区块加载错误失败打不开箱子收到传来的点：。";
    /** 「附近全选」的半径。 */
    private static final int NEAR = 16;
    private static Page page = Page.MAIN;
    /** 「不常用的」展开了没有；「说明」里展开的是第几条。 */
    private static boolean more;
    private static int open;

    private final BanyunModule m;
    private final List<Row> rows = new ArrayList<>();
    private Size z = Size.now();
    /** 面板的位置和大小、能滚动的那一块的上下边，都是屏幕像素。 */
    private int x, y, w, h, top, bottom;
    private double scroll;
    private int total;
    private int ticks;
    private EditBox name;
    /** 名字输入框这一帧画出来了没有。 */
    private boolean seen;
    /** 最近一次看得出来的那一站。中间有些小步骤不属于哪一站，先停在上一站。 */
    private Stop stop;

    public Panel(BanyunModule module) {
        super(Component.literal(TITLE));
        this.m = module;
    }

    /** 还没选这个号干什么的话，先翻到「准备」页。 */
    public static Panel open(BanyunModule module) {
        if (module.account().role == Session.Role.NONE) page = Page.SETUP;
        else if (module.session().state() != Session.State.IDLE) page = Page.MAIN; // 在跑或者停下来了，先看怎么样了
        Ink.remeasure();
        return new Panel(module);
    }

    private static Size known;

    /** 窗口或者界面尺寸变了，字的大小跟着换了一套，要重新准备。 */
    public static boolean resized() {
        Size s = Size.now();
        boolean b = known != null && (known.body != s.body || known.head != s.head);
        known = s;
        return b;
    }

    /** 面板上会出现的所有文字，用来提前准备字形。一次给一部分，全给完了返回 false。 */
    public boolean words(int step, BiConsumer<Ink.Face, String> to) {
        rows.clear();
        Account a = m.account();
        Size z = Size.now();
        boolean was = more;
        int old = open;
        switch (step) {
            case 0 -> main();
            case 1 -> setup(a);
            case 2 -> pearlSetup(a);
            case 3 -> moverSetup(a);
            case 4 -> issues(a, m.session(), m.hub(), true);
            case 5 -> {
                more = true;
                params();
            }
            case 6 -> {
                for (open = 0; open < QUESTIONS.length; open++) help();
            }
            case 7 -> {
                for (MoverFlow.Phase p : MoverFlow.Phase.values()) phase(z, p.label, to);
                for (PearlFlow.Phase p : PearlFlow.Phase.values()) phase(z, p.label, to);
                for (Session.State q : Session.State.values()) to.accept(z.body, q.label);
                for (Picker.Mode q : Picker.Mode.values()) {
                    to.accept(z.body, q.label);
                    to.accept(z.small, q.how);
                }
                to.accept(z.head, Picker.TITLES);
                to.accept(z.body, Picker.WORDS);
                to.accept(z.head, Back.words());
                to.accept(z.body, Back.words());
            }
            case 8 -> care(true);
            default -> {
                for (Page p : Page.values()) to.accept(z.body, p.label);
                for (Session.Role r : Session.Role.values()) to.accept(z.small, r.label);
                to.accept(z.body, TITLE + Pace.WORDS + "第趟分钟小时秒前提醒过停下来了没在运行盒/，。：");
                to.accept(z.head, "先选这个号干什么还差步可以开始了停下来正在叫醒另一0123456789:");
                to.accept(z.small, SAID);
                to.accept(z.small, "没在运行，按打开面板处理好以后或者在里点继续不选了就回珍珠号搬已直连等对方上线先用私信：0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_");
                return false;
            }
        }
        more = was;
        open = old;
        for (Row r : rows) r.words(z, to);
        rows.clear();
        return true;
    }

    /** 每一步的名字三种大小都用得到：面板上的大字、状态栏、另一个号那一行。 */
    private static void phase(Size z, String s, BiConsumer<Ink.Face, String> to) {
        to.accept(z.head, s);
        to.accept(z.body, s);
        to.accept(z.small, s);
    }

    // ------------------------------------------------------------------ 排版

    @Override
    protected void init() {
        z = Size.now();
        int edge = z.em(0.7);
        w = z.snap(Math.max(z.em(20), Math.min(z.em(60), z.wide - edge * 2)));
        h = z.snap(Math.max(z.em(10), Math.min(z.em(38), z.high - edge * 2)));
        x = z.snap((z.wide - w) / 2);
        y = z.snap((z.high - h) / 2);
        top = z.snap(y + z.em(3.1)) + z.grid;
        bottom = z.snap(y + h - z.em(0.8));
        name = new NameBox();
        name.setMaxLength(16);
        name.setValue(m.account().partner);
        name.setResponder(this::partner);
        name.visible = false;
        addRenderableWidget(name);
        build();
    }

    /** 只管打字，不自己画：画在哪一行、什么样子由面板来定。 */
    private final class NameBox extends EditBox {
        NameBox() {
            super(Panel.this.font, 0, 0, 10, 10, Component.literal("另一个号的名字"));
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        }
    }

    private void go(Page p) {
        page = p;
        scroll = 0;
        rebuildWidgets();
    }

    private int pad() {
        return z.em(1.2);
    }

    /** 右边留一条给滚动条。 */
    private int inner() {
        return w - pad() * 2 - z.em(0.4);
    }

    /** 不自动把光标放进输入框：一打开就启动输入法会顿一下，按键也会误打进去。 */
    @Override
    protected void setInitialFocus() {
    }

    private void build() {
        long since = Pace.start();
        rows.clear();
        m.safe(() -> {
            switch (page) {
                case MAIN -> main();
                case SETUP -> setup(m.account());
                case CARE -> care(false);
                case PARAMS -> params();
                default -> help();
            }
        });
        total = 0;
        for (Row r : rows) {
            r.place(z, inner());
            total += r.height;
        }
        clamp();
        Pace.stop(Pace.Part.LAYOUT, since);
    }

    private void clamp() {
        scroll = Math.max(0, Math.min(scroll, Math.max(0, total - (bottom - top))));
    }

    @Override
    public void tick() {
        super.tick();
        if (!m.isActive()) {
            onClose();
            return;
        }
        // 「说明」页平时不会变，不用反复排
        if (++ticks % 10 == 0) {
            if (page != Page.HELP || open == SMOOTH) build();
            if (!name.isFocused() && !name.getValue().equals(m.account().partner)) name.setValue(m.account().partner);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ 画

    /** 后面的画面只稍微变暗，不做模糊：模糊要把整个屏幕多算好几遍，双开时更吃显卡。 */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0x66000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        long since = Pace.start();
        Look k = Look.of(m.account().role);
        Brush b = new Brush(g, k, mx, my);
        b.plate(x, y, w, h, z.cut * 2, k.line, k.ground);
        header(b, k);

        b.clip(x, top, w, bottom - top);
        int wasX = b.mx;
        if (b.my < top || b.my >= bottom) b.mx = -1;
        int ry = top - (int) scroll;
        seen = false;
        for (Row r : rows) {
            if (ry + r.height > top && ry < bottom) r.draw(b, x + pad(), ry);
            ry += r.height;
        }
        b.mx = wasX;
        b.unclip();
        if (!seen && name.visible) {
            name.visible = false;
            if (name.isFocused()) clearFocus();
        }

        int view = bottom - top;
        if (total > view) {
            int t = Math.max(3, z.em(0.25)), bar = Math.max(z.em(2), view * view / total), by = top + (int) ((view - bar) * scroll / (total - view)), bx = x + w - z.em(0.55) - t;
            b.fill(bx, top, t, view, k.raised);
            b.fill(bx, by, t, bar, k.line);
        }
        b.done();
        super.extractRenderState(g, mx, my, delta);
        Pace.stop(Pace.Part.PANEL, since);
    }

    private int headHigh() {
        return z.em(3.1);
    }

    private void header(Brush b, Look k) {
        int hh = headHigh(), icon = Math.min(16 * z.grid, z.em(2.2) / 16 * 16), tx = x + pad();
        Session.Role r = m.account().role;
        if (r != Session.Role.NONE && icon >= 16) {
            b.item(r == Session.Role.MOVER ? Items.SHULKER_BOX : Items.ENDER_PEARL, tx, y + (hh - icon) / 2, icon);
            tx += icon + z.em(0.5);
        }
        b.mid(z.body, TITLE, tx, y, hh, k.ink);
        String who = r == Session.Role.NONE ? "" : m.me() + "　" + r.label;
        int left = tx + Ink.width(z.body, TITLE) + z.em(1);
        if (left + Ink.width(z.small, who) < tab(0) - z.em(0.5)) b.mid(z.small, who, left, y, hh, k.accent);
        for (Page p : Page.values()) {
            int px = tab(p.ordinal()), pw = tabWide(p);
            boolean on = p == page;
            b.center(z.body, p.label, px, y, pw, hh, on ? k.accent : b.over(px, y, pw, hh) ? k.ink : k.soft);
            if (on) b.fill(px + z.em(0.7), y + hh - z.em(0.55), pw - z.em(1.4), Math.max(2, z.em(0.18)), k.accent);
        }
        b.icon(Brush.CROSS, closeX(), y, z.em(2), hh, Math.max(1, z.em(0.13)), b.over(closeX(), y, z.em(2), hh) ? BAD : k.soft);
    }

    private int closeX() {
        return x + w - z.em(2.4);
    }

    private int tabWide(Page p) {
        return Ink.width(z.body, p.label) + z.em(1.4);
    }

    private int tab(int i) {
        int right = closeX() - z.em(0.4);
        for (int j = Page.values().length - 1; j >= i; j--) right -= tabWide(Page.values()[j]);
        return right;
    }

    // ------------------------------------------------------------------ 鼠标

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (super.mouseClicked(event, doubled)) return true;
        // 26.3 起左键是 1，不再是 0，所以一定要用它自己的名字
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        clearFocus(); // 点了输入框外面，光标就离开输入框
        int mx = (int) (event.x() * z.grid), my = (int) (event.y() * z.grid);
        if (my >= y && my < y + headHigh()) {
            if (mx >= closeX() && mx < closeX() + z.em(2)) {
                onClose();
                return true;
            }
            for (Page p : Page.values())
                if (mx >= tab(p.ordinal()) && mx < tab(p.ordinal()) + tabWide(p)) {
                    sound();
                    go(p);
                    return true;
                }
        }
        if (my < top || my >= bottom) return false;
        int ry = top - (int) scroll;
        for (Row r : rows) {
            if (my >= ry && my < ry + r.height) {
                boolean[] used = {false};
                int cx = mx - x - pad(), cy = my - ry;
                m.safe(() -> used[0] = r.click(cx, cy));
                if (!used[0]) return false;
                sound();
                if (minecraft.gui.screen() == this) build();
                return true;
            }
            ry += r.height;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll -= sy * z.em(3.5);
        clamp();
        return true;
    }

    private void sound() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.9f, 0.25f));
    }

    // ------------------------------------------------------------------ 总览

    private void main() {
        Account a = m.account();
        Session s = m.session();
        Hub hub = m.hub();
        Session.State st = s.state();
        boolean mover = a.role == Session.Role.MOVER;
        Act stopIt = Act.risky("停止", () -> s.order(Order.STOP)).key(m.stopName());
        int bad = missing(a, s, hub);

        switch (st) {
            case IDLE -> {
                Act start = Act.main("开始", () -> s.order(Order.START));
                if (!mover && s.pearl.phase() != PearlFlow.Phase.OFF) rows.add(Rows.hero(s.pearl.phase().label, GOOD, "马上就好。", List.of(stopIt)));
                else if (a.role == Session.Role.NONE) rows.add(Rows.hero("先选这个号干什么", WARN, "一个号拉珍珠，一个号搬东西。", List.of(Act.main("去选", () -> go(Page.SETUP)))));
                else if (bad > 0) rows.add(Rows.hero("还差 " + bad + " 步", WARN, "把下面打叉的弄好，就能开始。", List.of(start)));
                else rows.add(Rows.hero("可以开始了", GOOD, "点开始，两个号一起开工。", List.of(start)));
            }
            case STARTING -> rows.add(Rows.hero("正在叫醒另一个号", WARN, "它一回话就开工。", List.of(stopIt)));
            case RUNNING -> {
                String wait = mover ? s.mover.waiting() : "";
                List<Act> l = new ArrayList<>();
                MoverFlow.Phase p = s.mover.phase();
                if (mover && p == MoverFlow.Phase.HIDE) l.add(Act.main("现在就回去", s.mover::hurry));
                l.add((l.isEmpty() ? Act.main("暂停", () -> s.order(Order.PAUSE)) : Act.of("暂停", () -> s.order(Order.PAUSE))).key(m.pauseName()));
                l.add(stopIt);
                rows.add(Rows.hero(mover ? p.label : s.pearl.phase().label, wait.isEmpty() ? GOOD : WARN, !wait.isEmpty() ? wait + (p == MoverFlow.Phase.STAY ? "。弄好它，或者在旁边放一张新床，会自己接着走。" : "。")
                    : mover ? "第 " + s.mover.round() + " 趟" : "一直守着机关，搬运号一叫就拉", l));
            }
            default -> {
                String why = m.why();
                if (s.returning()) {
                    rows.add(Rows.hero("掉线停下来了", WARN, why + (why.contains("自己接着搬") ? "。" : "。两个号都到位以后会自己接着搬，不用点。"), List.of(Act.main("现在就继续", () -> s.order(Order.RESUME)).key(m.pauseName()), stopIt)));
                    break;
                }
                rows.add(Rows.hero("停下来了", BAD, why + (why.endsWith("继续") ? "，会接着刚才的往下做。" : why.contains("点继续") ? "。" : "。处理好以后点继续，会接着刚才的往下做。"),
                    List.of(Act.main("继续", () -> s.order(Order.RESUME)).key(m.pauseName()), stopIt)));
            }
        }
        if (!m.lastAlarm().isEmpty() && !(st == Session.State.PAUSED && m.lastAlarm().contains(s.reason()))) {
            long ago = (System.currentTimeMillis() - m.lastAlarmAt()) / 1000;
            rows.add(issue(WARN, (ago < 60 ? ago + " 秒" : ago / 60 + " 分钟") + "前提醒过：" + m.lastAlarm(), Act.of("知道了", m::clearAlarm)));
            rows.add(space(0.4));
        }

        boolean going = st == Session.State.RUNNING || st == Session.State.PAUSED;
        Stop now = !going ? null : mover ? Stop.of(s.mover.phase()) : Stop.of(hub.buddyDoing());
        if (now != null || !going) stop = now;
        rows.add(Rows.route(stop, st == Session.State.PAUSED ? BAD : Look.MOVER.accent, a.cfg.pearlFirst));

        int[] n = mover ? m.tally() : hub.buddyNumbers();
        if (n != null && (going || n[1] > 0)) {
            String[] t = Meter.time(n[3]);
            List<Fact> l = new ArrayList<>(List.of(new Fact(String.valueOf(n[0]), "盒已搬"), new Fact(String.valueOf(n[1]), "趟跑完")));
            if (n[2] > 0) l.add(new Fact(String.valueOf(n[2]), "盒/小时"));
            l.add(new Fact(t[0], t[1]));
            rows.add(Rows.facts(l));
        }

        if (a.role != Session.Role.NONE) {
            String b = hub.buddyDoing();
            // 原因上面已经写了，不用再写一遍
            if (st == Session.State.PAUSED && b.startsWith("已暂停")) b = "已暂停";
            rows.add(Rows.who(other(a.role).accent, "另一个号　" + (a.partner.isEmpty() ? "还不知道是谁" : a.partner), hub.status() + (b.isEmpty() ? "" : "　" + b)));
        }
        if (mover && !a.sources.isEmpty()) rows.add(text(chests(a, s), 0));
        if (n != null && n[4] > 0 && (going || n[1] > 0)) {
            if (!mover && n[5] == n[4]) rows.add(issue(WARN, "放货的箱子 " + n[4] + " 个都放满了", Act.of("再选几个", () -> m.pick(Picker.Mode.OUTPUTS))));
            else rows.add(text("放货的箱子 " + n[4] + " 个" + (n[5] > 0 ? "，放满了 " + n[5] + " 个" : "") + "。", 0));
        }
        if (n != null && (n[6] >= 0 || n[7] >= 0) && (going || n[1] > 0))
            rows.add(text((n[6] >= 0 ? "正在用的珍珠盒里还有 " + n[6] + " 颗" : "") + (n[6] >= 0 && n[7] >= 0 ? "，" : "") + (n[7] >= 0 ? "放货的箱子还能放 " + n[7] + " 盒" : "") + "。", 0));
        if (st == Session.State.IDLE && a.role != Session.Role.NONE) {
            rows.add(head(bad > 0 ? "还差这些" : "开工前检查"));
            issues(a, s, hub, false);
        } else if (st == Session.State.PAUSED || st == Session.State.RUNNING) noisy();
        // 会真的把人拉回家，所以不和「开始」放在一起，免得点错
        if ((st == Session.State.IDLE || st == Session.State.PAUSED) && a.chamber != null) {
            rows.add(space(0.5));
            rows.add(setting("单独拉一次珍珠", "不自动跑，只把搬运号拉回家一次。一样会先核对机关，不对就不拉。", Rows.button(Act.of("拉一次", () -> s.order(Order.PULL)))));
        }
        List<BanyunModule.Said> l = m.recent();
        if (l.isEmpty()) return;
        rows.add(head("最近的消息"));
        for (BanyunModule.Said q : l) rows.add(Rows.note(q.time(), q.text(), q.kind() == 0 ? 0 : q.kind() == 1 ? WARN : BAD));
    }

    private static Look other(Session.Role r) {
        return r == Session.Role.MOVER ? Look.PEARL : r == Session.Role.PEARL ? Look.MOVER : Look.NONE;
    }

    private static String chests(Account a, Session s) {
        int unknown = 0, empty = 0, bad = 0, left = 0;
        for (var c : a.sources) {
            int n = s.mover.leftIn(c);
            if (n == -2) bad++;
            else if (n == -1) unknown++;
            else if (n == 0) empty++;
            else left += n;
        }
        return "选了 " + a.sources.size() + " 个箱子" + (empty > 0 ? "，搬空了 " + empty + " 个" : "") + (unknown > 0 ? "，还没开过 " + unknown + " 个" : "")
            + (left > 0 ? "，开过的里面还有 " + left + " 盒" : "") + (bad > 0 ? "，打不开 " + bad + " 个" : "") + "。";
    }

    /** 还差几步才能开始。 */
    private int missing(Account a, Session s, Hub hub) {
        int n = 0;
        if (!hub.direct() && (a.link == Link.Mode.LOCAL_ONLY || a.partner.isEmpty())) n++;
        if (a.chamber == null) n++;
        if (a.role == Session.Role.MOVER) {
            if (a.sources.isEmpty()) n++;
            else if (a.chamber != null && s.mover.problem() != null) n++;
        } else if (a.role == Session.Role.PEARL && a.chamber != null && s.pearl.problem() != null) n++;
        return n;
    }

    /** 逐条检查。没弄好的排前面。all 是把所有可能的句子都列出来，提前准备字形用。 */
    private void issues(Account a, Session s, Hub hub, boolean all) {
        List<Row> bad = new ArrayList<>(), good = new ArrayList<>();
        boolean mover = a.role == Session.Role.MOVER;
        if (hub.direct()) good.add(issue(GOOD, "和另一个号连上了", null));
        else if (a.link != Link.Mode.LOCAL_ONLY && !a.partner.isEmpty())
            good.add(issue(a.link == Link.Mode.DM_ONLY ? GOOD : WARN, a.link == Link.Mode.DM_ONLY ? "和 " + a.partner + " 用私信联系" : "还没和另一个号直连上。也能开始，会先用私信联系", null));
        else bad.add(issue(BAD, "还没和另一个号连上。在另一个客户端也按 " + m.panelName() + " 打开面板，选另一种账号", null));

        Act toPick = Act.of("去选", () -> go(Page.SETUP));
        if (a.chamber == null) bad.add(mover ? issue(BAD, "还没收到珍珠点。在珍珠号上选好，会自动传过来", null) : issue(BAD, "还没选珍珠点", toPick));
        else {
            good.add(issue(GOOD, "珍珠点：" + a.chamber.title(), null));
            int n = a.chamber.outputs.size();
            if (n > 0 || all) good.add(mover && a.sources.size() > n
                ? issue(WARN, "放货的箱子可能不够：要搬 " + a.sources.size() + " 个大箱子，只选了 " + n + " 个来放", null)
                : issue(GOOD, "放货的箱子：选了 " + n + " 个，最多放 " + n * Picker.EACH + " 盒", null));
        }

        if (mover || all) {
            if (a.sources.isEmpty()) bad.add(issue(BAD, "还没选要搬的箱子", toPick));
            String lost = m.game().missing(), p = s.mover.problem();
            if (lost != null) bad.add(issue(BAD, lost, null));
            else if (p != null && a.chamber != null && !a.sources.isEmpty()) bad.add(issue(BAD, p, null));
        }
        if ((!mover || all) && a.chamber != null) {
            String p = s.pearl.problem();
            if (p != null) bad.add(issue(BAD, p, null));
            else good.add(s.pearl.armed() ? issue(GOOD, "机关正常，里面有一颗认得的珍珠", null) : issue(WARN, "机关正常，但里面没有珍珠。让搬运号站在自己基地再开始，它会先放一颗", null));
        }
        rows.addAll(bad);
        noisy();
        rows.addAll(good);
    }

    /** 开着会捣乱的功能。 */
    private void noisy() {
        List<String> l = m.trouble();
        if (!l.isEmpty()) rows.add(issue(WARN, "这些开着会捣乱：" + String.join("；", l), Act.of("一次关掉", m::calmTrouble)));
        List<String> r = BanyunModule.RUSHER ? m.rusher() : List.of();
        if (!r.isEmpty()) rows.add(issue(WARN, "RusherHack 里这些开着会捣乱，要去它的菜单里关掉（关掉几分钟后这里才会变）：" + String.join("；", r), null));
    }

    // ------------------------------------------------------------------ 准备

    private void partner(String s) {
        String t = s.strip();
        if (t.equals(m.account().partner) || !t.isEmpty() && !t.matches("[A-Za-z0-9_]{1,16}")) return;
        m.account().partner = t;
        m.save();
    }

    private void setup(Account a) {
        Look p = Look.PEARL, q = Look.MOVER;
        rows.add(Rows.cards(
            new Card(Items.ENDER_PEARL, p.accent, p.dark, "触发珍珠账号", "守在自己基地的珍珠点旁边，把搬运号拉回家。", a.role == Session.Role.PEARL, () -> m.role(Session.Role.PEARL)),
            new Card(Items.SHULKER_BOX, q.accent, q.dark, "搬运物资账号", "在两个基地之间来回跑：装货、卸货、放新珍珠。", a.role == Session.Role.MOVER, () -> m.role(Session.Role.MOVER))));
        if (a.role == Session.Role.NONE) {
            rows.add(space(0.3));
            rows.add(text("先点一张卡片，选这个号干什么。另一个客户端选另一张。", 0));
            return;
        }
        rows.add(partnerRow(a));
        if (a.role == Session.Role.PEARL) pearlSetup(a);
        else moverSetup(a);
    }

    /** 另一个号是谁。连上了就只显示名字，没连上才需要自己填。 */
    private Row partnerRow(Account a) {
        boolean direct = m.hub().direct();
        return setting("另一个号", direct ? "已经连上了，不用管。" : "两个客户端在同一台电脑上，会自动连上、自动填好名字。只用私信联系时才需要自己填。", new Control() {
            @Override
            public int width(Size z) {
                return z.em(12);
            }

            @Override
            public void draw(Brush b, int x, int y, int h) {
                Size z = b.z;
                int t = Rows.tall(z), ty = y + (h - t) / 2;
                String s = direct ? a.partner : name.getValue();
                if (direct) {
                    b.mid(z.body, s, x + width(z) - Ink.width(z.body, s) - z.em(0.3), ty, t, GOOD);
                    return;
                }
                boolean on = name.isFocused();
                b.plate(x, ty, width(z), t, z.cut, on ? b.k.accent : b.k.line, b.k.raised);
                int tx = x + z.em(0.7);
                b.mid(z.body, s.isEmpty() && !on ? "点这里填名字" : s, tx, ty, t, s.isEmpty() ? b.k.soft : b.k.ink);
                if (on && ticks / 6 % 2 == 0) {
                    int cx = tx + Ink.width(z.body, s.substring(0, Math.min(s.length(), name.getCursorPosition())));
                    b.fill(cx, ty + z.em(0.4), z.hair, t - z.em(0.8), b.k.ink);
                }
                seen = true;
                name.visible = true;
                name.setRectangle(width(z) / z.grid, t / z.grid, x / z.grid, ty / z.grid);
            }

            @Override
            public boolean click(Size z, int mx, int my, int h) {
                return false; // 输入框自己会接
            }

            @Override
            public void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, "点这里填名字" + a.partner);
            }
        });
    }

    private void pearlSetup(Account a) {
        Chamber c = a.chamber;
        rows.add(space(0.3));
        rows.add(step(1, c != null, true, "选珍珠点（最重要，别选错）",
            c == null ? "站到你平时拉珍珠的位置，点下面的按钮，再右键那个珍珠点的牌子。它会检测两秒，把珍珠坐标和扔的人写给你看，对得上再点确定。" : "",
            c == null ? "" : c.title() + "，活板门在 " + c.door + (c.armedOpen ? "，开着待命" : "，关着待命") + (c.pearlAt.isEmpty() ? "。选的时候里面还没有珍珠。" : "。你确认的珍珠在 " + c.pearlAt + "。"),
            List.of(new Act(c == null ? "选珍珠点" : "重新选", "", c == null ? Kind.MAIN : Kind.PLAIN, !m.busy(), () -> m.pick(Picker.Mode.CHAMBER)))));

        int n = c == null ? 0 : c.outputs.size();
        int[] got = m.hub().buddyNumbers();
        List<Act> l = new ArrayList<>(List.of(new Act("一个个选", "", c != null && n == 0 ? Kind.MAIN : Kind.PLAIN, c != null, () -> m.pick(Picker.Mode.OUTPUTS)),
            Act.of("附近全选", () -> m.storeNear(NEAR)).when(c != null)));
        if (n > 0) l.add(Act.risky("清空", m::clearStores));
        rows.add(step(2, n > 0, false, "选放货的箱子（不选也行）",
            c == null ? "先选好上面的珍珠点，再来选这个。" : n > 0 ? "搬运号只往这些箱子里放，从近到远。点「一个个选」可以接着加，也可以点掉选错的。" : "选好以后，搬运号只往这些箱子里放，从近到远。不选的话它自己找，会慢一些。\n一个个选：右键看得见的大箱子，不用走过去。按住右键扫过去能连着选，再点一次是取消。\n附近全选：周围 " + NEAR + " 格的大箱子一次选上。",
            n == 0 ? "" : "选了 " + n + " 个大箱子，最多放 " + n * Picker.EACH + " 盒。" + (got == null ? "等两个号直连上，会自动传给搬运号。" : got[4] == n ? "搬运号收到了。" : "正在传给搬运号。") + (got != null && got[5] > 0 ? "已经放满了 " + got[5] + " 个。" : ""), l));
    }

    private void moverSetup(Account a) {
        boolean picked = !a.sources.isEmpty();
        rows.add(space(0.3));
        List<Act> l = new ArrayList<>(List.of(new Act("一个个选", "", picked ? Kind.PLAIN : Kind.MAIN, true, () -> m.pick(Picker.Mode.SOURCES)), Act.of("附近全选", () -> m.pickNear(NEAR))));
        if (picked) l.add(Act.risky("清空", m::clearSources).when(!m.busy()));
        rows.add(step(1, picked, true, "选要搬的箱子", "只拿箱子里的潜影盒，别的不动。\n一个个选：右键看得见的大箱子，不用走过去，也不会真的打开。按住右键扫过去能连着选，再点一次是取消。\n附近全选：周围 " + NEAR + " 格的大箱子一次选上。",
            picked ? "选了 " + a.sources.size() + " 个大箱子。" : "", l));
        rows.add(step(2, a.chamber != null, true, "珍珠点", a.chamber == null ? "不用在这里选。在珍珠号上选好，两个号连上后会自动传过来。" : "",
            a.chamber == null ? "还没收到。" : "收到了：" + a.chamber.title() + "，活板门在 " + a.chamber.door + "。", List.of()));
        int n = a.chamber == null ? 0 : a.chamber.outputs.size();
        boolean home = !a.home.isEmpty();
        if (n > 0) rows.add(step(3, true, false, "放货的箱子", "", "珍珠号选了 " + n + " 个，只往这些里面放，最多放 " + n * Picker.EACH + " 盒。", List.of()));
        else rows.add(step(3, home, false, "放货的箱子（可以不管）", "可以在珍珠号上选好，会自动传过来。没选的话，搬运号到家后自己找，找到就记住。基地里加了箱子、挪了箱子，点一下重新找。",
            home ? "记住了 " + a.home.size() + " 个箱子。" : "", home ? List.of(Act.of("重新找", m::clearHome).when(!m.busy())) : List.of()));
    }

    // ------------------------------------------------------------------ 参数

    private void num(String label, int value, String unit, int step, IntConsumer set, String what) {
        rows.add(setting(label, what, count(value + unit, () -> change(set, value - step), () -> change(set, value + step))));
    }

    private void change(IntConsumer set, int v) {
        set.accept(v);
        m.account().cfg.clamp();
        m.save();
    }

    private void flip(String label, boolean on, Runnable r, String what) {
        rows.add(setting(label, what, toggle(on, () -> {
            r.run();
            m.save();
        })));
    }

    private void pick(String label, List<String> l, int at, IntConsumer set, String what) {
        rows.add(setting(label, what, cells(l, at, i -> {
            set.accept(i);
            m.save();
        })));
    }

    private void params() {
        Account a = m.account();
        Cfg c = a.cfg;
        rows.add(head("常用的"));
        pick("搬货速度", List.of("稳", "标准", "快"), c.click == 4 ? 0 : c.click == 3 ? 1 : c.click == 2 ? 2 : -1, i -> c.click = 4 - i, "多快点一格。标准一秒点 5 格；快一秒点 7 格，一小时大约能多搬两成。东西老是被服务器退回来，就调稳一点。");
        flip("到家先放珍珠", c.pearlFirst, () -> c.pearlFirst = !c.pearlFirst, "先放好新珍珠再卸货，卸货的时候两个号一直盯着它，每趟能省几秒，但要留一格拿珍珠，每趟少带 1 盒。关掉就是先卸货、最后放珍珠。");
        flip("用末影箱", c.useEnder, () -> c.useEnder = !c.useEnder, "每趟多带 27 盒。两边基地都要有末影箱，少一边就自动不用。");
        flip("搬完留在家", c.stayAtEnd, () -> c.stayAtEnd = !c.stayAtEnd, "最后一趟卸完货就留在自己基地。关掉的话会再自杀回目标基地。");
        flip("安静开箱", a.silent, () -> a.silent = !a.silent, "开箱时不弹出箱子界面。想看着它搬就关掉。");
        pick("状态栏", List.of("不要", "左上", "中间", "右上"), !a.hud ? 0 : a.hudMid ? 2 : a.hudRight ? 3 : 1, i -> {
            a.hud = i > 0;
            a.hudMid = i == 2;
            a.hudRight = i == 3;
        }, "平时在屏幕上显示现在在做什么。挡住别的东西就换个地方。");
        flip("箱子画框", a.boxes, () -> a.boxes = !a.boxes, "绿框是要搬的，蓝框是放货的，搬空或者放满了变灰，打不开变红。活板门是青色框。");
        flip("提醒声音", a.sound, () -> a.sound = !a.sound, "需要你处理的时候响一声。");
        rows.add(space(0.6));
        rows.add(fold("不常用的（不懂就别动）", more, () -> more = !more));
        if (!more) return;

        rows.add(head("安全"));
        flip("防拉错", c.strict, () -> c.strict = !c.strict, "机关里必须正好一颗、而且是认得的珍珠才拉。建议一直开着。");
        num("盯新珍珠", c.watch / 20, " 秒", 1, v -> c.watch = v * 20, "新珍珠放下以后，两个号各自要连续盯多久都没事，搬运号才能自杀。");
        flip("结束前再查一遍", c.recheck, () -> c.recheck = !c.recheck, "全部搬完前，把拿空的箱子和末影箱再开一遍，确认一盒不剩才收工。");
        flip("水柱浅也照扔", c.shallowOk, () -> c.shallowOk = !c.shallowOk, "平时关着。算出来珍珠会砸到水底就不扔，因为那样会马上触发，珍珠就没了。只有你亲手在这里扔过很多次都没事，才打开。两个号都要开。");

        rows.add(head("快慢和距离"));
        num("点击间隔", c.click, " 刻", 1, v -> c.click = v, "每点一格之后停几刻，20 刻是 1 秒。上面的「搬货速度」改的就是这个数。");
        num("复查等待", c.confirm, " 刻", 2, v -> c.confirm = v, "要等服务器确认的时候，安静多久才算没被退回来。");
        num("落地等待", c.settle, " 刻", 5, v -> c.settle = v, "传送或复活后至少先等多久再动。");
        num("找末影箱", c.enderRadius, " 格", 4, v -> c.enderRadius = v, "多远以内的末影箱可以用。");
        num("找存放箱子", c.homeRadius, " 格", 4, v -> c.homeRadius = v, "珍珠点周围多远以内的大箱子可以放货。");
        num("找珍珠盒", c.pearlBoxRadius, " 格", 1, v -> c.pearlBoxRadius = v, "珍珠点周围多远以内找装着末影珍珠、放在地上的潜影盒。");
        num("目标基地范围", c.sourceRange, " 格", 16, v -> c.sourceRange = v, "离选中的箱子多近才算在目标基地。床离仓库很远就调大。");

        rows.add(head("两个号怎么联系"));
        pick("联系方式", List.of("自动", "只直连", "只私信"), a.link == Link.Mode.AUTO ? 0 : a.link == Link.Mode.LOCAL_ONLY ? 1 : 2, i -> {
            if (!m.busy()) a.link = i == 0 ? Link.Mode.AUTO : i == 1 ? Link.Mode.LOCAL_ONLY : Link.Mode.DM_ONLY;
        }, "两个客户端在同一台电脑上，用「只直连」就好，一条私信都不发。「自动」是连不上的时候改用 2b2t 的私信，发多了可能被当成刷屏禁言。私信里只有短暗号，不会有坐标。");
        num("直连端口", a.port, "", 1, v -> a.port = Math.max(1024, Math.min(65535, v)), "两个号要一样。被别的程序占用了才需要换。");
        flip("藏起暗号私信", a.hideWhispers, () -> a.hideWhispers = !a.hideWhispers, "两个号互发的暗号不显示在聊天栏，只显示翻译好的中文提示。");

        rows.add(head("显示"));
        rows.add(setting("关掉旁白", "旁白是游戏自带的读屏幕的声音。双开时两边要排队念，一开界面就整个卡住，所以建议一直关掉它。", toggle(m.voiceOff(), m::flipVoice)));
        pick("面板的字", List.of("自带的", "游戏原来的"), a.plainFont ? 1 : 0, i -> a.plainFont = i == 1, "面板上的字显示不出来、或者样子很怪，就换成游戏原来的。看不清面板的话，聊天栏打 .搬运 字体 也能换。");
        rows.add(setting("Meteor 菜单里中文是空白", "点一下，让 Meteor 改用游戏自己的字体，就能看到中文了。", Rows.button(Act.of("修好它", m::plainFont))));
        rows.add(setting("恢复默认", "这一页全部改回原来的样子。珍珠点和选好的箱子不会动。", Rows.button(Act.risky("恢复默认", m::defaults).when(!m.busy()))));
    }

    // ------------------------------------------------------------------ 应急

    /** 十以内一次加减一，再大就一次五个。 */
    private void far(String label, int value, String unit, IntConsumer set, String what) {
        rows.add(setting(label, what, count(value + unit, () -> change(set, value - (value <= 10 ? 1 : 5)), () -> change(set, value + (value < 10 ? 1 : 5)))));
    }

    /** @param all 把所有可能出现的字都列出来，提前准备字形用 */
    private void care(boolean all) {
        Account a = m.account();
        Cfg c = a.cfg;
        boolean mover = a.role == Session.Role.MOVER;
        rows.add(space(0.2));
        rows.add(text("搬运号在别人基地里碰到事，会照下面这些自己应付。都已经设好了，一般不用改。", 0));
        if (!mover || all) rows.add(text("前面几样都在搬运号的这一页里改。这个号只要管掉线和手机通知。", 0));
        if (mover || all) {
            rows.add(head("被打、受伤"));
            num("血少于多少回家", c.blood, " 点", 1, v -> c.blood = v, "满血是 20 点，一颗心是 2 点。被人打、苦力怕贴过来、掉进岩浆，不管血多少都马上回家，货一起带走。被珍珠拉一下要掉 5 点，所以别调太低。调到 0 是都不管。");
            far("被人打了躲多久", c.hide, " 分钟", v -> c.hide = v, "卸完货先在家躲一会再去。连着几次都被打的话，一次比一次躲得久。急着回去，在「总览」里点「现在就回去」。");
            num("连着几次就停", c.tries, " 次", 1, v -> c.tries = v, "连着这么多次都被人打回来，或者连着死了这么多次还不行，就停下来叫你。");
            rows.add(head("床和盒子"));
            flip("看着床", c.bed, () -> c.bed = !c.bed, "每次回家前看一眼复活的那张床，地狱里看重生锚。没了、堵住了、旁边多了岩浆就不自杀。32 格内有别的床会自己换过去；重生锚快没电，会从旁边 8 格内、放在地上的潜影盒里拿萤石充。");
            if (c.bed || all) pick("床坏了怎么办", List.of("原地等我", "带货回家"), c.stay ? 0 : 1, i -> c.stay = i == 0, "旁边也没有别的床的时候。原地等：站在那里等你来放一张新的，有危险照样回家。带货回家：你得自己再把它带过去。");
            flip("捡地上的盒子", c.fetch, () -> c.fetch = !c.fetch, "意外死了会回去捡掉的盒子，箱子被炸、掉出来的也捡。掉在地上五分钟就会消失。");
            num("珍珠少于几颗提醒", c.stock, " 颗", 1, v -> c.stock = v, "说的是珍珠盒里剩的，一趟用一颗。放货的箱子快满了也会提前说。");
        }
        rows.add(head("掉线"));
        flip("自己连回去", c.rejoin, () -> c.rejoin = !c.rejoin, "搬到一半掉线，会自己重连、排队，两个号都到位以后接着搬。两个号都要开着。你自己点的退出不算。");
        rows.add(head("手机通知"));
        Phone p = m.phone();
        rows.add(setting("发到手机", "停下来、被打、掉线、搬完的时候发一条到你手机。免费，不用注册。消息里不写坐标，也不写在哪个服。两个窗口开一边就行。", toggle(p.on(), p::flip)));
        if (!p.on() && !all) return;
        boolean ntfy = p.kind() == Phone.Kind.NTFY || all;
        List<Act> l = new ArrayList<>(List.of(Act.main("发一条试试", p::test)));
        if (ntfy) l.add(Act.of("复制这串字", () -> minecraft.keyboardHandler.setClipboard(p.topic())));
        if (ntfy) l.add(Act.of("换一串", p::renew));
        l.add(Act.of("用剪贴板里的链接", () -> {
            String no = p.use(minecraft.keyboardHandler.getClipboard());
            if (no == null) m.info("好了，以后发到 " + p.kind().label);
            else m.warn(no);
        }));
        String at = p.state(), other = "想用 Bark、Server 酱或者 Discord 的话，先复制它给你的链接，再点「用剪贴板里的链接」。", last = at.isEmpty() ? "" : "\n" + at + "。";
        if (ntfy) rows.add(Rows.phone(Qr.of(p.link()), p.topic(), List.of("1　手机装一个 ntfy，苹果和安卓的应用商店里都有。\n2　打开它点加号，把下面这串字填进去，点订阅" + (p.host().isEmpty() ? "。" : "，服务器填 " + p.host() + "。"),
            "3　点「发一条试试」，手机响了就好了。\n懒得打字，就用手机相机扫左边的码，网页里能复制这串字。这串字别给别人，知道它就能看到消息。" + last, other), l));
        if (!ntfy || all) rows.add(Rows.phone(null, p.kind().label, List.of("现在发到", "点「发一条试试」，手机响了就好了。" + last, other), l));
    }

    // ------------------------------------------------------------------ 说明

    private static final String[] QUESTIONS = {
        "第一次用，怎么开始？", "两个基地要准备什么？", "停下来了怎么办？", "在别人基地里碰到事会怎么做？", "会不会拉错、放错珍珠？", "会不会丢东西？", "挂机前要注意什么？", "珍珠点认哪几种造法？", "快捷键和口令", "游戏卡的时候看这里"
    };
    /** 「游戏卡的时候看这里」是第几条，它里面的数字一直在变。 */
    private static final int SMOOTH = 9;

    private void help() {
        for (int i = 0; i < QUESTIONS.length; i++) {
            int q = i;
            rows.add(fold(QUESTIONS[i], open == i, () -> open = open == q ? -1 : q));
            if (open == i) {
                rows.add(space(0.3));
                answer(i);
                rows.add(space(0.6));
            }
        }
    }

    private void say(String mark, String s) {
        rows.add(item(mark, s));
    }

    private void answer(int i) {
        String key = m.panelName();
        switch (i) {
            case 0 -> {
                say("1", "两个客户端都登录好。各按一次 F3 + P，看到「失去焦点时暂停：关闭」，这样切窗口时游戏不会停。");
                say("2", "两边都按 " + key + " 打开面板，在「准备」里各选一种账号。同一台电脑上，几秒内会自动连上。");
                say("3", "珍珠号：站到平时拉珍珠的位置，点「选珍珠点」，右键牌子，对一下弹窗里的珍珠坐标和扔的人，没错再点确定。");
                say("4", "想指定货放在哪些箱子里，就在珍珠号上接着点第 2 步的「一个个选」。不选也行，搬运号会自己找。");
                say("5", "搬运号：站在目标基地，点「一个个选」，右键要搬的大箱子。第一次先只选一个箱子，试跑一趟。");
                say("6", "回到「总览」，点「开始」。在搬运号聊天栏打 /w 珍珠号 start 也行。");
            }
            case 1 -> {
                say("", "目标基地：搬运号先睡过床，重生点要在这里，床别被挡住。有末影箱的话每趟多带 27 盒。");
                say("", "自己基地：有空位的大箱子，一个末影箱。珍珠点旁边放一个装着末影珍珠的潜影盒，要放在地上，不是收在箱子里。水柱边上要有能站人的平地。");
                say("", "机关里还没有搬运号的珍珠也没关系：让搬运号站在自己基地再点开始，它会先放好第一颗。");
            }
            case 2 -> {
                say("", "看「总览」里红色那一块写的原因，照着处理好，再点「继续」。它会先看自己在哪、身上有什么，接着往下做，不会从头来。");
                say("", "掉线了：会自己连回去，两个号都到位以后接着搬，不用你点。");
                say("", "游戏整个崩了：重开游戏，进服以后在搬运号上点「继续」，会接着上次的往下搬。");
            }
            case 3 -> {
                say("", "被打、血少了、苦力怕贴过来、掉进岩浆、被方块围住：马上让珍珠号拉回家，身上的货一起带走。被人打的话，卸完货在家躲十分钟再去；连着三次就停下来叫你。");
                say("", "死了：珍珠还在，不会丢。它会马上起来，回原地把掉的盒子捡回来。血太少、撑不到家的时候，会故意不拉珍珠，就是为了把它留住。");
                say("", "床：每次走之前看一眼。没了、堵住了、旁边多了岩浆就不自杀。旁边有别的床会自己换过去，没有的话就站在原地等你来弄。床旁边多放一两张备用的最好。");
                say("", "重生锚快没电：从旁边八格内、放在地上的潜影盒里拿萤石充上。");
                say("", "服务器卡住了：在原地等，不点箱子、不扔珍珠、不自杀，缓过来再接着做。");
                say("", "每一条都能在「应急」里改，也能在那里设好手机通知。");
            }
            case 4 -> {
                say("", "只点你选定的那个珍珠点。拉之前先核对牌子上的字、活板门，还有珍珠是不是你确认过的那颗，有一条不对就不拉，两个号一起停下。运行时你手滑点到活板门也会被拦住。");
                say("", "放珍珠前先按游戏的规则试算会掉到哪里，挑离边沿最远的角度。放好以后两个号一起盯着，都确认它稳稳待着，搬运号才会自杀。没放好就两个号一起停下。");
            }
            case 5 -> {
                say("", "自杀前会再开一次箱子，让服务器把背包重新发一遍，确认身上一盒都没有才自杀。");
                say("", "搬运号身上的装备会先脱下来放进箱子，因为每趟都要自杀。贵重的装备请提前自己收好。");
            }
            case 6 -> {
                say("", "窗口可以互相挡住，但不要最小化。电脑要设成不会自动睡眠。");
                say("", "人不在电脑前的话，先在「应急」最下面设好手机通知。电脑断网、关机的时候是发不出来的。");
                say("", "珍珠号会一直蹲在选好的那一格，被挤开会自己走回去。周围照亮，身上留点吃的。");
                say("", "别的外挂里会自己转头、自己走路、自己用东西的功能先关掉。Singularity 开了什么，这个插件看不到，要你自己看一眼；No Rotate 不用关。");
            }
            case 7 -> {
                say("", "牌子插在凸起的方块上，活板门贴在它侧面；或者牌子就在水柱正上方。");
                say("", "水面上那块活板门当盖子，水里那块碰到珍珠就触发。运行时盖子一直掀着，全部结束后，原来盖着的会盖回去。");
            }
            case 8 -> {
                say("", key + " 打开面板，" + m.pauseName() + " 暂停或继续，" + m.stopName() + " 全部停止。可以在 Meteor 菜单里改。");
                say("", "私信口令：/w 对方 start、pause、resume、stop，中文的 开始、暂停、继续、停止、拉珍珠 也行。只听另一个号的，别人发没用。");
                say("", "聊天栏指令：.搬运 打开面板，.搬运 开始、暂停、继续、停止。面板上的字不对劲就打 .搬运 字体，换成游戏原来的字。");
            }
            default -> {
                say("", "这个插件自己用掉的时间：" + Pace.text() + "游戏要有 60 帧，每帧最多能用 16 毫秒。");
                say("", String.format(Locale.ROOT, "你的游戏每做一个新字平均要 %.2f 毫秒，第一次画出来再加 %.2f 毫秒", Ink.cost(), Ink.drawCost()) + (Ink.left() > 0 ? "，还有 " + Ink.left() + " 个在慢慢准备。" : "，已经全部准备好了。"));
                say("", Pace.stall().isEmpty() ? "整个游戏停住过的话，这里会写停了多久、卡在谁那里。" : Pace.stall());
                say("", "详细记录在游戏文件夹 logs 里的 dadou-stall 文件，可以发给 Claude 看。");
                if (m.hub().swallowed() > 0) say("", "有 " + m.hub().swallowed() + " 条私信被服务器吞掉，已经自动重发过。");
            }
        }
    }
}
