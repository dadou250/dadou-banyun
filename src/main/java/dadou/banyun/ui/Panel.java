package dadou.banyun.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dadou.banyun.Account;
import dadou.banyun.BanyunModule;
import dadou.banyun.Hub;
import dadou.banyun.HuntModule;
import dadou.banyun.Meter;
import dadou.banyun.Pace;
import dadou.banyun.Phone;
import dadou.banyun.Picker;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Loot;
import dadou.banyun.core.Veil;
import dadou.banyun.core.Link;
import dadou.banyun.core.Qr;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.flow.Cfg;
import dadou.banyun.flow.MoverFlow;
import dadou.banyun.flow.PearlFlow;
import dadou.banyun.flow.Quota;
import dadou.banyun.flow.Session;
import dadou.banyun.hunt.HuntSet;
import dadou.banyun.hunt.Ringer;
import dadou.banyun.hunt.Still;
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
import net.minecraft.world.item.Item;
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

/** 中文面板。左边一列菜单：狩猎、物资搬运、两边都用得到的；右边是选中的那一页。 */
public final class Panel extends Screen {
    /** 菜单分三段。 */
    enum Group {
        HUNT("狩猎"), HAUL("物资搬运"), BOTH("通用");

        final String label;

        Group(String label) {
            this.label = label;
        }
    }

    enum Page {
        RADAR("雷达", Group.HUNT, Items.SPYGLASS), BOOK("本子", Group.HUNT, Items.WRITABLE_BOOK), FIND("找什么", Group.HUNT, Items.COMPASS), FLIGHT("飞行", Group.HUNT, Items.ELYTRA),
        MAIN("总览", Group.HAUL, Items.SHULKER_BOX), SETUP("准备", Group.HAUL, Items.CHEST), CARE("应急", Group.HAUL, Items.SHIELD), PARAMS("参数", Group.HAUL, Items.COMPARATOR),
        PHONE("手机", Group.BOTH, Items.BELL), RECORD("录制", Group.BOTH, Items.PAINTING), HELP("说明", Group.BOTH, Items.BOOK);

        final String label;
        final Group group;
        final Item icon;

        Page(String label, Group group, Item icon) {
            this.label = label;
            this.group = group;
            this.icon = icon;
        }
    }

    private static final String TITLE = "大豆的狩猎助手";
    private static final String REMOTE = "打开以后，发到手机的通知下面会多出几个按钮：进度、暂停、继续、退出、下一段。人不在电脑前也能管。「退出」会再问你一次才算数；出了问题才停下来的，手机上不能继续，要你回电脑前看过。"
        + "回话里不带坐标。只有用 ntfy 的时候能用。";
    private static final String TYPED = "在手机的 ntfy 里再订阅一个名字（点右边复制），往里面发字就行：进度、暂停、继续、退出、下一段、停下路线。这个名字别给别人。";
    private static final String RICH = "值钱的先搬：开工先把选中的箱子都打开看一眼，只看不拿，再从最值钱的箱子搬起（看的是箱子里平均每盒值多少，不是盒数），同一个箱子里也先拿值钱的盒子。先后是：不该有的东西、图腾、附魔金苹果、鞘翅、下界合金、装备、PvP 物资、烟花、附魔书、药水、"
        + "稀有的东西、食物、红石、方块材料。一个盒子里哪一类的东西过半，就算哪一类。箱子多的话，清点要多走一圈，慢几分钟。选「从近的搬起」就和以前一样。";
    private static final String SORT = "先在右边定好一类，再点上面的「一个个选」去选箱子：这以后选上的箱子就只放这一类，箱子上会写着。搬运号卸货的时候，每一类先放进它自己的箱子，放满了才放到什么都可以放的箱子里。"
        + "想改一个箱子放什么：先把它点掉，定好种类再选上。分了类，每一趟要多开几个箱子，会慢一点。不想分类，就一直留在「都可以放」。";
    private static final String NO_GENERAL = "注意：没有留「都可以放」的箱子。不是这几类的盒子、还有这几类放满以后多出来的盒子，会没地方放，搬运号到那时会停下来等你。至少再选一个「都可以放」的箱子。";
    /** 走不到的箱子下面的那句说明。 */
    private static final String LOST = "点「标出来」，每个走不到的箱子上面会竖一根红色的细柱子，离得远、隔着墙也看得见。把挡路的方块挖开，或者自己把里面的东西拿出来，它下一趟会再试。";
    /** 「最近的消息」里常见的字，提前准备字形用。 */
    private static final String SAID = "已和直连通搬运号到家了珍珠拉好，活板门恢复正在核对过（）第趟装满背包盒末影箱叫没装满最后一回目标基地跑新放稳复自杀卸完全部共时间暂停开始继续掉线暂等区块加载错误失败打不开箱子收到传来的点：。";
    /** 「附近全选」的半径。 */
    private static final int NEAR = 16;
    private static Page page = Page.RADAR;
    /** 「不常用的」展开了没有。 */
    private static boolean more;
    /** 「说明」里展开的是第几条。 */
    private static int open;

    private final BanyunModule m;
    private final HuntModule h;
    private final HuntPages hunt;
    private final List<Row> rows = new ArrayList<>();
    private Size z = Size.now();
    /** 面板的位置和大小、左边菜单多宽、能滚动的那一块的上下边，都是屏幕像素。 */
    private int x, y, w, high, side, top, bottom;
    private double scroll;
    private int total;
    private int ticks;
    private EditBox name, title, point;
    /** 输入框这一帧画出来了没有。 */
    private boolean seen, titled, typed;
    /** 最近一次看得出来的那一站。中间有些小步骤不属于哪一站，先停在上一站。 */
    private Stop stop;

    public Panel(BanyunModule module) {
        super(Component.literal(TITLE));
        this.m = module;
        this.h = module.hunt();
        this.hunt = new HuntPages(this, h);
    }

    /** 搬运正在跑、停下来了，就先看它怎么样了；不然停在上次看的那一页。 */
    public static Panel open(BanyunModule module) {
        if (module.isActive() && module.session().state() != Session.State.IDLE) page = Page.MAIN;
        else if (module.isActive() && page == Page.MAIN && module.account().role == Session.Role.NONE) page = Page.SETUP;
        Ink.remeasure();
        module.hunt().peek();
        return new Panel(module);
    }

    /** 直接翻到狩猎那几页。 */
    public static Panel hunt(BanyunModule module) {
        if (page.group != Group.HUNT) page = Page.RADAR;
        Ink.remeasure();
        module.hunt().peek();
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
            case 0 -> hunt.words(rows, z, to);
            case 1 -> main();
            case 2 -> setup(a);
            case 3 -> pearlSetup(a);
            case 4 -> moverSetup(a);
            case 5 -> issues(a, m.session(), m.hub(), true);
            case 6 -> {
                more = true;
                params();
            }
            case 7 -> {
                for (open = 0; open < HUNTING.length + QUESTIONS.length; open++) help();
            }
            case 8 -> {
                for (MoverFlow.Phase p : MoverFlow.Phase.values()) phase(z, p.label, to);
                for (PearlFlow.Phase p : PearlFlow.Phase.values()) phase(z, p.label, to);
                for (Session.State q : Session.State.values()) to.accept(z.body, q.label);
                for (Picker.Mode q : Picker.Mode.values()) {
                    to.accept(z.body, q.label);
                    to.accept(z.small, q.how);
                }
                to.accept(z.head, Picker.TITLES);
                to.accept(z.body, Picker.WORDS);
                to.accept(z.small, Picker.BRUSH + Picker.BRUSH_HOW);
                to.accept(z.head, Back.words());
                to.accept(z.body, Back.words());
            }
            case 9 -> {
                care(true);
                phonePage(true);
            }
            default -> {
                for (Page p : Page.values()) to.accept(z.body, p.label);
                for (Group g : Group.values()) to.accept(z.small, g.label);
                for (Session.Role r : Session.Role.values()) to.accept(z.small, r.label);
                to.accept(z.body, TITLE + Pace.WORDS + "第趟分钟小时秒前提醒过停下来了没在运行盒/，。：");
                to.accept(z.head, "先选这个号干什么还差步可以开始了停下来正在叫醒另一0123456789:");
                to.accept(z.small, SAID);
                to.accept(z.body, "按种类放的话家里可能放不下：还差盒，也就是个大箱子。不用停，让珍珠号再选几个「都可以放」的箱子就行");
                to.accept(z.small, NO_GENERAL);
                to.accept(z.body, NO_GENERAL);
                to.accept(z.small, RICH + SORT + "清点了个箱子，里面一共盒：。里面最多的东西：×、搬完、停下来的时候，会把搬回家的东西写成两个文件：一份 txt 给人看，一份 csv 能用表格打开。最新的一份已经写好了。现在定了种类的：第个只放；别的箱子什么都可以放。");
                for (Loot.Kind k : Loot.Kind.values()) {
                    to.accept(z.small, k.label);
                    to.accept(z.body, k.label);
                }
                to.accept(z.body, "搬的顺序从近的搬起值钱的先搬按种类放都可以放只放战利品清单打开文件夹这一轮搬回家的");
                to.accept(z.small, RECORDING + String.join("", UNSEEN) + "想用一个键来开关：在 Meteor 的菜单里右键「大豆的物资搬运助手」，给「record-key-录制模式」设一个键。按也能开关，不用打开面板。下面这一行里有一个假的坐标。打开录制模式，它就会变成黑块：基地在，离这里格。录制中" + Veil.BLOCK);
                to.accept(z.body, "录制模式试一下它管不到的，要你自己关这个插件写在屏幕上的坐标都盖住了。录完记得关掉。要录视频、开直播的时候，先把下面的开关打开。" + String.join("", UNSEEN) + Veil.BLOCK);
                to.accept(z.head, "正在录制没在录制" + Veil.BLOCK);
                to.accept(z.body, "想用一个键来开关：在 Meteor 的菜单里右键「大豆的狩猎助手」或者「大豆的物资搬运助手」（哪个开着就设哪个），给「record-key-录制模式」设一个键。");
                to.accept(z.small, "睡觉前点一下。先把该看的列给你看：两个号连着没有、手机通不通、珍珠够不够、家里放不放得下。你点了确定，再替你设好「搬完都退出」这几样。");
                to.accept(z.body, "我去睡了");
                to.accept(z.small, REMOTE + TYPED + "有的手机点了通知上的按钮没动静。选「打开网页」，点按钮会打开一个网页，网页一打开指令就发出去了，然后把网页关掉就行。换了以后，以前那些通知上的按钮就都不管用了。觉得名字被别人知道了的时候用。正在搬、或者正在飞路线，而且你离开电脑 10 分钟以上，才会发。说的是：搬了多少、还剩多少、预计几点搬完。");
                to.accept(z.body, "手机遥控在手机上发指令按钮点了没反应想自己打字发指令指令的名字换一个隔多久报一次进度直接发打开网页复制指令的名字换一个不报分钟正连着，手机上一点，这边马上收到正在连现在连不上会自己一直重试");
                to.accept(z.small, LOST + "「约」是估的：没开过的箱子，按开过的平均每个有几盒来算。开得越多越准。放货的箱子最多还能放（有的还没打开看过，先当它是空的）搬运号那边有个走不到或者打不开，先跳过了。到的面板上能看到是哪几个｜……还");
                to.accept(z.body, "家里可能放不下：还差盒，也就是个大箱子。不用停，让珍珠号再选几个放货的箱子就行有走不到或者打不开，先跳过了，别的照常搬标出来不标了约明天后月日hm");
                to.accept(z.body, "盒还没搬预计搬完还要");
                to.accept(z.head, "约明天后月日.hm :0123456789");
                to.accept(z.small, "这个号搬运号一共搬过盒，也就是个 dub，跑了趟，花了小时分钟。");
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
        w = z.snap(Math.max(z.em(20), Math.min(z.em(68), z.wide - edge * 2)));
        high = z.snap(Math.max(z.em(10), Math.min(z.em(41), z.high - edge * 2)));
        x = z.snap((z.wide - w) / 2);
        y = z.snap((z.high - high) / 2);
        side = z.snap(z.em(8.6));
        top = z.snap(y + headHigh() + z.em(0.7)) + z.grid;
        bottom = z.snap(y + high - z.em(0.8));
        name = new Box("另一个号的名字", 16);
        name.setValue(m.account().partner);
        name.setResponder(this::partner);
        addRenderableWidget(name);
        title = new Box("起个名字", 16);
        title.setValue(hunt.name());
        title.setResponder(hunt::rename);
        addRenderableWidget(title);
        point = new Box("路线上的点", 48);
        addRenderableWidget(point);
        build();
    }

    /** 只管打字，不自己画：画在哪一行、什么样子由面板来定。 */
    private final class Box extends EditBox {
        Box(String what, int most) {
            super(Panel.this.font, 0, 0, 10, 10, Component.literal(what));
            setMaxLength(most);
            visible = false;
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        }
    }

    /** 右边是一个输入框的一行。fixed 不是空的话，就只把它写出来，不能改。 */
    private Row field(String label, String what, EditBox box, String hint, String fixed, Runnable drawn) {
        return setting(label, what, new Control() {
            @Override
            public int width(Size z) {
                return z.em(13);
            }

            @Override
            public void draw(Brush b, int x, int y, int h) {
                Size z = b.z;
                int t = Rows.tall(z), ty = y + (h - t) / 2;
                if (!fixed.isEmpty()) {
                    b.mid(z.body, fixed, x + width(z) - Ink.width(z.body, fixed) - z.em(0.3), ty, t, GOOD);
                    return;
                }
                String s = box.getValue();
                boolean on = box.isFocused();
                b.plate(x, ty, width(z), t, z.cut, on ? b.k.accent : b.k.line, b.k.raised);
                int tx = x + z.em(0.7);
                b.mid(z.body, s.isEmpty() && !on ? hint : s, tx, ty, t, s.isEmpty() ? b.k.soft : b.k.ink);
                if (on && ticks / 6 % 2 == 0) {
                    int cx = tx + Ink.width(z.body, s.substring(0, Math.min(s.length(), box.getCursorPosition())));
                    b.fill(cx, ty + z.em(0.4), z.hair, t - z.em(0.8), b.k.ink);
                }
                drawn.run();
                box.visible = true;
                box.setRectangle(width(z) / z.grid, t / z.grid, x / z.grid, ty / z.grid);
            }

            @Override
            public boolean click(Size z, int mx, int my, int h) {
                return false; // 输入框自己会接
            }

            @Override
            public void words(Size z, BiConsumer<Ink.Face, String> to) {
                to.accept(z.body, hint + fixed);
            }
        });
    }

    /** 给本子里那一条起名字的那一行。 */
    Row naming(String hint) {
        return field("起个名字", "写了就用你起的名字，好记。", title, hint, "", () -> titled = true);
    }

    /** 往阶段飞行的路线里加一个点的那一行。 */
    Row stopping(String hint) {
        return field("加一个点", "填 x 和 z，中间用空格隔开，后面还能写个名字。填好按回车，或者点下面的「加上」。", point, hint, "", () -> typed = true);
    }

    /** 输入框里填的点。拿走以后输入框清空。 */
    String stopText() {
        String s = point.getValue();
        point.setValue("");
        return s;
    }

    /** 在填点的输入框里按回车，就是点「加上」。 */
    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (point != null && point.isFocused() && event.isConfirmation()) {
            m.safe(hunt::stopAdd);
            return true;
        }
        return super.keyPressed(event);
    }

    /** 换了一条，输入框里的字也要跟着换。 */
    void retitle(String s) {
        if (title != null && !title.getValue().equals(s)) title.setValue(s);
        if (title != null && title.isFocused()) clearFocus();
    }

    void go(Page p) {
        page = p;
        scroll = 0;
        rebuildWidgets();
    }

    /** 回到这一页的最上面。 */
    void rise() {
        scroll = 0;
    }

    BanyunModule haul() {
        return m;
    }

    private int pad() {
        return z.em(1.2);
    }

    /** 右边留一条给滚动条。 */
    private int inner() {
        return w - side - pad() * 2 - z.em(0.4);
    }

    /** 不自动把光标放进输入框：一打开就启动输入法会顿一下，按键也会误打进去。 */
    @Override
    protected void setInitialFocus() {
    }

    void build() {
        long since = Pace.start();
        rows.clear();
        m.safe(() -> {
            if (page.group == Group.HAUL && !m.isActive()) {
                rows.add(Rows.hero("搬运助手没打开", WARN, "两个号在两个基地之间搬潜影盒。要用的时候再打开它，平时关着也不影响狩猎。", List.of(Act.main("打开", m::toggle))));
                return;
            }
            switch (page) {
                case RADAR -> hunt.radar(rows);
                case BOOK -> hunt.book(rows);
                case FIND -> hunt.find(rows);
                case FLIGHT -> hunt.flight(rows);
                case MAIN -> main();
                case SETUP -> setup(m.account());
                case CARE -> care(false);
                case PARAMS -> params();
                case PHONE -> phonePage(false);
                case RECORD -> recordPage();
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
        // 「说明」页平时不会变，不用反复排
        if (++ticks % 10 == 0) {
            if (page != Page.HELP || open == HUNTING.length + SMOOTH) build();
            if (!name.isFocused() && !name.getValue().equals(m.account().partner)) name.setValue(m.account().partner);
        }
    }

    @Override
    public void onClose() {
        super.onClose();
        h.shot().clear();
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

    /** 搬运那几页跟着这个号是干什么的走，别的都是狩猎的颜色。 */
    private Look look() {
        return page.group == Group.HAUL ? Look.of(m.account().role) : Look.HUNT;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        long since = Pace.start();
        Look k = look();
        Brush b = new Brush(g, k, mx, my);
        b.plate(x, y, w, high, z.cut * 2, k.line, k.ground);
        header(b, k);
        menu(b, k);

        int left = x + side, view = bottom - top;
        b.clip(left, top, w - side, view);
        int wasX = b.mx;
        if (b.my < top || b.my >= bottom || b.mx < left) b.mx = -1;
        int ry = top - (int) scroll;
        seen = titled = typed = false;
        for (Row r : rows) {
            if (ry + r.height > top && ry < bottom) r.draw(b, left + pad(), ry);
            ry += r.height;
        }
        b.mx = wasX;
        b.unclip();
        hide(name, seen);
        hide(title, titled);
        hide(point, typed);

        if (total > view) {
            int t = Math.max(3, z.em(0.25)), bar = Math.max(z.em(2), view * view / total), by = top + (int) ((view - bar) * scroll / (total - view)), bx = x + w - z.em(0.55) - t;
            b.fill(bx, top, t, view, k.raised);
            b.fill(bx, by, t, bar, k.line);
        }
        b.done();
        super.extractRenderState(g, mx, my, delta);
        Pace.stop(Pace.Part.PANEL, since);
    }

    private void hide(EditBox e, boolean shown) {
        if (shown || !e.visible) return;
        e.visible = false;
        if (e.isFocused()) clearFocus();
    }

    private int headHigh() {
        return z.em(2.7);
    }

    private void header(Brush b, Look k) {
        int hh = headHigh(), icon = Math.min(16 * z.grid, z.em(2) / 16 * 16), tx = x + z.em(1);
        if (icon >= 16) {
            b.item(Items.SPYGLASS, tx, y + (hh - icon) / 2, icon);
            tx += icon + z.em(0.5);
        }
        b.mid(z.body, TITLE, tx, y, hh, k.ink);
        int left = tx + Ink.width(z.body, TITLE) + z.em(1.2);
        String who = m.me().isEmpty() ? minecraft.getUser().getName() : m.me();
        b.mid(z.small, who, left, y, hh, k.soft);
        // 两个功能现在开没开，不用翻页就看得到
        int right = closeX() - z.em(0.8);
        right = light(b, k, "搬运", m.isActive() && m.busy(), right, hh);
        right = light(b, k, "狩猎", h.isActive(), right, hh);
        if (Veil.on()) {
            // 正在录制：红的，一眼看得到
            int tw = Ink.width(z.small, "录制中"), o = z.em(0.5), lx = right - tw - o - z.em(0.4);
            b.fill(lx, y + (hh - o) / 2, o, o, BAD);
            b.mid(z.small, "录制中", lx + o + z.em(0.4), y, hh, BAD);
        }
        b.icon(Brush.CROSS, closeX(), y, z.em(2), hh, Math.max(1, z.em(0.13)), b.over(closeX(), y, z.em(2), hh) ? BAD : k.soft);
        b.fill(x + z.hair, y + hh, w - z.hair * 2, z.hair, k.line);
    }

    /** 一个小灯：亮着就是正在干活。返回下一个该从哪往左排。 */
    private int light(Brush b, Look k, String s, boolean on, int right, int hh) {
        String t = s + (on ? "中" : "停着");
        int tw = Ink.width(z.small, t), o = z.em(0.5), lx = right - tw - o - z.em(0.4);
        b.fill(lx, y + (hh - o) / 2, o, o, on ? GOOD : k.line);
        b.mid(z.small, t, lx + o + z.em(0.4), y, hh, on ? k.ink : k.soft);
        return lx - z.em(1.2);
    }

    private int closeX() {
        return x + w - z.em(2.4);
    }

    /** 左边菜单里每一行在哪。窗口矮的话排紧一点。 */
    private int menuTop(Page p) {
        int n = 0, g = 0;
        Group last = null;
        for (Page q : Page.values()) {
            if (q.group != last) {
                last = q.group;
                g++;
            }
            if (q == p) break;
            n++;
        }
        return y + headHigh() + z.em(0.5) + g * labelHigh() + n * itemHigh();
    }

    private int labelHigh() {
        return z.em(1.9);
    }

    private int itemHigh() {
        return Math.min(z.em(2.4), (high - headHigh() - z.em(1) - labelHigh() * Group.values().length) / Page.values().length);
    }

    private void menu(Brush b, Look k) {
        int ih = itemHigh(), icon = Math.max(16, Math.round(z.em(1.2) / 16f) * 16), mw = side - z.em(0.9);
        b.fill(x + side, y + headHigh(), z.hair, high - headHigh() - z.cut * 2, k.line);
        Group last = null;
        for (Page p : Page.values()) {
            int py = menuTop(p), px = x + z.em(0.6);
            if (p.group != last) {
                last = p.group;
                b.mid(z.small, last.label, px + z.em(0.3), py - labelHigh() + z.em(0.35), labelHigh() - z.em(0.35), k.soft);
            }
            boolean on = p == page, hover = b.over(px, py, mw, ih);
            if (on || hover) b.box(px, py + z.hair, mw, ih - z.hair * 2, z.cut, on ? k.line : k.raised);
            if (on) b.fill(px, py + z.cut * 2, z.em(0.25), ih - z.cut * 4, k.accent);
            b.item(p.icon, px + z.em(0.7), py + (ih - icon) / 2, icon);
            b.mid(z.body, p.label, px + z.em(0.7) + icon + z.em(0.5), py, ih, on ? k.accent : hover ? k.ink : Look.mix(k.ink, k.soft, 0.4));
            int n = p == Page.BOOK ? hunt.fresh() : 0;
            if (n > 0) {
                String s = n > 99 ? "99+" : String.valueOf(n);
                int tw = Ink.width(z.small, s) + z.em(0.6), th = z.small.px + z.em(0.3);
                b.box(px + mw - tw - z.em(0.4), py + (ih - th) / 2, tw, th, z.cut, Look.LEVEL[2]);
                b.center(z.small, s, px + mw - tw - z.em(0.4), py, tw, ih, k.dark);
            }
        }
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
            if (mx < closeX() || mx >= closeX() + z.em(2)) return false;
            onClose();
            return true;
        }
        if (mx >= x && mx < x + side) {
            for (Page p : Page.values()) {
                int py = menuTop(p);
                if (my < py || my >= py + itemHigh()) continue;
                sound();
                if (p == Page.BOOK) hunt.close(); // 再点一次「本子」就回到列表
                go(p);
                return true;
            }
            return false;
        }
        if (my < top || my >= bottom) return false;
        int ry = top - (int) scroll;
        for (Row r : rows) {
            if (my >= ry && my < ry + r.height) {
                boolean[] used = {false};
                int cx = mx - x - side - pad(), cy = my - ry;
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

        if (s.parting() != null) rows.add(Rows.hero("马上关掉游戏", WARN, s.parting() + "。还有 " + s.partingIn() + " 秒，两个号一起关。", List.of(Act.main("先别退", () -> s.order(Order.STOP)).key(m.stopName()))));
        else switch (st) {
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

        if (a.role != Session.Role.NONE) {
            rows.add(ending(a.cfg));
            rows.add(setting("我去睡了", "睡觉前点一下。先把该看的列给你看：两个号连着没有、手机通不通、珍珠够不够、家里放不放得下。你点了确定，再替你设好「搬完都退出」这几样。", Rows.button(Act.of("我去睡了", m::sleep))));
        }
        int[] n = mover ? m.tally() : hub.buddyNumbers();
        if (n != null && (going || n[1] > 0)) {
            String[] t = Meter.time(n[3]);
            List<Fact> l = new ArrayList<>(List.of(new Fact(String.valueOf(n[0]), "盒已搬"), new Fact(String.valueOf(n[1]), "趟跑完")));
            if (n[2] > 0) l.add(new Fact(String.valueOf(n[2]), "盒/小时"));
            l.add(new Fact(t[0], t[1]));
            rows.add(Rows.facts(l));
        }
        // 还剩多少、几点搬完、这个号一共搬过多少
        if (n != null && n.length > 12 && (going || n[1] > 0 || n[11] > 0)) {
            List<Fact> l = new ArrayList<>();
            if (going && n[8] > 0) {
                l.add(new Fact((n[9] == 1 ? "约 " : "") + n[8], "盒还没搬"));
                String[] e = Meter.eta(n[8], n[2], java.time.LocalDateTime.now());
                if (e != null) {
                    l.add(new Fact(e[0], "预计搬完"));
                    l.add(new Fact(e[1].replace(" 小时", "h").replace(" 分钟", "m").replace(" ", ""), "还要"));
                }
            }
            if (!l.isEmpty()) rows.add(Rows.facts(l));
            if (going && n[8] > 0 && n[9] == 1) rows.add(text("「约」是估的：没开过的箱子，按开过的平均每个有几盒来算。开得越多越准。", 0));
            if (n[11] > 0) {
                long sec = a.allSeconds;
                rows.add(text((mover ? "这个号" : "搬运号") + "一共搬过 " + n[11] + " 盒，也就是 " + Meter.dub(n[11]) + " 个 dub"
                    + (mover && a.allTrips > 0 ? "，跑了 " + a.allTrips + " 趟" + (sec >= 60 ? "，花了 " + (sec >= 3600 ? sec / 3600 + " 小时 " : "") + sec / 60 % 60 + " 分钟" : "") : "") + "。", 0));
            }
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
        if (n != null && n.length > 12 && going && n[7] < 0 && n[10] >= 0)
            rows.add(text("放货的箱子最多还能放 " + n[10] + " 盒（有的还没打开看过，先当它是空的）。", 0));
        if (n != null && n.length > 13 && going && n[13] > 0)
            rows.add(issue(WARN, "按种类放的话家里可能放不下：还差 " + n[13] + " 盒，也就是 " + (n[13] + Meter.DUB - 1) / Meter.DUB + " 个大箱子。不用停，" + (mover ? "让珍珠号再选几个「都可以放」的箱子" : "再选几个「都可以放」的箱子就行"),
                mover ? null : Act.of("再选几个", () -> m.pick(Picker.Mode.OUTPUTS))));
        else if (n != null && n.length > 14 && going && n[14] > 0) {
            int lack = n[14];
            rows.add(issue(WARN, "家里可能放不下：还差 " + lack + " 盒，也就是 " + (lack + Meter.DUB - 1) / Meter.DUB + " 个大箱子。不用停，" + (mover ? "让珍珠号再选几个放货的箱子" : "再选几个放货的箱子就行"),
                mover ? null : Act.of("再选几个", () -> m.pick(Picker.Mode.OUTPUTS))));
        }
        // 走不到的箱子
        List<Chest> lost = mover ? s.mover.unreachable() : List.of();
        if (!lost.isEmpty()) {
            rows.add(issue(WARN, "有 " + lost.size() + " 个箱子走不到或者打不开，先跳过了，别的照常搬", Act.of(m.showLost() ? "不标了" : "标出来", m::flipLost)));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < lost.size() && i < 12; i++) b.append(i == 0 ? "" : "　｜　").append(lost.get(i).a().x()).append(", ").append(lost.get(i).a().y()).append(", ").append(lost.get(i).a().z());
            if (lost.size() > 12) b.append("　……还有 ").append(lost.size() - 12).append(" 个");
            rows.add(text(b.toString(), 0));
            rows.add(text(LOST, 0));
        } else if (!mover && n != null && n.length > 12 && n[12] > 0) rows.add(text("搬运号那边有 " + n[12] + " 个箱子走不到或者打不开，先跳过了。到搬运号的面板上能看到是哪几个。", 0));
        // 战利品：清点到的、已经搬回家的
        Loot.Tally seen = mover ? s.mover.surveyed() : null, got = mover ? s.mover.hauled() : null;
        if (seen != null && going) rows.add(text("清点了 " + s.mover.peeked() + " 个箱子，里面一共 " + seen.boxes() + " 盒：" + seen.say() + "。", 0));
        if (got != null && got.boxes() > 0) {
            rows.add(head("这一轮搬回家的"));
            rows.add(text(got.say() + "。", 0));
            StringBuilder b = new StringBuilder();
            for (var e : got.top(8)) b.append(b.isEmpty() ? "" : "、").append(m.game().itemName(e.getKey())).append(" ×").append(e.getValue());
            if (!b.isEmpty()) rows.add(text("里面最多的东西：" + b + "。", 0));
            rows.add(setting("战利品清单", "搬完、停下来的时候，会把搬回家的东西写成两个文件：一份 txt 给人看，一份 csv 能用表格打开。" + (m.lootFile().isEmpty() ? "" : "最新的一份已经写好了。"),
                Rows.button(Act.of("打开文件夹", () -> {
                    try {
                        java.nio.file.Files.createDirectories(m.lootDir());
                        com.mojang.blaze3d.Blaze3D.openPath(m.lootDir());
                    } catch (java.io.IOException | RuntimeException e) {
                        m.warn("文件夹打不开：" + e.getMessage());
                    }
                }))));
        }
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

    /** 全部搬完以后怎么办。睡觉前点一下就行，正在搬的时候也能改。 */
    private Row ending(Cfg c) {
        return setting("全部搬完以后", "要睡觉的话选「都退出」：搬完等 15 秒，两个号一起关掉游戏。在哪个号上选都行。", cells(List.of("留在游戏里", "都退出"), c.quit ? 1 : 0, i -> {
            c.quit = i == 1;
            m.save();
            // 已经在倒数了，又改成留下：那就不退了
            if (i == 0 && m.session().parting() != null && m.session().state() == Session.State.IDLE) m.session().order(Order.STOP);
        }));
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
        return field("另一个号", direct ? "已经连上了，不用管。" : "两个客户端在同一台电脑上，会自动连上、自动填好名字。只用私信联系时才需要自己填。", name, "点这里填名字", direct ? a.partner : "", () -> seen = true);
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
        int full = c == null ? 0 : c.full.size();
        if (full > 0) l.add(Act.of("重新看", m::lookAgain));
        if (n > 0) l.add(Act.risky("清空", m::clearStores));
        rows.add(step(2, n > 0, false, "选放货的箱子（不选也行）",
            c == null ? "先选好上面的珍珠点，再来选这个。" : n > 0 ? "搬运号只往这些箱子里放，按选的先后：放满一个再放下一个。点「一个个选」能看到每个箱子是第几个，可以接着加，也可以点掉选错的。" : "选好以后，搬运号只往这些箱子里放，先选的先放满。不选的话它自己找，会慢一些。\n一个个选：右键看得见的大箱子，不用走过去。按住右键扫过去能连着选，再点一次是取消。\n附近全选：周围 " + NEAR + " 格的大箱子一次选上，一摞接着一摞排。想先放哪里，就先点一下那个箱子，再点附近全选。",
            n == 0 ? "" : "选了 " + n + " 个大箱子，最多放 " + n * Picker.EACH + " 盒。" + (full > 0 ? "记着 " + full + " 个已经放满，换哪个号来搬都不会再去开；你清空过的话点「重新看」。" : "") + (got == null ? "等两个号直连上，会自动传给搬运号。" : got[4] == n ? "搬运号收到了。" : "正在传给搬运号。") + (got != null && got[5] > 0 && full == 0 ? "已经放满了 " + got[5] + " 个。" : ""), l));
        if (c != null) sorting(c);
    }

    /** 珍珠号「准备」页：按种类放。先定一类，再去选箱子。 */
    private void sorting(Chamber c) {
        Picker p = m.picker();
        rows.add(setting("按种类放", SORT, count(p.brush == null ? "都可以放" : "只放" + p.brush.label, () -> p.turn(-1), () -> p.turn(1))));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < c.outputs.size(); i++) {
            Loot.Kind k = c.kind(c.outputs.get(i));
            if (k != null) b.append(b.isEmpty() ? "" : "；").append("第 ").append(i + 1).append(" 个只放").append(k.label);
        }
        boolean any = c.outputs.stream().anyMatch(x -> c.kind(x) == null);
        if (!b.isEmpty()) rows.add(text("现在定了种类的：" + b + (any ? "。别的箱子什么都可以放。" : "。"), 0));
        if (!b.isEmpty() && !any) rows.add(issue(WARN, NO_GENERAL, null));
    }

    private void moverSetup(Account a) {
        boolean picked = !a.sources.isEmpty();
        rows.add(space(0.3));
        List<Act> l = new ArrayList<>(List.of(new Act("一个个选", "", picked ? Kind.PLAIN : Kind.MAIN, true, () -> m.pick(Picker.Mode.SOURCES)), Act.of("附近全选", () -> m.pickNear(NEAR))));
        if (picked) l.add(Act.risky("清空", m::clearSources).when(!m.busy()));
        rows.add(step(1, picked, true, "选要搬的箱子", "只拿箱子里的潜影盒，别的不动。\n一个个选：右键看得见的大箱子，不用走过去，也不会真的打开。按住右键扫过去能连着选，再点一次是取消。\n附近全选：周围 " + NEAR + " 格的大箱子一次选上。",
            picked ? "选了 " + a.sources.size() + " 个大箱子。" : "", l));
        rows.add(setting("搬的顺序", RICH, cells(List.of("从近的搬起", "值钱的先搬"), a.cfg.rich ? 1 : 0, i -> {
            a.cfg.rich = i == 1;
            m.save();
        })));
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
        pick("搬货速度", List.of("稳", "标准", "快", "最快"), c.burst ? 3 : c.click == 4 ? 0 : c.click == 3 ? 1 : c.click == 2 ? 2 : -1, i -> {
            c.burst = i == 3;
            if (i == 3) c.most = Quota.FULL;
            else c.click = 4 - i;
        }, "最快：一个箱子一口气点完，点多了会被 2b2t 断开，所以会自己数着，五秒里最多 " + c.most + " 下。万一还是被断开，会自己调慢。前面三档是一格一格点，快的一秒 7 格。");
        flip("到家先放珍珠", c.pearlFirst, () -> c.pearlFirst = !c.pearlFirst, "先放好新珍珠再卸货，卸货的时候两个号一直盯着它，每趟能省几秒，但要留一格拿珍珠，每趟少带 1 盒。关掉就是先卸货、最后放珍珠。");
        flip("按选的顺序放货", c.inOrder, () -> c.inOrder = !c.inOrder, "放货的箱子从第一个选中的开始，放满一个再放下一个。关掉就是哪个近放哪个，少走几步路。");
        flip("用末影箱", c.useEnder, () -> c.useEnder = !c.useEnder, "每趟多带 27 盒。两边基地都要有末影箱，少一边就自动不用。");
        flip("搬完留在家", c.stayAtEnd, () -> c.stayAtEnd = !c.stayAtEnd, "最后一趟卸完货就留在自己基地。关掉的话会再自杀回目标基地。");
        rows.add(ending(c));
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
        flip("结束前再查一遍", c.recheck, () -> c.recheck = !c.recheck, "全部搬完前，把数目对不上、说不准空没空的箱子再开一遍，确认一盒不剩才收工。");
        flip("水柱浅也照扔", c.shallowOk, () -> c.shallowOk = !c.shallowOk, "平时关着。算出来珍珠会砸到水底就不扔，因为那样会马上触发，珍珠就没了。只有你亲手在这里扔过很多次都没事，才打开。两个号都要开。");

        rows.add(head("快慢和距离"));
        num("一口气最多点", c.most, " 下", 2, v -> c.most = v, "搬货速度选了「最快」才有用。五秒里最多点这么多下，2b2t 四秒里 80 下就断开，别调得太高。");
        num("点击间隔", c.click, " 刻", 1, v -> c.click = v, "搬货速度选了前三档才有用。每点一格之后停几刻，20 刻是 1 秒。");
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
        rows.add(head("来了不认识的人"));
        pick("看到人怎么办", List.of("不管", "回家再退", "马上退"), c.foe, i -> c.foe = i, "回家再退：先拉回自己基地，放好货和新珍珠，两个号再一起关掉游戏，不会自己连回来。家里来了人，两个号马上就退。不管：被打了才回家，躲一会再去。"
            + "出了问题停在那里、你又不在电脑前的时候，也会看着。你自己的号、Meteor 里加过的朋友不算。两个号会改成一样的。");
        if (!mover || all) rows.add(text("被打、床这些，在搬运号的这一页里改。", 0));
        if (mover || all) {
            rows.add(head("被打、受伤"));
            flip("打死末影螨", c.swat, () -> c.swat = !c.swat, "拉珍珠的时候，偶尔会在搬运号脚边冒出一只末影螨，守在那里咬人。打开以后，一过去先把它打死，再接着搬。");
            num("血少于多少回家", c.blood, " 点", 1, v -> c.blood = v, "满血是 20 点，一颗心是 2 点。被人打、苦力怕贴过来、掉进岩浆，不管血多少都马上回家，货一起带走。被珍珠拉一下要掉 5 点，所以别调太低。调到 0 是都不管。");
            if (c.foe == 0 || all) far("被人打了躲多久", c.hide, " 分钟", v -> c.hide = v, "卸完货先在家躲一会再去。连着几次都被打的话，一次比一次躲得久。急着回去，在「总览」里点「现在就回去」。");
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
        rows.add(setting("发到手机", m.phone().on() ? "已经打开了。停下来、被打、掉线、搬完的时候都会发一条。" : "人不在电脑前的话，先把它设好。停下来、被打、掉线、搬完的时候都会发一条。", Rows.button(Act.of("去看看", () -> go(Page.PHONE)))));
    }

    // ------------------------------------------------------------------ 手机

    private void ping(String label, String what, boolean on, Runnable flip) {
        rows.add(setting(label, what, toggle(on, () -> {
            flip.run();
            h.saved(false);
        })));
    }

    /** @param all 把所有可能出现的字都列出来，提前准备字形用 */
    private void phonePage(boolean all) {
        rows.add(space(0.2));
        Phone p = m.phone();
        rows.add(setting("发到手机", "找到基地、有人靠近、搬运停下来的时候，发一条到你手机。免费，不用注册。消息里不写坐标，也不写在哪个服。", toggle(p.on(), p::flip)));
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

        if (ntfy) {
            rows.add(head("手机遥控"));
            rows.add(setting("在手机上发指令", REMOTE, toggle(p.wantsRemote(), p::flipRemote)));
            if (p.wantsRemote() || all) {
                rows.add(issue(p.hearing() ? GOOD : WARN, p.hearing() ? "正连着，手机上一点，这边马上收到" : p.earTrouble().isEmpty() ? "正在连" : "现在连不上：" + p.earTrouble() + "。会自己一直重试", null));
                rows.add(setting("按钮点了没反应", "有的手机点了通知上的按钮没动静。选「打开网页」，点按钮会打开一个网页，网页一打开指令就发出去了，然后把网页关掉就行。", cells(List.of("直接发", "打开网页"), p.links() ? 1 : 0, i -> {
                    if (i == 1 != p.links()) p.flipLinks();
                })));
                rows.add(setting("想自己打字发指令", TYPED, Rows.button(Act.of("复制指令的名字", () -> minecraft.keyboardHandler.setClipboard(p.cmd())))));
                rows.add(setting("指令的名字换一个", "换了以后，以前那些通知上的按钮就都不管用了。觉得名字被别人知道了的时候用。", Rows.button(Act.risky("换一个", p::renewCmd))));
            }
        }
        rows.add(setting("隔多久报一次进度", "正在搬、或者正在飞路线，而且你离开电脑 10 分钟以上，才会发。说的是：搬了多少、还剩多少、预计几点搬完。", count(p.every() == 0 ? "不报" : p.every() + " 分钟",
            () -> p.every(p.every() <= 10 ? 0 : p.every() - (p.every() > 60 ? 30 : 10)), () -> p.every(p.every() == 0 ? 10 : p.every() + (p.every() >= 60 ? 30 : 10)))));

        HuntSet.Data d = h.set();
        rows.add(head("狩猎的时候，哪些要响"));
        List<String> want = new ArrayList<>();
        for (Ringer.Want q : Ringer.Want.values()) want.add(q.label);
        rows.add(setting("找到地方", "要紧的：基地、有人拆掉的下界门、一片 2015 年以前的老牌子、一群有主人的动物。单独一两样小东西只记进本子，不响。同一个地方只响一次，两个号都看到也只响一次。",
            cells(want, d.rules.ring.ordinal(), i -> {
                d.rules.ring = Ringer.Want.values()[i];
                h.saved(false);
            })));
        ping("有人靠近", "不认识的人走进视野。同一个人十分钟里只响一次，Meteor 里加过的朋友不算，出生点附近人太多也不算。", d.near, () -> d.near = !d.near);
        ping("东西快用完", "烟花太少、鞘翅快坏了、图腾用完了。", d.low, () -> d.low = !d.low);
        if (d.low || all) rows.add(setting("烟花少于几个", "穿着鞘翅的时候才算。", count(d.rockets + " 个", () -> {
            d.rockets -= 16;
            h.saved(false);
        }, () -> {
            d.rockets += 16;
            h.saved(false);
        })));
        ping("掉线、死了", "搬运助手在跑的时候，由它来说，不会重复响。", d.lost, () -> d.lost = !d.lost);

        rows.add(head("卡住检测"));
        rows.add(setting("卡住了就响", d.stuckMinutes + " 分钟都没走出 " + Still.NEAR + " 格就响，在原地来回抖也算。你刚碰过键盘鼠标的话不响。自己挂机不动的时候记得关掉。navigator 在地狱里飞的时候归「飞行」那一页管，先自己救，救不回来才响。"
            + "只管「" + minecraft.getUser().getName() + "」这个号，狩猎没打开也管用。排队、搬运的时候不算。", toggle(h.guarding(), () -> h.guard(!h.guarding()))));
        if (h.guarding() || all) rows.add(setting("几分钟没动算卡住", "响过以后还是没动，隔 5 分钟再响一次，最多 3 次。", count(d.stuckMinutes + " 分钟", () -> {
            d.stuckMinutes--;
            h.saved(false);
        }, () -> {
            d.stuckMinutes++;
            h.saved(false);
        })));
    }

    // ------------------------------------------------------------------ 录制

    private static final String RECORDING = "录视频、开直播的时候打开。面板、屏幕上的条、画面上的字、聊天栏里插件自己说的话，里面的坐标都换成 " + Veil.BLOCK + "；Xaero 地图上插件标的那些记号也先收起来。"
        + "日志文件照常写真坐标，方便以后查。两个窗口一起生效，关游戏再开也记着。";
    private static final String[] UNSEEN = {"F3 调试画面。录之前别按 F3，或者用别的模组把它的坐标关掉。", "Xaero 的小地图和大地图：上面的坐标、你自己存的路标。录的时候把小地图关掉，别打开大地图。",
        "Singularity、RusherHack、Meteor 自己显示在屏幕上的坐标，比如角落里的 Pos。到它们各自的菜单里关。", "聊天栏里别人说的话、死亡消息。里面要是有坐标，插件不会去动它。",
        "「加一个点」的输入框里你正在打的字。", "画面里的地形本身。有名的地方、出生点附近、高速路上的牌子，别人看一眼就认得出来。"};

    private void recordPage() {
        rows.add(space(0.2));
        boolean on = Veil.on();
        rows.add(Rows.hero(on ? "正在录制" : "没在录制", on ? BAD : Look.NONE.accent, on ? "这个插件写在屏幕上的坐标都盖住了。录完记得关掉。" : "要录视频、开直播的时候，先把下面的开关打开。", List.of()));
        rows.add(setting("录制模式", RECORDING, toggle(on, () -> h.record(!Veil.on()))));
        String key = m.recordName().isEmpty() ? h.recordName() : m.recordName();
        rows.add(text(key.isEmpty() ? "想用一个键来开关：在 Meteor 的菜单里右键「大豆的狩猎助手」或者「大豆的物资搬运助手」（哪个开着就设哪个），给「record-key-录制模式」设一个键。" : "按 " + key + " 也能开关，不用打开面板。", 0));
        rows.add(head("试一下"));
        rows.add(text("下面这一行里有一个假的坐标。打开录制模式，它就会变成黑块：", 0));
        rows.add(text("基地在 123456, 64, -654321，离这里 300 格。", 0));
        rows.add(head("它管不到的，要你自己关"));
        for (String s : UNSEEN) rows.add(issue(WARN, s, null));
    }

    // ------------------------------------------------------------------ 说明

    private static final String[] HUNTING = {
        "狩猎怎么开始？", "分数怎么算的？为什么村庄不会乱报？", "2b2t 换过好几次版本，老地形怎么办？", "拆掉的下界门是怎么看出来的？", "牌子是哪年放的，怎么知道？", "哪些会发到手机，哪些只记进本子？", "地图上没看到标记？", "两个号一起开会怎么样？", "navigator 卡住了会怎么救？", "阶段飞行怎么用？", "录视频、直播怕露坐标？", "遇到 bug 怎么说？", "会不会多发数据包、会不会卡？"
    };
    private static final String[] QUESTIONS = {
        "搬运第一次用，怎么开始？", "两个基地要准备什么？", "搬运停下来了怎么办？", "在别人基地里碰到事会怎么做？", "会不会拉错、放错珍珠？", "会不会丢东西？", "挂机前要注意什么？", "珍珠点认哪几种造法？", "还剩多少、几点搬完，在哪看？", "值钱的先搬、按种类放、战利品清单是什么？", "手机上能管什么？", "快捷键和口令", "游戏卡的时候看这里"
    };
    /** 「游戏卡的时候看这里」是第几条，它里面的数字一直在变。 */
    private static final int SMOOTH = 12;

    private void help() {
        for (int i = 0; i < HUNTING.length + QUESTIONS.length; i++) {
            int q = i, old = i - HUNTING.length;
            if (i == 0) rows.add(head("狩猎"));
            if (old == 0) rows.add(head("物资搬运"));
            rows.add(fold(old < 0 ? HUNTING[i] : QUESTIONS[old], open == i, () -> open = open == q ? -1 : q));
            if (open != i) continue;
            rows.add(space(0.3));
            if (old < 0) hunting(i);
            else answer(old);
            rows.add(space(0.6));
        }
    }

    private void hunting(int i) {
        int far = h.set().rules.spawn;
        switch (i) {
            case 0 -> {
                say("1", "按 " + m.panelName() + " 打开面板，在「雷达」点「开始找」。之后照常飞、照常挂机就行，路过的地方它自己会看。");
                say("2", (far > 0 ? "离出生点 " + far + " 格以内、大路边上不记，那里到处是别人丢的东西。" : "") + "想改的话在「找什么」里。");
                say("3", "找到了会弹一张小卡片，同时记进本子。点开本子里的一条，能看到坐标、照片，还有凭什么说它像基地。");
            }
            case 1 -> {
                say("", "箱子、潜影盒、信标、床、牌子、动物，每样都有分，同一样再多也有封顶。10 分以上算可疑，35 分以上算基地，100 分以上算大基地。");
                say("", "村庄、要塞、沉船这些，先认出是哪一种，再照图鉴把它本来就有的一样一样扣掉，剩下的才算人放的。图鉴是让真的游戏自己生成两万多个区块量出来的，再和 1.21.4 的图纸一张一张对过。");
                say("", "所以普通村庄不会报，藏在村庄里的基地照样找得到。");
            }
            case 2 -> {
                say("", "2b2t 现在是 1.21.4，中间换过好几次大版本，每次都只给新去的地方用新地形，老地方留着原样。数一数地下的石头，就知道这块地是 2015 年以前、2015 到 2023 年，还是 2023 年 8 月以后生成的。");
                say("", "2023 年以前的地形里，不会有沉船、前哨站、海草、苔藓、黑石这些新东西，看到了就算人放的；村庄也照老版本的样子来扣。新老地形挨着的地方会互相漏过来几块，那一圈不这么算。");
                say("", "本子里每一条都写着地形是什么时候生成的。基地不会比脚下的地形更早：地形是 2025 年 6 月以后才有的，那一定是个新基地。");
            }
            case 3 -> {
                say("", "新版本的地狱里，天然隧道填的是一种特别的空气。放过方块再拆掉，留下的是普通空气，肉眼看不出，但是数据里不一样。");
                say("", "一扇门拆得一块不剩，隧道中间也会悬着一片门形的普通空气。只有 2023 年 8 月以后生成的地形才有这种空气，更早的地形看不出来。");
                say("", "天然的大空洞填的也是普通空气，它的边薄到只剩一层、伸进隧道里的时候也很像门。所以旁边还连着大空洞的不算；刚生成、在你之前没人来过的地方，直接跳过。");
                say("", "只拆了几块黑曜石的、没点着的门框，不管什么时候的地形都认得。");
            }
            case 4 -> {
                say("", "2b2t 只换过几次大版本，每个版本存牌子的格式不一样。2015 年到 2023 年 8 月放的，格式和别的时候都不同，一看就知道。");
                say("", "更早的和更晚的格式一样，就再看木头、颜色、背面有没有字、那块地是什么时候生成的、牌子上写的日期。看不准的会写「看不出哪年的」，不会硬说是老牌子。");
            }
            case 5 -> {
                say("", "全部都会记进本子。凑起来像基地的，还有拆掉的下界门、一片老牌子、一群有主人的动物，才发到手机。");
                say("", "单独一块牌子、一根放反的木头、一只走丢的牛，只记不响。在「手机」那一页可以改。");
                say("", "消息里只写有什么、离你多远、是本子第几条，不写坐标，也不写牌子上的字。");
            }
            case 6 -> {
                say("", "要装 Xaero 的小地图，而且小地图里选的是默认那一组路标，或者开着显示全部路标组。");
                say("", "只标可疑以上的地方。标记是临时画上去的，不会改动你自己的路标。");
            }
            case 7 -> {
                say("", "两个窗口看的是同一本本子，一边找到，另一边几秒后也看得到。同一个地方只记一条，手机也只响一次。");
                say("", "每个服务器各有一本。在单机里试着玩，不会混进 2b2t 的本子。");
            }
            case 8 -> {
                say("1", "Singularity 的 navigator 在地狱里飞，" + h.set().stuckMinutes + " 分钟没走出 8 格就算卡住。已经摸清的那两种卡法，半分钟就动手。停着不动还一直掉血的话，三秒就动手。");
                say("2", "先关掉再开。还卡就走去一个四周够宽、头顶没东西、通得出去的地方，再起飞。这个地方不行就换，最多换 6 个。");
                say("3", "选地方的时候绕开岩浆、火、岩浆块、灵魂沙、要塞和猪灵堡垒的砖，还有猪灵、蛮兵、疣猪兽、恶魂、烈焰人、凋灵骷髅、岩浆怪。走不出去才会挖。");
                say("4", "都不行就响手机，3 分钟后从头再来。没有烟花、没有鞘翅、在排队的时候，关掉再开没有用，它不会乱动，会直接告诉你。");
                say("5", "它飞进死胡同的时候，会自己把目的地换成旁边，过去以后说到了就停。插件会认出来，走出去接着飞原来的地方。");
                say("6", "蹭到一条细细的岩浆，马上往旁边挪开。救到一半掉线的话，连回来接着飞。");
                say("", "只在地狱里管。服务器卡住的时间不算。不想要的话，在「飞行」那一页关掉。");
            }
            case 9 -> {
                say("1", "在「飞行」那一页找到「阶段飞行」。填几个目标点，navigator 飞到一个，自动接着飞下一个。");
                say("2", "加点有三种办法：填 x 和 z 按回车；在 Xaero 的大地图上按住 Alt 点右键；点「本子里没去过的都加上」。");
                say("3", "点「开始飞」。中间的点不落地，飞到附近就转去下一个。想每个点都落地看看，把「每个点停几秒」调大。");
                say("4", "卡住自救、掉线连回来接着飞都照常。某个点 20 分钟飞不到会跳过去。飞完可以停下、关游戏、飞回出发点、再飞一圈。");
                say("", "聊天栏也行：.狩猎 路线 加 1200 -3400，还有 开始、下一段、停、清空。");
            }
            case 10 -> {
                say("", "在「录制」那一页打开录制模式。面板、屏幕上的条、画面上的字、聊天栏里插件自己说的话，坐标都换成黑块，地图上插件标的记号也收起来。");
                say("", "F3、Xaero 的小地图、别的端自己显示的坐标，它管不到，要你自己关。那一页都列着。");
            }
            case 11 -> {
                say("", "跟 Claude 说一声「有 bug」，再说大概几点就行。插件把发生过的事都记在自己的日志里，它会自己去看。");
                say("", "日志在 logs 文件夹里的 dadou，一个号一个文件，写满会自动换新的。想自己看的话，在「飞行」那一页点「打开文件夹」。");
                say("", "里面有真实坐标，别发给不认识的人。");
            }
            default -> {
                say("", "找基地只看服务器本来就会发给你的东西，不多发任何数据包，也不会自己动。只有飞行自救和搬运的时候才会替你走路。");
                say("", "数方块在后台做，游戏那边每个区块只花几十微秒。真的卡了，看下面「游戏卡的时候看这里」。");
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
                say("", "被打、血少了、苦力怕贴过来、掉进岩浆、被方块围住：马上让珍珠号拉回家，身上的货一起带走。");
                say("", "看到不认识的人、或者被人打了：回家放好货和新珍珠，然后两个号一起关掉游戏，不会自己连回来。你回来以后两边都进服，点「继续」就接着搬。出了问题停在那里等你的时候，来了人也一样退。");
                say("", "死了：珍珠还在，不会丢。它会马上起来，回原地把掉的盒子捡回来。血太少、撑不到家的时候，会故意不拉珍珠，就是为了把它留住。");
                say("", "床：每次走之前看一眼。没了、堵住了、旁边多了岩浆就不自杀。旁边有别的床会自己换过去，没有的话就站在原地等你来弄。床旁边多放一两张备用的最好。");
                say("", "重生锚快没电：从旁边八格内、放在地上的潜影盒里拿萤石充上。");
                say("", "服务器卡住了：在原地等，不点箱子、不扔珍珠、不自杀，缓过来再接着做。");
                say("", "每一条都能在「应急」里改。手机通知在「手机」那一页。");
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
                say("", "人不在电脑前的话，先在「手机」那一页设好通知。电脑断网、关机的时候是发不出来的。");
                say("", "珍珠号会一直蹲在选好的那一格，被挤开会自己走回去。周围照亮，身上留点吃的。");
                say("", "别的外挂里会自己转头、自己走路、自己用东西的功能先关掉。Singularity 开了什么，这个插件看不到，要你自己看一眼；No Rotate 不用关。");
            }
            case 7 -> {
                say("", "牌子插在凸起的方块上，活板门贴在它侧面；或者牌子就在水柱正上方。");
                say("", "水面上那块活板门当盖子，水里那块碰到珍珠就触发。运行时盖子一直掀着，全部结束后，原来盖着的会盖回去。");
            }
            case 8 -> {
                say("", "「总览」里写着还有几盒没搬、预计几点搬完。带「约」字的是估的，箱子开得越多越准。");
                say("", "家里可能放不下的话会提前说，写明差几个大箱子。走不到的箱子在「总览」里点「标出来」，上面会竖一根红柱子。");
                say("", "睡觉前点「总览」里的「我去睡了」：它把该看的列一遍，再替你设好搬完退出。");
            }
            case 9 -> {
                say("1", "值钱的先搬：在搬运号「准备」页的「搬的顺序」里选。开工先把箱子都打开看一眼，只看不拿，再从值钱的搬起。");
                say("2", "按种类放：在珍珠号「准备」页。先定一类，再去选箱子，这个箱子就只放这一类。一定要留几个「都可以放」的箱子。");
                say("3", "战利品清单：不用设。搬回家的东西都记着，「总览」里能看，搬完会写成 txt 和 csv 两个文件。");
                say("", "前两样平时关着，不打开的话，搬运和以前一样。");
            }
            case 10 -> {
                say("", "在「手机」那一页打开「手机遥控」（要用 ntfy）。通知下面会多出按钮：进度、暂停、继续、退出、下一段。");
                say("", "「继续」只能继续你自己叫停的；出了问题停下来的，要你在电脑上看过再点。「退出」会再问一次。手机上不能开始，也改不了设置。");
                say("", "人不在电脑前的时候，每隔一阵会自己报一次进度，多久一次在同一页改。回话里不带坐标。");
            }
            case 11 -> {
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
