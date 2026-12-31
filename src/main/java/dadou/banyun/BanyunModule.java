package dadou.banyun;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Remote;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.flow.Cfg;
import dadou.banyun.flow.MoverFlow;
import dadou.banyun.flow.PearlFlow;
import dadou.banyun.flow.Session;
import dadou.banyun.flow.Ui;
import dadou.banyun.mc.Body;
import dadou.banyun.mc.McGame;
import dadou.banyun.mc.Probe;
import dadou.banyun.mc.Rusher;
import dadou.banyun.mc.Space;
import dadou.banyun.ui.Ask;
import dadou.banyun.ui.Bar;
import dadou.banyun.ui.Ink;
import dadou.banyun.ui.Look;
import dadou.banyun.ui.Panel;
import dadou.banyun.ui.Tags;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.entity.player.InteractBlockEvent;
import meteordevelopment.meteorclient.events.entity.player.InteractEntityEvent;
import meteordevelopment.meteorclient.events.entity.player.InteractItemEvent;
import meteordevelopment.meteorclient.events.entity.player.PlayerTickMovementEvent;
import meteordevelopment.meteorclient.events.entity.player.SendMovementPacketsEvent;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.game.OpenScreenEvent;
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent;
import meteordevelopment.meteorclient.events.packets.InventoryEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.config.Config;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.NarratorStatus;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;

/** 大豆的物资搬运助手：把流程、联络、选点、面板接到 Meteor 上。 */
public final class BanyunModule extends Module implements Hub.Owner, Ui, Session.Hooks {
    /** 开着会捣乱的 Meteor 功能，和它们会怎么捣乱。 */
    private static final String[][] TROUBLE = {
        {"auto-armor", "AutoArmor 会把脱下的装备又穿回去"},
        {"auto-totem", "AutoTotem 会往副手塞东西"},
        {"offhand", "Offhand 会往副手塞东西"},
        {"anti-afk", "AntiAFK 会乱转头、乱蹲，珍珠会扔歪"},
        {"freecam", "Freecam 开着时人走不动"},
        {"auto-walk", "AutoWalk 会一直往前走"},
        {"auto-jump", "AutoJump 会一直跳"},
        {"scaffold", "Scaffold 会在脚下放方块"},
        {"nuker", "Nuker 会拆方块"},
        {"kill-aura", "KillAura 会抢着转头"},
        {"crystal-aura", "CrystalAura 会抢着转头"},
        {"rotation", "Rotation 会锁住视角"},
        {"spider", "Spider 会爬墙，出水柱时容易乱跑"},
        {"speed", "Speed 会走过头"},
        {"flight", "Flight 会让人飘着"},
        {"blink", "Blink 会扣住数据不发"},
        {"timer", "Timer 会打乱节奏"},
        {"click-tp", "ClickTP 会乱传送"},
        {"no-interact", "NoInteract 会拦住开箱"},
        {"jesus", "Jesus 会踩在水面上，进不了水柱"},
        {"anchor", "Anchor 会把人往坑里吸"},
        {"slippy", "Slippy 会让人打滑"},
        {"parkour", "Parkour 会在边沿乱跳"},
        {"liquid-filler", "LiquidFiller 会把水柱填掉"},
        {"spawn-proofer", "SpawnProofer 会到处放方块"},
        {"auto-clicker", "AutoClicker 会乱点"},
        {"auto-replenish", "AutoReplenish 会在背包里挪盒子"},
    };
    /** InventoryTweaks 本身没事，只有这两个开关会抢着搬箱子里的东西。 */
    private static final String[] GRAB = {"auto-steal", "auto-dump"};

    /** Meteor 菜单里那两个按钮上的字。 */
    private static final String OPEN = "Open panel  打开中文面板", FIX = "Fix blank Chinese  修中文空白";

    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Keybind> panelKey = sg.add(new KeybindSetting.Builder()
        .name("panel-key-打开面板")
        .description("Opens the panel. 打开中文面板。")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_F7))
        .action(() -> safe(this::panelKey))
        .build()
    );

    private final Setting<Keybind> pauseKey = sg.add(new KeybindSetting.Builder()
        .name("pause-key-暂停继续")
        .description("Pauses or resumes both accounts. 两个号一起暂停或继续。")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_F8))
        .action(() -> safe(this::pauseKey))
        .build()
    );

    private final Setting<Keybind> recordKey = sg.add(new KeybindSetting.Builder()
        .name("record-key-录制模式")
        .description("Hides coordinates this addon shows, for recording or streaming. 录视频、直播的时候按一下，插件写在屏幕上的坐标都盖住；再按一下恢复。")
        .defaultValue(Keybind.none())
        .action(() -> safe(this::recordKey))
        .build()
    );

    private final Setting<Keybind> stopKey = sg.add(new KeybindSetting.Builder()
        .name("stop-key-停止")
        .description("Stops both accounts. 两个号一起停止。")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_F9))
        .action(() -> safe(this::stopKey))
        .build()
    );

    private final Setting<Boolean> noVoice = sg.add(new BoolSetting.Builder()
        .name("narrator-off-关掉旁白")
        .description("Keeps the game's narrator off. With two clients open it freezes every menu. 关掉游戏自带的旁白：双开时它会让两边一开界面就卡死。")
        .defaultValue(true)
        .build()
    );

    private final Store store = new Store(MeteorClient.FOLDER.toPath().resolve("dadou-banyun"));
    private final McGame game = new McGame(this, () -> account().partner, this::mine, this::save);
    private final Hub hub = new Hub(this, store, this, (to, text) -> mc.player.connection.sendCommand("w " + to + " " + text));
    private final Picker picker = new Picker(this, this, this::pickedChamber, this::safe);
    /** 别的线程里来的话，回到游戏线程再说。 */
    private final ConcurrentLinkedQueue<Runnable> later = new ConcurrentLinkedQueue<>();
    private final Phone phone = new Phone(MeteorClient.FOLDER.toPath().resolve("dadou-banyun"), s -> later.add(() -> info(s)));
    private final Rejoin rejoin = new Rejoin(this);

    private final Meter meter = new Meter();
    /** 找基地的那一半。 */
    private HuntModule hunt;
    private String me = "";
    private Account account = new Account().fix();
    private Session session = new Session(game, hub, this, account.cfg, this, new Random());
    private long joined;
    private long lastBlocked;
    private long lastCrash;
    /** 准备汉字走到第几步了，-1 是都排上队了，-2 是全做完了。 */
    private int warm;
    private volatile boolean cold;
    /** 所有字都真正画过一遍了。 */
    private boolean rehearsed;
    private int age;

    /** 断开之前五秒里点了这么多下以上，就当成是点得太快。 */
    private static final int RUSHED = 45;

    private String lastAlarm = "";
    private long lastAlarmAt;

    public BanyunModule(Category category) {
        super(category, "DaDou-大豆的物资搬运助手",
            "Moves shulkers between two 2b2t bases with two accounts. 按 F7 打开中文面板。",
            "banyun", "搬运", "大豆");
        // 断线、排队时也要继续和另一个号保持联系
        runInMainMenu = true;
    }

    // ------------------------------------------------------------------ 开关

    @Override
    public void onActivate() {
        load();
        if (mc.player != null && mc.level != null) {
            joined = System.currentTimeMillis();
            open();
        }
    }

    @Override
    public void onDeactivate() {
        session.left();
        game.halt();
        picker.stop();
        hub.close(chatReady());
    }

    /** 账号变了就换成那个账号自己的设置。 */
    private void load() {
        String now = mc.getUser().getName();
        if (now.equals(me)) return;
        if (!me.isEmpty()) {
            session.stop(true);
            hub.close(false);
        }
        me = now;
        account = store.load(me);
        session = new Session(game, hub, this, account.cfg, this, new Random());
        session.mover.setHomeChests(account.home);
        meter.reset();
        boolean half = account.unfinished;
        int moved = account.moved, trips = account.trips;
        List<Chest> emptied = List.copyOf(account.emptied);
        sync();
        if (half) session.restore(moved, trips, emptied);
        // 接回来的这些，上次已经记进「一共搬过」了
        tallied = half ? moved : 0;
        tripped = half ? trips : 0;
        ran = 0;
    }

    /** 把设置同步给流程。 */
    private void sync() {
        if (Ink.plain(account.plainFont)) cold();
        game.silent = account.silent;
        game.soft = account.cfg.shallowOk;
        game.most = account.cfg.most;
        session.role(account.role);
        session.chamber(account.chamber);
        session.mover.sourceDim = account.sourceDim;
        session.mover.sources.clear();
        session.mover.sources.addAll(account.sources);
        session.mover.bed = account.bed;
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        long since = Pace.start();
        WVerticalList l = theme.verticalList();
        WButton a = l.add(theme.button(OPEN)).expandX().widget();
        a.action = () -> {
            if (isActive()) open();
            else toggle();
        };
        WButton b = l.add(theme.button(FIX)).expandX().widget();
        b.action = this::plainFont;
        l.add(theme.label("Turn this on in game, then press F7. Everything is explained there."));
        Pace.stop(Pace.Part.MENU, since);
        return l;
    }

    /** Meteor 自带的字体没有中文，关掉它就会改用游戏自己的字体。 */
    public void plainFont() {
        Config.get().customFont.set(false);
    }

    // ------------------------------------------------------------------ 按键

    /** 在聊天栏打字时按键不生效。 */
    private boolean free() {
        return mc.gui.screen() == null || mc.gui.screen() instanceof Panel || mc.gui.screen() instanceof AbstractContainerScreen<?>;
    }

    void panelKey() {
        if (mc.gui.screen() instanceof Panel p) p.onClose();
        else if (mc.gui.screen() == null) open();
    }

    private void pauseKey() {
        if (!free() || mc.player == null) return;
        session.order(session.state() == Session.State.PAUSED ? Order.RESUME : Order.PAUSE);
    }

    private void recordKey() {
        if (hunt != null) hunt.record(!hunt.set().record);
    }

    /** 开关录制模式按哪个键。没设、或者搬运助手没打开（那时这个键不管用），是空的。 */
    public String recordName() {
        return isActive() ? keyName(recordKey) : "";
    }

    private void stopKey() {
        if (free() && mc.player != null) session.order(Order.STOP);
    }

    void hunt(HuntModule h) {
        hunt = h;
    }

    public HuntModule hunt() {
        return hunt;
    }

    /** 搬运助手没打开过的时候，从文件里读出来的那份，只看不改。 */
    private Account seen;
    private String seenOf = "";

    /** 这个号的设置。狩猎也要知道另一个号是谁、家在哪，搬运助手没打开过也要读得到。 */
    Account known() {
        String now = mc.getUser().getName();
        if (now.equals(me)) return account;
        if (!now.equals(seenOf)) {
            seenOf = now;
            Account a = store.peek(now);
            seen = a == null ? new Account().fix() : a;
        }
        return seen;
    }

    /** 是不是自己人：另一个号、这台电脑上用过这个插件的号、设置里写着的朋友。Meteor 里加过的朋友另外看。 */
    boolean mine(String name) {
        Account a = known();
        return name.equalsIgnoreCase(a.partner) || store.names().contains(name.toLowerCase(Locale.ROOT)) || a.friends.stream().anyMatch(name::equalsIgnoreCase);
    }

    /** 打开面板，直接翻到狩猎那几页。 */
    void openHunt() {
        if (mc.player == null) return;
        picker.stop();
        mc.gui.setScreen(Panel.hunt(this));
    }

    /** 状态栏摆在哪：1 左上，2 中间，3 右上。狩猎的那条也摆在一起。 */
    int hudPlace() {
        return account.hudMid ? 2 : account.hudRight ? 3 : 1;
    }

    /** 搬运的状态栏画到了多高，没画就是 0。 */
    int hudBottom() {
        return isActive() && bar != null ? bottom : 0;
    }

    /** 打开中文面板。 */
    public void open() {
        if (mc.player == null) return;
        picker.stop();
        mc.gui.setScreen(Panel.open(this));
    }

    // ------------------------------------------------------------------ 给面板和指令用的

    @Override
    public String me() {
        return me;
    }

    @Override
    public Account account() {
        return account;
    }

    @Override
    public Session session() {
        return session;
    }

    public Hub hub() {
        return hub;
    }

    public Picker picker() {
        return picker;
    }

    public McGame game() {
        return game;
    }

    /** 手机通知。 */
    public Phone phone() {
        return phone;
    }

    public String lastAlarm() {
        return lastAlarm;
    }

    public long lastAlarmAt() {
        return lastAlarmAt;
    }

    public void clearAlarm() {
        lastAlarm = "";
    }

    /** 快捷键叫什么。没设的话是空的。 */
    private static String keyName(Setting<Keybind> k) {
        return k.get().isSet() ? k.get().toString() : "";
    }

    /** 打开面板按哪个键。没设的话就说用指令。 */
    public String panelName() {
        String s = keyName(panelKey);
        return s.isEmpty() ? "聊天栏打 .搬运" : s;
    }

    public String pauseName() {
        return keyName(pauseKey);
    }

    public String stopName() {
        return keyName(stopKey);
    }

    /**
     * 搬了几盒、跑了几趟、一小时多少盒、跑了多少秒、收到几个放货的箱子、其中几个放满了、珍珠盒里还有几颗、还能放几盒。不知道的是 -1。
     * 后面七个是 2.2.0 加的：还要搬大约几盒（-1 不知道）、这个数是不是估的、放货的箱子最多还能放几盒（-1 没有）、这个号一共搬过几盒、走不到的箱子有几个、
     * 按种类放还差几盒放不下、照总数算还差几盒放不下（后两个放得下就是 0）。
     */
    public int[] tally() {
        int[] r = session.mover.remaining(), q = session.mover.shortBySort(null);
        return new int[]{session.mover.moved(), session.mover.trips(), meter.perHour(), meter.seconds(),
            account.chamber == null ? 0 : account.chamber.outputs.size(), session.mover.filled(), session.mover.stock(), session.mover.space(),
            r[0], r[1], session.mover.spaceMost(), (int) Math.min(Integer.MAX_VALUE / 2, account.allMoved + Math.max(0, session.mover.moved() - tallied)), session.mover.unreachable().size(),
            q == null ? 0 : q[0], lack()};
    }

    /** 走不到的箱子上要不要竖一根光柱。 */
    private boolean showLost;

    public boolean showLost() {
        return showLost;
    }

    public void flipLost() {
        showLost = !showLost;
        marks = account.boxes ? marks() : List.of();
    }

    /** 这一轮搬的盒数、趟数里，已经记进「一共搬过」的有多少；跑着的刻数里还没记进去的。 */
    private int tallied, tripped, ran;
    /** 「家里可能放不下」这一轮说过了。 */
    private boolean shortSaid;
    /** 上次算的时候，放货的箱子是怎么选的。 */
    private int shortFor = -1;

    /**
     * 照总数算，家里还差几盒放不下。放得下、或者估的数还不靠谱，是 0。
     * 靠谱是说：至少开过 3 个箱子，而且开过五分之一；或者全都开过了。正在清点的话等它点完。
     */
    private int lack() {
        if (session.mover.surveying()) return 0;
        int[] r = session.mover.remaining();
        int most = session.mover.spaceMost();
        if (r[0] < 0 || most < 0 || r[0] <= most || r[1] == 1 && session.mover.opened() < Math.max(3, (account.sources.size() + 4) / 5)) return 0;
        return r[0] - most;
    }

    /** 家里放不放得下，提前算一算。放不下就早点说，不用等到最后一趟才停下来。每秒看一次。 */
    private void roomCheck() {
        if (account.role != Session.Role.MOVER) return;
        if (session.state() == Session.State.IDLE) {
            shortSaid = false;
            return;
        }
        // 放货的箱子改选过了：重新算，还不够的话再说一次
        int picked = account.chamber == null ? 0 : account.chamber.outputs.size() * 31 + account.chamber.sorts.size();
        if (picked != shortFor) {
            shortFor = picked;
            shortSaid = false;
        }
        if (shortSaid || session.state() != Session.State.RUNNING) return;
        // 按种类放、又清点过：每一类各算各的，比只看总数准
        java.util.Map<dadou.banyun.core.Loot.Kind, Integer> over = new java.util.EnumMap<>(dadou.banyun.core.Loot.Kind.class);
        int[] q = session.mover.shortBySort(over);
        if (q != null && q[0] > 0) {
            shortSaid = true;
            StringBuilder b = new StringBuilder();
            over.forEach((k, n) -> b.append(b.isEmpty() ? "" : "、").append(k.label).append(" ").append(n).append(" 盒"));
            String t = "按种类放的话，这几类自己的箱子不够放：" + b + "，一共多出 " + q[2] + " 盒；「都可以放」的箱子" + (q[1] > 0 ? "只放得下 " + q[1] + " 盒" : "没有空位") + "，还差 " + q[0] + " 盒，也就是 "
                + (q[0] + Meter.DUB - 1) / Meter.DUB + " 个大箱子";
            alarm("家里可能放不下：" + t + "。让珍珠号在「准备」里再选几个放货的箱子，不用停");
            phone("家里可能放不下", t + "。让珍珠号再选几个放货的箱子，不用停。");
            return;
        }
        int[] r = session.mover.remaining();
        int most = session.mover.spaceMost(), lack = lack();
        if (lack <= 0) return;
        shortSaid = true;
        String t = "放货的箱子最多还放得下 " + most + " 盒，要搬的还有" + (r[1] == 1 ? "大约 " : " ") + r[0] + " 盒，差 " + lack + " 盒，也就是 " + (lack + Meter.DUB - 1) / Meter.DUB + " 个大箱子";
        alarm("家里可能放不下：" + t + "。让珍珠号在「准备」里再选几个放货的箱子，不用停");
        phone("家里可能放不下", t + "。让珍珠号再选几个放货的箱子，不用停。");
    }

    @Override
    public String numbers() {
        return Arrays.stream(tally()).mapToObj(String::valueOf).collect(Collectors.joining(" "));
    }

    /** 为什么停下来了。是另一个号先停的话，直接写它那边的原因，不用切窗口去看。 */
    public String why() {
        String r = session.reason(), b = hub.buddyDoing(), k = "已暂停：";
        return !r.startsWith("对方通知") || !b.startsWith(k) || b.contains("对方通知") ? r : (account.role == Session.Role.MOVER ? "珍珠号说，" : "搬运号说，") + b.substring(k.length());
    }

    /** 面板的字换来换去：自带的、游戏原来的。 */
    public void flipFont() {
        account.plainFont = !account.plainFont;
        save();
        info(account.plainFont ? "面板改用游戏原来的字了" : "面板改用自带的字了");
    }

    /** 参数全部改回默认。珍珠点、箱子、账号不动。 */
    public void defaults() {
        Account d = new Account().fix();
        copy(d.cfg, account.cfg);
        account.link = d.link;
        account.port = d.port;
        account.silent = d.silent;
        account.hud = d.hud;
        account.hudMid = d.hudMid;
        account.hudRight = d.hudRight;
        account.boxes = d.boxes;
        account.sound = d.sound;
        account.hideWhispers = d.hideWhispers;
        account.plainFont = d.plainFont;
        noVoice.reset();
        save();
        info("参数都改回默认了");
    }

    /** 流程一直拿着同一份参数，所以是改里面的数，不是换一份新的。 */
    private static void copy(Cfg from, Cfg to) {
        for (Field f : Cfg.class.getFields())
            try {
                if (!Modifier.isStatic(f.getModifiers()) && !Modifier.isTransient(f.getModifiers())) f.set(to, f.get(from));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
    }

    @Override
    public String full() {
        return session.mover.full();
    }

    @Override
    public void save() {
        // 取消选中的箱子，之前满没满也一起忘掉：再选回来的时候会重新看
        if (account.role == Session.Role.PEARL && account.chamber != null && !account.chamber.full.isEmpty()) account.chamber.full.retainAll(new HashSet<>(account.chamber.outputs));
        sync();
        store.save(me, account);
        hub.tellChamber();
        refresh();
    }

    /** 正在跑的时候不让改模式和珍珠点。 */
    public boolean busy() {
        return session.state() == Session.State.RUNNING || session.state() == Session.State.STARTING;
    }

    public void role(Session.Role r) {
        if (busy()) {
            alarm("正在运行，先停止再换模式");
            return;
        }
        account.role = r;
        save();
    }

    public void pick(Picker.Mode m) {
        if (busy() && m == Picker.Mode.CHAMBER) {
            alarm("正在运行，先停止再换珍珠点");
            return;
        }
        mc.gui.setScreen(null);
        picker.start(m);
    }

    private void pickedChamber(Chamber c) {
        account.chamber = c;
        save();
    }

    @Override
    public void chamber(Chamber c) {
        account.chamber = c;
        save();
    }

    /** 一键选上附近所有大箱子。 */
    public void pickNear(int radius) {
        if (mc.player == null) return;
        BlockPos p = mc.player.blockPosition();
        List<Chest> near = game.doubleChestsNear(Space.pos(p), radius);
        int n = Picker.addAll(account, game.dim(), near);
        save();
        info("附近 " + radius + " 格内新选上 " + n + " 个大箱子，现在一共选了 " + account.sources.size() + " 个");
    }

    /** 把附近的大箱子一次全选成放货的箱子。 */
    public void storeNear(int radius) {
        Chamber c = account.chamber;
        if (mc.player == null || c == null) return;
        if (!c.dim.equals(game.dim())) {
            alarm("这里和珍珠点不在同一个世界，不能选放货的箱子");
            return;
        }
        List<Chest> had = List.copyOf(c.outputs);
        // 以前选过又取消的箱子，种类不能留着
        c.sorts.removeIf(s -> !had.contains(s.chest));
        int n = Picker.addAll(c, game.doubleChestsNear(Space.pos(mc.player.blockPosition()), radius), mc.player.getX(), mc.player.getY(), mc.player.getZ());
        // 按种类放：新选上的这些，记上现在定的那一类
        if (picker.brush != null) for (Chest x : c.outputs) if (!had.contains(x)) c.kind(x, picker.brush);
        save();
        info("附近 " + radius + " 格内新选上 " + n + " 个" + (n > 0 && picker.brush != null ? "（只放" + picker.brush.label + "）" : "") + "，现在一共 " + c.outputs.size() + " 个放货的箱子"
            + (c.outputs.isEmpty() ? "" : "，最多放 " + c.outputs.size() * Picker.EACH + " 盒"));
    }

    /** 你清空过几个放满了的箱子：之前记着的都忘掉，下次重新去看。 */
    public void lookAgain() {
        if (account.chamber == null) return;
        int n = account.chamber.full.size();
        account.chamber.full.clear();
        save();
        hub.again();
        info("记着放满了的 " + n + " 个箱子都忘掉了，搬运号会重新去开着看");
    }

    public void clearStores() {
        if (account.chamber == null) return;
        account.chamber.outputs.clear();
        account.chamber.sorts.clear();
        save();
        info("放货的箱子都取消了，搬运号到家后自己找");
    }

    public void clearSources() {
        account.sources.clear();
        account.sourceDim = "";
        save();
        info("已清空选中的箱子");
    }

    public void clearHome() {
        account.home.clear();
        session.mover.setHomeChests(account.home);
        save();
        info("已忘掉自己基地的存放箱子，下一趟会重新找");
    }

    /** 开着的、会捣乱的功能。 */
    public List<String> trouble() {
        List<String> l = new ArrayList<>();
        for (String[] t : TROUBLE) {
            Module m = Modules.get().get(t[0]);
            if (m != null && m.isActive()) l.add(t[1]);
        }
        if (!grabbing().isEmpty()) l.add("InventoryTweaks 的 auto-steal 或 auto-dump 会抢着搬箱子里的东西");
        return l;
    }

    /** 装了 RusherHack 没有。它开了什么，只能从它存的设置里看。 */
    public static final boolean RUSHER = FabricLoader.getInstance().isModLoaded("rusherhack");
    /** 装了 Singularity 没有。它开了什么，插件看不到。 */
    public static final boolean SINGULARITY = FabricLoader.getInstance().isModLoaded("singularity");

    /** RusherHack 里开着的、会坏事的功能。 */
    public List<String> rusher() {
        List<String> l = new ArrayList<>(Rusher.bad());
        if (account.role == Session.Role.MOVER && Rusher.quits()) l.add(0, "AutoDisconnect 血量低就退出，搬运号每趟都要自杀，多半会被它踢下线");
        return l;
    }

    /** InventoryTweaks 里开着的自动拿、自动放。 */
    private static List<Setting<Boolean>> grabbing() {
        List<Setting<Boolean>> l = new ArrayList<>();
        Module m = Modules.get().get("inventory-tweaks");
        if (m == null || !m.isActive()) return l;
        for (String s : GRAB) {
            Setting<Boolean> on = m.settings.get(s, Boolean.class);
            if (on != null && on.get()) l.add(on);
        }
        return l;
    }

    public void calmTrouble() {
        for (String[] t : TROUBLE) {
            Module m = Modules.get().get(t[0]);
            if (m != null && m.isActive()) m.disable();
        }
        for (Setting<Boolean> s : grabbing()) s.set(false);
        info("会捣乱的功能都关掉了");
    }

    // ------------------------------------------------------------------ 旁白

    /** 刚关掉旁白，等进了游戏再告诉你。 */
    private boolean hushed;

    /**
     * 旁白会把每个刚打开的界面念一遍。Windows 让同一台电脑上的声音排队念，一次只念一个：
     * 双开时后念的那一边要等前一边念完，等的时候整个游戏都停住。听不见也不代表它没在念。
     */
    void quiet() {
        Watch.start(mc.gameDirectory.toPath().resolve("logs"), mc.getUser().getName());
        Diary.start(mc.gameDirectory.toPath().resolve("logs"), mc.getUser().getName());
        if (RUSHER) Rusher.start(mc.gameDirectory.toPath());
        if (noVoice.get() && mc.options.narrator().get() != NarratorStatus.OFF) {
            silence();
            mc.options.save();
            hushed = true;
            MeteorClient.LOG.warn("大豆搬运：游戏自带的旁白开着，已经关掉。双开时它会让界面卡死");
        }
        if (hushed && mc.player != null) {
            hushed = false;
            alarm("发现游戏自带的「旁白」（读屏幕的声音）开着，已经帮你关掉。双开时两边的旁白要排队念，一开界面就会卡死。"
                + "想留着它的话，在 Meteor 菜单里把这个插件的 narrator-off 关掉");
        }
    }

    /** 面板上的「关掉旁白」开关。 */
    public boolean voiceOff() {
        return noVoice.get();
    }

    public void flipVoice() {
        noVoice.set(!noVoice.get());
    }

    /** 直接改掉设置的值。走正常的开关，它会再念一句「旁白：关」，又要排队。 */
    private void silence() {
        OptionInstance<NarratorStatus> o = mc.options.narrator();
        try {
            Field f = OptionInstance.class.getDeclaredField("value");
            f.setAccessible(true);
            f.set(o, NarratorStatus.OFF);
        } catch (ReflectiveOperationException | RuntimeException e) {
            o.set(NarratorStatus.OFF);
        }
    }

    // ------------------------------------------------------------------ 事件

    /** 插件自己出错时：记进日志、两个号一起暂停、告诉你，但不让游戏崩溃。在 2b2t 掉出去又要排队。 */
    public void safe(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException | LinkageError e) {
            long now = System.currentTimeMillis();
            if (now - lastCrash < 5000) return;
            lastCrash = now;
            MeteorClient.LOG.error("大豆的物资搬运助手出错了", e);
            Diary.error("出错", "搬运助手自己出错了", e);
            try {
                session.pause(account.role == Session.Role.PEARL ? "BOT" : "MOVER", "插件自己出错了", true);
                game.halt();
                alarm("插件自己出错了：" + e + "。已经记进日志，跟 Claude 说一声就能修");
            } catch (RuntimeException | LinkageError again) {
                MeteorClient.LOG.error("停下来的时候又出错了", again);
            }
        }
    }

    /** 做好的字形作废了，从头准备。可能在别的线程里被叫到，所以只留个记号，回到游戏线程再动手。 */
    void cold() {
        cold = true;
    }

    private boolean chatReady() {
        return mc.player != null && mc.getConnection() != null && System.currentTimeMillis() - joined > 6000;
    }

    /** 排在最后：别的功能先动完，最后以这里摆的角度和按键为准。 */
    @EventHandler(priority = EventPriority.LOWEST)
    private void onTick(TickEvent.Pre event) {
        Body.begin();
        long since = Pace.start();
        safe(this::tick);
        Pace.stop(Pace.Part.TICK, since);
    }

    private void tick() {
        load();
        String bad = store.problem();
        if (bad != null) warn("设置没存上：" + bad);
        for (Runnable r; (r = later.poll()) != null; ) r.run();
        phone.tick();
        for (String c; (c = phone.poll()) != null; ) {
            String heard = c;
            safe(() -> remote(heard));
        }
        if (age % 20 == 3) report(System.currentTimeMillis());
        if (++age % 200 == 0) remember();
        hub.tick(chatReady());
        if (leave()) return;
        rejoin.tick();
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (back && mc.gui.screen() == null) {
            back = false;
            if (session.running()) mc.gui.setScreen(new Panel(this));
        }
        game.guarding = session.running() && account.role == Session.Role.MOVER;
        account.cfg.lag = lag();
        game.tick();
        picker.tick();
        session.tick();
        meter.tick(session);
        if (account.role == Session.Role.MOVER && session.state() == Session.State.RUNNING) ran++;
        if (age % 20 == 7) roomCheck();
        // 搬完了、停下来了：把搬回家的东西写成清单。正搬着的时候每五分钟也写一次，游戏万一崩了，清单还在
        if (age % 40 == 11 && session.state() != Session.State.RUNNING && session.state() != Session.State.STARTING) {
            session.mover.settleLoot();
            lootList();
        } else if (age % 6000 == 11) lootList();
        // 状态栏和画框不用每帧都算，隔几刻算一次，画的时候直接用
        if (age % 5 == 0) refresh();
        if (!fought && Body.fought()) {
            fought = true;
            info("有别的功能每刻都在把视角拧回去（多半是 Singularity 的 No Rotate，里面的 Eager Leading 开着）。没关系，插件会自己按住角度，照样能干活");
        }
        String news = Pace.news();
        if (!news.isEmpty()) warn(news);
    }

    /** 你碰了键盘或者鼠标。 */
    void touched() {
        game.used();
        touchedAt = System.currentTimeMillis();
    }

    /** 手机那条等了多少刻；已经在关了。 */
    private int parted;
    private boolean closing;

    /**
     * 两个号都要退出游戏的时候，由这里关掉整个游戏。不是只断开连接：那样别的功能会自己连回去。
     * 正在关的话返回 true。
     */
    private boolean leave() {
        if (closing) return true;
        if (solo != null) {
            // 没在搬运的号：等发到手机的那条发完就关，最多等五秒
            if (phone.busy() && ++parted < 100) return false;
            closing = true;
            Diary.add("遥控", "关掉游戏：" + solo);
            mc.stop();
            return true;
        }
        if (!session.goodbye()) {
            parted = 0;
            return false;
        }
        if (phone.busy() && ++parted < 100) { // 发到手机的那条还没发完，最多再等五秒
            // 有人在旁边，一秒都不多待：先断开，人就安全了，发完再关游戏
            if (parted == 1 && mc.player != null) mc.player.connection.handleDisconnect(new ClientboundDisconnectPacket(Component.literal("[大豆搬运] " + session.parting() + "。游戏马上就关")));
            return false;
        }
        closing = true;
        remember();
        // 清单要在游戏关掉之前写完
        session.mover.settleLoot();
        java.util.concurrent.Future<?> list = lootList();
        if (list != null) dadou.banyun.core.Work.get(list);
        Diary.add("搬运", "关掉游戏：" + session.parting());
        mc.stop();
        return true;
    }

    @Override
    public void parting(String why, int seconds) {
        String k = stopName();
        alarm(why + "，" + seconds + " 秒后两个号都关掉游戏。先不想退，就" + (k.isEmpty() ? "在面板上点「先别退」" : "按 " + k));
    }

    /** 网络来回一趟要几刻，就是按 Tab 看到的那个延迟。服务器卡的时候，它自己的一刻也变长了，要加上。还不知道就是 0。 */
    private int lag() {
        PlayerInfo me = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
        int slow = (int) Math.ceil(1 / game.pace()) - 1;
        return me == null || me.getLatency() <= 0 ? slow : Math.min(60, me.getLatency() / 50 + 1 + slow);
    }

    /** 搬到哪了，记进文件。游戏突然没了的话，重开以后能接上。 */
    private void remember() {
        boolean on = account.role == Session.Role.MOVER && session.state() != Session.State.IDLE;
        int moved = session.mover.moved(), trips = session.mover.trips();
        if (account.role == Session.Role.MOVER) {
            // 新的一轮从 0 数起
            if (moved < tallied) tallied = 0;
            if (trips < tripped) tripped = 0;
            if (moved > tallied || trips > tripped || ran >= 1200) {
                account.allMoved += moved - tallied;
                account.allTrips += trips - tripped;
                account.allSeconds += ran / 20;
                tallied = moved;
                tripped = trips;
                ran %= 20;
                store.save(me, account);
            }
        }
        List<Chest> empty = on ? session.mover.emptied() : List.of();
        if (on == account.unfinished && (!on || moved == account.moved && trips == account.trips && empty.size() == account.emptied.size())) return;
        account.unfinished = on;
        account.moved = on ? moved : 0;
        account.trips = on ? trips : 0;
        account.emptied = new ArrayList<>(empty);
        store.save(me, account);
    }

    /** 说过一次「有别的功能在拧视角」了。 */
    private boolean fought;

    /** 马上要走路了：这一刻摆好的角度被改掉的话，摆回来，不然会走歪。 */
    @EventHandler(priority = EventPriority.LOWEST)
    private void onStep(PlayerTickMovementEvent event) {
        Body.hold();
    }

    /** 马上要把位置和角度发给服务器了，再看一次。 */
    @EventHandler(priority = EventPriority.LOWEST)
    private void onMove(SendMovementPacketsEvent.Pre event) {
        Body.hold();
    }

    /** 记下服务器真正收到的角度。瞄方块、扔珍珠都要等它对得上才动手。 */
    @EventHandler
    private void onSent(PacketEvent.Sent event) {
        if (event.packet instanceof ServerboundMovePlayerPacket p && p.hasRotation()) Body.told(p.getYRot(0), p.getXRot(0));
        else if (event.packet instanceof ServerboundContainerClickPacket p) game.clicked(p.containerId());
    }

    /**
     * 主线程停在界面切换里的时候，原版故意不回服务器的心跳，停久了就会被踢（连接中断）。
     * 这时由收包的线程直接回，并且不再交给原版，免得回两次，回两次也会被踢。
     */
    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (event.packet instanceof ClientboundSetTimePacket p) game.clock.told(p.gameTime(), System.nanoTime());
        // 点床以后，服务器会说一句「已设置重生点」之类的话。认它的编号，不管游戏是什么语言
        if (event.packet instanceof ClientboundSystemChatPacket s && s.content().getContents() instanceof TranslatableContents t
            && (t.getKey().startsWith("block.minecraft.bed.") || t.getKey().equals("block.minecraft.set_spawn"))) later.add(() -> slept(t.getKey()));
        if (!(event.packet instanceof ClientboundKeepAlivePacket p) || !RenderSystem.isFrozenAtPollEvents()) return;
        ClientPacketListener c = mc.getConnection();
        if (c == null) return;
        event.cancel();
        c.send(new ServerboundKeepAlivePacket(p.getId()));
    }

    /** 服务器说了一句和床有关的话。你自己手动换了复活点的话，也跟着记下是哪张床。 */
    private void slept(String key) {
        game.said(key);
        if (!key.endsWith("set_spawn") || account.role != Session.Role.MOVER || mc.player == null || !game.dim().equals(account.sourceDim)) return;
        var l = game.beds(Space.pos(mc.player.blockPosition()), 5);
        if (l.size() == 1) bed(l.get(0).at()); // 旁边不止一张的话分不清，等复活一次就知道了
    }

    @Override
    public void bed(Pos at) {
        if (at.equals(account.bed)) return;
        account.bed = at;
        session.mover.bed = at;
        store.save(me, account);
    }

    /** 把面板上的字分摊到每一刻慢慢准备好。从进主菜单起就在准备，不管插件开没开，这样第一次右键它、第一次开面板都不会卡。 */
    void warm() {
        if (cold) {
            cold = false;
            Ink.forget();
            warm = 0;
            rehearsed = false;
        }
        if (Panel.resized()) {
            warm = 0;
            rehearsed = false;
        }
        // 加载画面还在时字体没准备好，这时做出来的都是空白方块，等加载完再说
        if (warm == -2 || !mc.isGameLoadFinished()) return;
        if (warm >= 0) {
            if (hunt == null || new Panel(this).words(warm++, Ink::prepare)) return;
            warm = -1;
            Ink.menu(title + description + OPEN + FIX);
            for (SettingGroup q : settings) for (Setting<?> x : q) Ink.menu(x.title + x.description);
        }
        Ink.tick(mc.player != null && mc.gui.screen() == null);
        if (warm == -1 && Ink.waiting() == 0) {
            warm = -2;
            MeteorClient.LOG.info("大豆搬运：准备好了 {} 个汉字，平均每个 {} 毫秒", Ink.count(), String.format(Locale.ROOT, "%.2f", Ink.cost()));
        }
    }

    private double wasX, wasZ;
    private float wasYaw, wasPitch;
    private long movedAt;

    /** 人站着没动、视角也没动，超过一秒。 */
    private boolean idle() {
        if (mc.player == null) return true;
        long now = System.nanoTime();
        double x = mc.player.getX(), z = mc.player.getZ();
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        if (Math.abs(x - wasX) + Math.abs(z - wasZ) > 0.01 || yaw != wasYaw || pitch != wasPitch) movedAt = now;
        wasX = x;
        wasZ = z;
        wasYaw = yaw;
        wasPitch = pitch;
        return now - movedAt > 1_000_000_000L;
    }

    /** 每一帧一次，插件没开也会叫。 */
    void frame(GuiGraphicsExtractor g) {
        Pace.beat();
        Ink.frame(g, idle());
        if (rehearsed || warm != -2 || Ink.left() > 0) return;
        rehearsed = true;
        MeteorClient.LOG.info("大豆搬运：汉字都画过一遍了，第一次画平均每个 {} 毫秒", String.format(Locale.ROOT, "%.2f", Ink.drawCost()));
    }

    @EventHandler
    private void onJoin(GameJoinedEvent event) {
        joined = System.currentTimeMillis();
        game.fresh();
        Body.forget();
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) {
        safe(() -> {
            // 点得太快的话 2b2t 不说为什么，直接断开。只能看是不是刚点完一大批
            int now = game.clicks(1300), all = game.clicks(5200);
            if (session.running() && account.role == Session.Role.MOVER) {
                note("断开的时候：前 1.3 秒点了 " + now + " 下，前 5.2 秒点了 " + all + " 下");
                // 已经减过一次的话，按减过的来算
                if (now > 0 && all >= (account.cfg.burst ? Math.min(RUSHED, account.cfg.most * 4 / 5) : RUSHED)) rejoin.rushed(all);
            }
            session.left();
            game.halt();
            picker.stop();
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onChat(ReceiveMessageEvent event) {
        safe(() -> {
            if (hub.chat(event.getMessage().getString())) event.cancel();
        });
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        if (game.stop(event.packet)) {
            event.cancel();
            return;
        }
        safe(() -> {
            if (event.packet instanceof ServerboundChatCommandPacket p) hub.typed(p.command());
            else if (event.packet instanceof ServerboundChatCommandSignedPacket p) hub.typed(p.command());
        });
    }

    @EventHandler
    private void onContent(InventoryEvent event) {
        game.synced(event.packet.containerId());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onScreen(OpenScreenEvent event) {
        if (game.blockScreen(event.screen)) event.cancel();
        // 每趟都要自杀一次，死亡和加载的画面会把面板挤掉。记下来，复活以后帮你开回去
        else if (mc.gui.screen() instanceof Panel && event.screen != null && !(event.screen instanceof Panel)) back = session.running();
    }

    /** 面板是被死亡画面挤掉的，等下要开回来。 */
    private boolean back;

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onInteract(InteractBlockEvent event) {
        safe(() -> interact(event));
    }

    /** 放珍珠的时候，自动吃东西、快速使用、手滑右键都会把手里的珍珠扔歪，全拦下。用右键选东西的时候也一样，不然会把手里的珍珠扔出去。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onUse(InteractItemEvent event) {
        if (!game.shooting() && (game.hands() || picker.mode() != Picker.Mode.OFF)) event.toReturn = InteractionResult.FAIL;
    }

    /** 箱子上常常挂着展示框。用右键选东西的时候不要去转它。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onEntity(InteractEntityEvent event) {
        if (picker.mode() != Picker.Mode.OFF) event.cancel();
    }

    private void interact(InteractBlockEvent event) {
        if (game.clicking()) return;
        if (game.hands()) {
            event.cancel();
            return;
        }
        BlockPos p = event.result.getBlockPos();
        if (picker.clicked(p)) {
            event.cancel();
            return;
        }
        // 运行时谁都不许手点活板门，防止手滑拉错珍珠
        boolean on = session.state() == Session.State.RUNNING || session.pearl.phase() != PearlFlow.Phase.OFF;
        if (on && mc.level.getBlockState(p).getBlock() instanceof TrapDoorBlock) {
            event.cancel();
            if (System.currentTimeMillis() - lastBlocked > 2000) warn("运行时不让手点活板门，防止拉错珍珠。要点的话先暂停");
            lastBlocked = System.currentTimeMillis();
        }
    }

    // ------------------------------------------------------------------ 提示

    /** 说过的一句话。kind：0 普通，1 要留意，2 要处理。 */
    public record Said(String time, String text, int kind) {
    }

    /** 最近说过的话，新的在前面。2b2t 聊天刷屏很快，在面板里也能看到。 */
    private final ArrayDeque<Said> recent = new ArrayDeque<>();
    private static final int KEEP = 12;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    public List<Said> recent() {
        return List.copyOf(recent);
    }

    private void say(String text, int rgb, int kind) {
        recent.addFirst(new Said(LocalTime.now().format(CLOCK), text, kind));
        while (recent.size() > KEEP) recent.removeLast();
        Diary.add("搬运", (kind == 2 ? "（要处理）" : kind == 1 ? "（留意）" : "") + text);
        ChatUtils.sendMsg("大豆搬运", Component.literal(dadou.banyun.core.Veil.mask(text)).withStyle(s -> s.withColor(rgb)));
    }

    @Override
    public void info(String text) {
        say(text, 0xD5DBE3, 0);
    }

    @Override
    public void warn(String text) {
        say(text, 0xFFC857, 1);
    }

    @Override
    public void alarm(String text) {
        lastAlarm = text;
        lastAlarmAt = System.currentTimeMillis();
        say(text, 0xFF7A7A, 2);
        if (account.sound) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2f, 1));
    }

    @Override
    public void phone(String title, String text) {
        Diary.add("手机", title + "　" + text);
        String who = account.role == Session.Role.PEARL ? "珍珠号" : "搬运号";
        phone.send(title.startsWith(who) ? title : who + "：" + title, text, buttons());
    }

    // ------------------------------------------------------------------ 手机遥控

    /** 发到手机的通知下面带哪几个按钮：看现在在干什么。遥控没开就不带。 */
    public List<String> buttons() {
        if (!phone.remote()) return List.of();
        boolean route = hunt != null && hunt.stages().route().on();
        if (!hauling()) return route ? List.of("进度", "下一段", "退出") : List.of("进度", "退出");
        return switch (session.state()) {
            // 出了问题停下来的，要你在电脑前看过才能继续，所以不给「继续」
            case PAUSED -> session.byHand() ? List.of("继续", "进度", "退出") : List.of("进度", "退出");
            case RUNNING, STARTING -> List.of("进度", "暂停", "退出");
            default -> route ? List.of("进度", "下一段", "退出") : List.of("进度", "退出");
        };
    }

    /** 回话的时候，前面写是哪个号。 */
    private String who() {
        return !hauling() ? mc.getUser().getName() : account.role == Session.Role.PEARL ? "珍珠号" : "搬运号";
    }

    /** 这个号现在算不算搬运的号：搬运助手开着，而且选了是搬运号还是珍珠号。只开着狩猎的号不算。 */
    private boolean hauling() {
        return isActive() && account.role != Session.Role.NONE;
    }

    /** 搬运助手没打开时自己数的刻数。 */
    private int awayAge;

    /**
     * 搬运助手没打开的时候（只开着狩猎的号）：手机上发来的指令、定时报进度、在手机上叫它退出，也照常管。
     * 由插件每刻叫一次。搬运助手开着的话这些在 tick() 里做，这里什么都不做。
     */
    void away() {
        if (isActive()) return;
        for (String c; (c = phone.poll()) != null; ) {
            String heard = c;
            safe(() -> remote(heard));
        }
        if (++awayAge % 20 == 3) report(System.currentTimeMillis());
        leave();
    }

    private void answer(String title, String text) {
        answer(title, text, buttons());
    }

    private void answer(String title, String text, List<String> buttons) {
        Diary.add("遥控", "回话：" + title + "　" + text);
        phone.send(who() + "：" + title, text, buttons);
    }

    /** 现在怎么样了，一段话。发到手机上的，不带坐标。 */
    public String progress() {
        StringBuilder b = new StringBuilder();
        Session.State st = session.state();
        if (hauling()) {
            int[] n = account.role == Session.Role.MOVER ? tally() : hub.buddyNumbers();
            if (st == Session.State.IDLE && (n == null || n[1] == 0)) b.append("没在搬运。");
            else {
                b.append(st == Session.State.PAUSED ? "停着：" + why() + "。" : st == Session.State.RUNNING ? "正在搬。" : st == Session.State.STARTING ? "正在开始。" : "搬运已经停了。");
                if (n != null) {
                    b.append("搬了 ").append(n[0]).append(" 盒（").append(Meter.dub(n[0])).append(" dub），跑完 ").append(n[1]).append(" 趟");
                    if (n[2] > 0) b.append("，每小时 ").append(n[2]).append(" 盒");
                    b.append("。");
                    String a = ahead(n);
                    if (!a.isEmpty() && st != Session.State.IDLE) b.append(a).append("。");
                    if (n.length > 12) {
                        if (n[7] >= 0) b.append("家里还放得下 ").append(n[7]).append(" 盒。");
                        else if (n[10] >= 0) b.append("家里最多还放得下 ").append(n[10]).append(" 盒。");
                        if (n[12] > 0) b.append("有 ").append(n[12]).append(" 个箱子走不到。");
                    }
                }
            }
        }
        String r = hunt == null ? "" : hunt.stages().brief();
        if (!r.isEmpty()) b.append(b.isEmpty() ? "" : "\n").append(r);
        if (b.isEmpty()) b.append("没在搬运，也没在飞路线。");
        if (mc.player != null) b.append("\n血 ").append((int) Math.ceil(mc.player.getHealth())).append(mc.player.isDeadOrDying() ? "，人死了，停在死亡画面" : "").append("。");
        else b.append("\n人不在服务器里。");
        return b.toString();
    }

    /** 你上一次碰键盘鼠标是什么时候。 */
    private long touchedAt = System.currentTimeMillis();
    /** 下一次报进度是什么时候。0 是现在没在忙。 */
    private long reportAt;
    /** 离开电脑这么久才报进度：你就在旁边看着的话，不用往手机上发。 */
    private static final long AWAY = 600_000;
    /** 只有测试的时候用：隔这么多秒就报一次，人在不在都报。平时是 0。 */
    private static final long LAB_REPORT = Long.getLong("dadou.report", 0);

    /** 人不在电脑前的时候，隔一阵往手机上报一次进度。每秒看一次。 */
    private void report(long now) {
        boolean route = hunt != null && hunt.stages().route().on();
        boolean busy = hauling() && account.role == Session.Role.MOVER && session.state() == Session.State.RUNNING || route && !(hauling() && account.role == Session.Role.PEARL && hub.direct());
        int every = phone.every();
        if (!busy || every <= 0 || !phone.on()) {
            reportAt = 0;
            return;
        }
        long gap = LAB_REPORT > 0 ? LAB_REPORT * 1000 : every * 60_000L;
        if (reportAt == 0) {
            reportAt = now + gap;
            return;
        }
        if (now < reportAt) return;
        reportAt = now + gap;
        if (LAB_REPORT == 0 && now - Math.max(touchedAt, hunt == null ? 0 : hunt.touchedAt()) < AWAY) return;
        Diary.add("手机", "定时报进度");
        phone.send(who() + "：进度", progress(), buttons());
    }

    // ------------------------------------------------------------------ 战利品清单

    /** 清单已经写到第几盒了；上一份写在哪。 */
    private int listed;
    /** 这一轮的清单文件名里的时间：第一次写的时候定下来。 */
    private String lootStamp;
    private volatile String lootFile = "";

    public String lootFile() {
        return lootFile;
    }

    /** 放清单的文件夹。 */
    public java.nio.file.Path lootDir() {
        return store.dir().resolve("loot");
    }

    /** 这一轮搬回家的东西写成一份清单：一份给人看的 txt，一份表格用的 csv。搬完、停下、退出的时候写，正搬着每五分钟也写一次；没有新搬的就不写。 */
    private java.util.concurrent.Future<?> lootList() {
        if (account.role != Session.Role.MOVER) return null;
        dadou.banyun.core.Loot.Tally t = session.mover.hauled();
        if (t.boxes() < listed) { // 新的一轮：换一个文件
            listed = 0;
            lootStamp = null;
        }
        if (t.boxes() == 0 || t.boxes() == listed) return null;
        listed = t.boxes();
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        String stamp = String.format(java.util.Locale.ROOT, "%04d-%02d-%02d_%02d-%02d", now.getYear(), now.getMonthValue(), now.getDayOfMonth(), now.getHour(), now.getMinute());
        // 同一轮中途停下来几次，都写进同一个文件，不会一晚上攒出一堆
        if (lootStamp == null) lootStamp = stamp;
        String file = lootStamp;
        int moved = session.mover.moved(), trips = session.mover.trips();
        StringBuilder txt = new StringBuilder(), csv = new StringBuilder("\uFEFF类别,名字,数量\n");
        txt.append("大豆的物资搬运助手　战利品清单\n").append("时间：").append(stamp.replace('_', ' ').replaceAll("(\\d\\d)-(\\d\\d)$", "$1:$2")).append("　账号：").append(me).append('\n');
        txt.append("搬回家 ").append(moved).append(" 盒（").append(Meter.dub(moved)).append(" 个 dub），跑了 ").append(trips).append(" 趟").append(t.boxes() == moved ? "" : t.boxes() < moved ? "。这份清单记了其中 " + t.boxes() + " 盒：游戏中途重开过的话，重开以前搬的在上一份清单里" : "。清单上记了 " + t.boxes() + " 盒，和搬的数差一点")
            .append("\n\n每一类几盒\n");
        for (dadou.banyun.core.Loot.Kind k : dadou.banyun.core.Loot.Kind.values()) if (t.boxes(k) > 0) {
            txt.append("  ").append(k.label).append("　").append(t.boxes(k)).append(" 盒\n");
            csv.append("盒子,").append(k.label).append(',').append(t.boxes(k)).append('\n');
        }
        var top = t.top(60);
        txt.append("\n里面最多的东西").append(top.size() == 60 ? "（前 60 样）" : "").append('\n');
        for (var e : top) {
            String name = game.itemName(e.getKey());
            txt.append("  ").append(name).append("　").append(e.getValue()).append(" 个\n");
        }
        for (var e : t.top(100_000)) csv.append("东西,").append(game.itemName(e.getKey()).replace(',', ' ')).append(" (").append(e.getKey()).append("),").append(e.getValue()).append('\n');
        java.nio.file.Path dir = store.dir().resolve("loot"), a = dir.resolve(file + "_" + me + ".txt"), b = dir.resolve(file + "_" + me + ".csv");
        return dadou.banyun.core.Work.run(() -> {
            try {
                java.nio.file.Files.createDirectories(dir);
                java.nio.file.Files.writeString(a, txt.toString());
                java.nio.file.Files.writeString(b, csv.toString());
                lootFile = a.toString();
                Diary.add("搬运", "战利品清单写好了：" + a.getFileName());
            } catch (java.io.IOException e) {
                Diary.add("搬运", "战利品清单没写成：" + e);
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ 我去睡了

    /**
     * 「我去睡了」：睡觉前该看的几样列出来给你看一眼；你点了「设好，去睡」，再替你把该设的设好。
     * 只列、只设，不替你点开始，也不动正在搬的东西。
     */
    public void sleep() {
        List<Ask.Line> l = new ArrayList<>();
        int bad = 0;
        boolean mover = account.role == Session.Role.MOVER;
        int[] n = mover ? tally() : hub.buddyNumbers();
        Session.State st = session.state();
        boolean linked = hub.direct();
        if (!linked) bad++;
        l.add(new Ask.Line("两个号", linked ? "连着。" : "没连上。另一个号的游戏要开着，账号的模式也要选好。", linked ? Look.GOOD : Look.BAD));
        String a = n == null ? "" : ahead(n);
        l.add(new Ask.Line("搬运", st == Session.State.RUNNING ? "正在搬。" + (a.isEmpty() ? "" : a + "。") : st == Session.State.PAUSED ? "停着：" + why() + "。先处理好、点继续，再去睡。"
            : "还没开始。设好以后，记得点「开始」再走。", st == Session.State.RUNNING ? Look.GOOD : Look.WARN));
        if (st != Session.State.RUNNING) bad++;
        if (!phone.on()) bad++;
        l.add(new Ask.Line("手机", !phone.on() ? "没开。出了事你不知道。在「手机」那一页打开。" : phone.bad() ? phone.state() + "。" : phone.remote() ? "开着，遥控也开着：在手机上能看进度、暂停、退出。"
            : "开着。遥控没开：手机上只能看，不能管。", !phone.on() ? Look.BAD : phone.bad() || !phone.remote() ? Look.WARN : Look.GOOD));
        if (n != null && n.length > 12) {
            // 一趟大概搬多少：跑过几趟就按跑过的算，没跑过按装满算
            int per = n[1] > 0 ? Math.max(1, n[0] / n[1]) : 62, trips = n[8] > 0 ? (n[8] + per - 1) / per : n[8] == 0 ? 0 : -1;
            if (n[6] >= 0) l.add(new Ask.Line("珍珠", "正在用的珍珠盒里还有 " + n[6] + " 颗" + (trips < 0 ? "。" : "，大约还要跑 " + trips + " 趟。" + (n[6] < trips ? "这一盒不够，用完会换下一盒；一盒都没有了会停下来等你。" : "")),
                trips >= 0 && n[6] < trips ? Look.WARN : Look.GOOD));
            else l.add(new Ask.Line("珍珠", "还不知道珍珠盒里有几颗，搬运号开工以后才知道。", 0));
            boolean fits = n[8] < 0 || n[10] < 0 || n[8] <= n[10];
            // 按种类放：总数放得下，可是有几类自己的箱子不够、「都可以放」的也不够
            int bySort = n.length > 13 ? n[13] : 0;
            if (!fits || bySort > 0) bad++;
            if (bySort > 0 && fits) l.add(new Ask.Line("家里", "按种类放的话可能放不下，还差 " + bySort + " 盒。让珍珠号再选几个「都可以放」的箱子。", Look.BAD));
            else l.add(new Ask.Line("家里", n[8] < 0 || n[10] < 0 ? "还不知道放不放得下，开工一会儿就知道了。" : fits ? "放得下：要搬的" + (n[9] == 1 ? "大约 " : " ") + n[8] + " 盒，最多还能放 " + n[10] + " 盒。"
                : "可能放不下，还差 " + (n[8] - n[10]) + " 盒。让珍珠号再选几个放货的箱子。", n[8] < 0 || n[10] < 0 ? 0 : fits ? Look.GOOD : Look.BAD));
            if (n[12] > 0) l.add(new Ask.Line("箱子", "有 " + n[12] + " 个箱子走不到，里面的东西今晚搬不了。", Look.WARN));
        }
        if (hunt != null) for (dadou.banyun.hunt.Ready.Item i : hunt.ready())
            if (i.what() == dadou.banyun.hunt.Ready.What.REJOIN) l.add(new Ask.Line("掉线", i.say() + (i.ok() && account.cfg.rejoin ? "回来以后会自己接着搬。" : ""), i.ok() ? Look.GOOD : Look.WARN));
        String risk = mover ? game.risk() : null;
        if (risk != null) l.add(new Ask.Line("小心", risk, Look.WARN));
        l.add(new Ask.Line("", "点「设好，去睡」会替你做这几件事：搬完以后两个号都退出；看到不认识的人，先回家放好货再退出；每 " + (phone.every() == 0 ? 60 : phone.every()) + " 分钟往手机上报一次进度；现在就往手机上发一条，你看看收到没有。", 0));
        Runnable back = () -> mc.gui.setScreen(new Panel(this));
        mc.gui.setScreen(new Ask(bad == 0 ? "都好了，可以去睡" : "还有 " + bad + " 样没弄好", bad == 0 ? Look.GOOD : Look.WARN, l, List.of(new Ask.Choice("设好，去睡", bad == 0, () -> {
            account.cfg.quit = true;
            if (account.cfg.foe == 0) account.cfg.foe = 1;
            save();
            if (phone.on()) {
                if (phone.every() == 0) phone.every(60);
                Diary.add("手机", "我去睡了");
                phone.send(who() + "：晚安", progress() + "\n搬完以后两个号都会退出。", buttons());
            }
            info("设好了：搬完都退出，有人来先回家再退" + (phone.on() ? "，手机上发了一条，看看收到没有" : "。手机没开，出了事不会通知你"));
            back.run();
        }), new Ask.Choice("先不睡", false, back)), back));
    }

    /** 确认退出用的四位数，和什么时候问的。 */
    private String quitCode = "";
    private long quitAsked;
    /** 没在搬运的号，在手机上叫它退出：因为什么。平时是 null。 */
    private String solo;

    /** 手机上发来一句话。在游戏线程里办。 */
    private void remote(String raw) {
        Remote.Ask ask = Remote.parse(raw);
        Diary.add("遥控", "手机上发来一条，认成「" + (ask.cmd() == Remote.Cmd.UNKNOWN ? "不认识" : ask.cmd().label) + "」");
        // 两个窗口直连着的时候，只让搬运号办、搬运号回话，不然每一条都回两遍
        if (hauling() && account.role == Session.Role.PEARL && hub.direct()) return;
        long now = System.currentTimeMillis();
        boolean hauling = hauling();
        Session.State st = session.state();
        dadou.banyun.hunt.Route route = hunt == null ? null : hunt.stages().route();
        boolean flying = route != null && (route.on() || route.held());
        switch (ask.cmd()) {
            case STATUS -> answer("进度", progress());
            case PAUSE -> {
                if (!hauling) {
                    if (flying) answer("没暂停", "这个号没在搬运。路线想停的话，发「停下路线」。");
                    return;
                }
                if (st == Session.State.RUNNING || st == Session.State.STARTING) {
                    session.order(Order.PAUSE);
                    answer("已暂停", "两个号都停下了。要接着搬，点「继续」。", List.of("继续", "进度", "退出"));
                } else answer("没暂停", st == Session.State.PAUSED ? "本来就停着：" + why() + "。" : "现在没在搬运。");
            }
            case RESUME -> {
                if (!hauling) return;
                if (st == Session.State.PAUSED && session.byHand()) {
                    session.order(Order.RESUME);
                    answer("继续了", "接着刚才的往下搬。要是马上又停下来，会再发一条告诉你为什么。", List.of("进度", "暂停", "退出"));
                } else if (st == Session.State.PAUSED) {
                    // 珍珠、机关、箱子出了问题才停的：手机上看不到游戏里是什么样，不能隔着手机就让它接着干
                    answer("没继续", "这次是出了问题才停下来的：" + why() + "。要你在电脑前看过、处理好，再在电脑上点继续。手机上只能继续你自己叫停的。", List.of("进度", "退出"));
                } else answer("没动", st == Session.State.RUNNING ? "本来就在搬。" : "现在没在搬运。开始搬要在电脑上点，手机上只能继续。");
            }
            case QUIT -> {
                quitCode = String.format(java.util.Locale.ROOT, "%04d", new java.security.SecureRandom().nextInt(10_000));
                quitAsked = now;
                boolean out = hauling && account.role == Session.Role.MOVER && st == Session.State.RUNNING;
                answer("真的要退出吗", (hauling ? "两个号都会关掉游戏" : "这个号会关掉游戏") + "，不会自己连回来。两分钟以内点下面的按钮才算数。"
                    + (out ? "「回家再退」是先把手上这一趟送回家再退，货不会留在半路。" : ""), out ? List.of("马上退出 " + quitCode, "回家再退 " + quitCode) : List.of("马上退出 " + quitCode));
            }
            case QUIT_NOW, QUIT_HOME -> {
                // 四位数对不上：不是给这个窗口的，或者是老早以前的按钮。不吭声
                if (quitCode.isEmpty() || !ask.code().equals(quitCode)) return;
                quitCode = "";
                if (now - quitAsked > 120_000) {
                    answer("没退出", "这个按钮过期了。还想退出的话，再发一次「退出」。");
                    return;
                }
                String why = "你在手机上点了退出";
                if (!hauling) {
                    solo = why;
                    alarm(why + "，马上关掉游戏");
                    answer("退出了", "这个号关掉游戏了，不会自己连回来。", List.of());
                } else if (session.quit(why, ask.cmd() == Remote.Cmd.QUIT_HOME)) answer("先回家", "搬运号把手上这一趟送回家、放好，然后两个号一起退出。退出的时候会再发一条。", List.of("进度"));
            }
            case NEXT -> {
                if (!flying && hauling) return;
                String no = route == null ? "这个号没有路线" : !route.on() ? "路线没在飞" : hunt.stages().skip();
                answer(no.isEmpty() ? "去下一段了" : "没换", no.isEmpty() ? hunt.stages().brief() : no + "。");
            }
            case HALT -> {
                if (!flying && hauling) return;
                if (route != null && route.on()) {
                    hunt.stages().stop();
                    answer("路线停下了", "不会再飞下一个点。navigator 会把正在飞的这一段飞完，然后停在那里。", List.of("进度", "退出"));
                } else answer("没动", "路线本来就没在飞。");
            }
            case HELP -> answer("能用的指令", Remote.ALL + "。直接发这几个字就行。");
            default -> answer("没听懂", "能用的指令有：" + Remote.ALL + "。");
        }
    }

    @Override
    public void note(String text) {
        MeteorClient.LOG.info("大豆搬运：{}", text);
        Diary.add("搬运", text);
    }

    /** 正在做哪一步，给日志看。没在搬是空的。 */
    String step() {
        if (session == null || session.state() == Session.State.IDLE && session.pearl.phase() == PearlFlow.Phase.OFF) return "";
        return account.role.label + "，" + session.state().label + "，" + session.doing();
    }

    /** 搬空的基地，在狩猎的本子里也标成搬空了。 */
    @Override
    public void emptied() {
        if (hunt != null) hunt.emptied(account.sourceDim, account.sources);
    }

    @Override
    public void homeChests(List<Chest> list) {
        account.home = new ArrayList<>(list);
        save();
    }

    @Override
    public void changed() {
        if (session == null) return;
        if (session.running()) clearAlarm();
        remember();
    }

    // ------------------------------------------------------------------ 画

    /** 屏幕角上的状态栏。 */
    @EventHandler
    private void onRender2D(Render2DEvent event) {
        safe(() -> {
            if (!turns.isEmpty() && mc.gui.screen() == null) Tags.draw(event.graphics, turns, event.tickDelta);
            status(event);
        });
    }

    /** 正在选放货的箱子：箱子上写着它是第几个，先选的先放。近的排前面。 */
    private List<Tags.Tag> turns = List.of();

    private List<Tags.Tag> turns() {
        Chamber c = account.chamber;
        if (picker.mode() != Picker.Mode.OUTPUTS || c == null || mc.player == null || !c.dim.equals(game.dim())) return List.of();
        Vec3 eye = mc.player.getEyePosition();
        record Turn(int n, Chest at, double far) {
        }
        List<Turn> l = new ArrayList<>();
        for (int i = 0; i < c.outputs.size(); i++) {
            Chest x = c.outputs.get(i);
            double d = x.dist(eye.x, eye.y, eye.z);
            if (d < 40) l.add(new Turn(i + 1, x, d));
        }
        l.sort(Comparator.comparingDouble(Turn::far));
        // 定了种类的，在第几个后面写上是哪一类
        return l.stream().map(t -> new Tags.Tag(t.at.midX(), t.at.a().y() + 0.6, t.at.midZ(), null, t.n + (c.kind(t.at) == null ? "" : " " + c.kind(t.at).label), "", 0xFF5EAAFF, false)).toList();
    }

    /** 状态栏上写什么，没有就是不画。 */
    private Bar.Info bar;
    private int bottom;

    private void refresh() {
        // 只在狩猎的时候，搬运那条「没在运行」就不占地方了
        boolean idle = hunt != null && hunt.isActive() && picker.mode() == Picker.Mode.OFF && session.state() == Session.State.IDLE && session.pearl.phase() == PearlFlow.Phase.OFF;
        bar = account.hud && !idle && (account.role != Session.Role.NONE || picker.mode() != Picker.Mode.OFF) ? info() : null;
        marks = account.boxes ? marks() : List.of();
        turns = turns();
    }

    private Bar.Info info() {
        Look k = Look.of(account.role);
        if (picker.mode() != Picker.Mode.OFF)
            return new Bar.Info(k, Look.WARN, false, picker.probing() ? "正在检测里面有没有可以拉的珍珠，先别走开" : picker.mode().label, picker.count() > 0 ? "已选 " + picker.count() + " 个" : "",
                picker.probing() ? List.of() : picker.brushed().isEmpty() ? List.of(picker.mode().how, (picker.mode() == Picker.Mode.CHAMBER ? "不选了就按 " : "选好后按 ") + panelName() + " 回面板")
                    : List.of(picker.mode().how, picker.brushed(), "选好后按 " + panelName() + " 回面板"));
        String buddy = hub.buddyDoing(), other = (account.partner.isEmpty() ? "另一个号" : account.partner) + "：" + (buddy.isEmpty() ? hub.status() : buddy);
        boolean mover = account.role == Session.Role.MOVER;
        if (session.parting() != null)
            return new Bar.Info(k, Look.WARN, true, "还有 " + session.partingIn() + " 秒，两个号一起关掉游戏", "", List.of(session.parting(), "先不想退就" + (stopName().isEmpty() ? "在面板里点「先别退」" : "按 " + stopName())));
        return switch (session.state()) {
            case PAUSED -> session.returning()
                ? new Bar.Info(k, Look.WARN, false, "掉线停下来了，等两个号都到位会自己接着搬", "", List.of(why(), other))
                : new Bar.Info(k, Look.BAD, true, "停下来了：" + why(), "", List.of("处理好以后" + (pauseName().isEmpty() ? "" : "按 " + pauseName() + " 或者") + "在面板里点继续"));
            case RUNNING -> {
                int[] n = mover ? tally() : hub.buddyNumbers();
                String side = n == null ? "" : (mover ? "第 " + session.mover.round() + " 趟　" : "") + n[0] + " 盒" + (n[2] > 0 ? "　" + n[2] + " 盒/时" : ""), wait = mover ? session.mover.waiting() : "";
                List<String> more = new ArrayList<>();
                if (!wait.isEmpty()) more.add(wait);
                String ahead = ahead(n);
                if (!ahead.isEmpty()) more.add(ahead);
                more.add(other);
                yield new Bar.Info(k, wait.isEmpty() ? Look.GOOD : Look.WARN, false, mover ? session.mover.phase().label : session.pearl.phase().label, side, more);
            }
            case STARTING -> new Bar.Info(k, Look.WARN, false, session.doing(), "", List.of(other));
            default -> new Bar.Info(k, k.soft, false, session.pearl.phase() != PearlFlow.Phase.OFF ? session.doing() : account.role.label, "", List.of("没在运行，按 " + panelName() + " 打开面板", other));
        };
    }

    /** 一句话：还剩多少、几点搬完。还不知道就是空的。里面没有坐标。 */
    public static String ahead(int[] n) {
        if (n == null || n.length < 13 || n[8] < 0) return "";
        if (n[8] == 0) return "选的箱子都搬完了";
        String[] e = Meter.eta(n[8], n[2], java.time.LocalDateTime.now());
        return "还剩" + (n[9] == 1 ? "大约 " : " ") + n[8] + " 盒" + (e == null ? "" : "，预计 " + e[0] + " 搬完（还要 " + e[1] + "）");
    }

    private void status(Render2DEvent event) {
        if (bar == null || mc.gui.screen() instanceof Panel || mc.gui.screen() instanceof Ask) return;
        long since = Pace.start();
        bottom = Bar.draw(event.graphics, bar, hudPlace(), 0);
        Pace.stop(Pace.Part.HUD, since);
    }

    private static final Color FULL = new Color(123, 216, 143), DONE = new Color(120, 126, 136), BAD = new Color(255, 96, 96),
        HOME = new Color(94, 170, 255), DOOR = new Color(80, 220, 235), ASK = new Color(255, 214, 90);

    /** 要画的一个框。隔几刻算一次，每帧只管画。 */
    private record Mark(double x1, double y1, double z1, double x2, double y2, double z2, Color side, Color line, boolean beam) {
        Mark(double x1, double y1, double z1, double x2, double y2, double z2, Color side, Color line) {
            this(x1, y1, z1, x2, y2, z2, side, line, false);
        }

        double x() {
            return (x1 + x2) / 2;
        }

        double y() {
            return (y1 + y2) / 2;
        }

        double z() {
            return (z1 + z2) / 2;
        }
    }

    /** 多远以内画框，多近才连面一起画。 */
    private static final double FAR = 64, NEAR = 20;
    /** 光柱多高，多远以内画。 */
    private static final double BEAM = 48, BEAM_FAR = 200;

    private List<Mark> marks = List.of();

    private List<Mark> marks() {
        List<Mark> l = new ArrayList<>();
        String dim = game.dim();
        if (account.role == Session.Role.MOVER && dim.equals(account.sourceDim))
            for (Chest c : account.sources) {
                int n = session.mover.leftIn(c);
                frame(l, c, n == -2 ? BAD : n == 0 ? DONE : FULL);
                // 走不到的箱子：竖一根细细的红柱子，离得远、隔着墙也找得到
                if (n == -2 && showLost) l.add(new Mark(c.midX() - 0.12, c.a().y() + 1, c.midZ() - 0.12, c.midX() + 0.12, c.a().y() + 1 + BEAM, c.midZ() + 0.12, BAD, BAD, true));
            }
        Chamber c = account.chamber;
        if (c != null && c.dim.equals(dim)) {
            block(l, c.door, DOOR);
            for (Pos p : c.lids) block(l, p, DONE);
            for (Chest x : c.outputs) {
                int n = session.mover.spaceIn(x);
                frame(l, x, n == -2 ? BAD : n == 0 ? DONE : HOME);
            }
        }
        Chamber q = picker.maybe();
        if (q != null) {
            block(l, q.door, ASK);
            for (Pos p : q.lids) block(l, p, DONE);
            if (q.sign != null) block(l, q.sign, ASK);
        }
        return l;
    }

    /** 给选中的箱子、活板门画框。 */
    @EventHandler
    private void onRender3D(Render3DEvent event) {
        safe(() -> outline(event));
    }

    private void outline(Render3DEvent event) {
        if (!account.boxes || mc.player == null || marks.isEmpty() && picker.found().isEmpty()) return;
        long since = Pace.start();
        Vec3 eye = mc.player.getEyePosition();
        double yaw = Math.toRadians(mc.player.getYRot()), pitch = Math.toRadians(mc.player.getXRot());
        double lx = -Math.sin(yaw) * Math.cos(pitch), ly = -Math.sin(pitch), lz = Math.cos(yaw) * Math.cos(pitch);
        for (Mark m : marks) {
            double dx = m.x() - eye.x, dy = m.y() - eye.y, dz = m.z() - eye.z, d = dx * dx + dy * dy + dz * dz;
            if (m.beam) {
                // 光柱很高，按横着离多远算，在背后也画（人可能正抬头、低头）
                if (dx * dx + dz * dz < BEAM_FAR * BEAM_FAR) event.renderer.box(m.x1, m.y1, m.z1, m.x2, m.y2, m.z2, m.side, m.line, ShapeMode.Both, 0);
                continue;
            }
            // 太远的、在背后的不画
            if (d > FAR * FAR || d > 36 && dx * lx + dy * ly + dz * lz < 0) continue;
            event.renderer.box(m.x1, m.y1, m.z1, m.x2, m.y2, m.z2, m.side, m.line, d < NEAR * NEAR ? ShapeMode.Both : ShapeMode.Lines, 0);
        }
        // 把检测到的珍珠框出来，再从牌子连一条线过去
        Chamber q = picker.maybe();
        if (q != null) for (Probe.Pearl p : picker.found()) {
            event.renderer.box(p.x() - 0.2, p.y() - 0.1, p.z() - 0.2, p.x() + 0.2, p.y() + 0.3, p.z() + 0.2, thin(BAD), BAD, ShapeMode.Both, 0);
            if (q.sign != null) event.renderer.line(q.sign.x() + 0.5, q.sign.y() + 0.5, q.sign.z() + 0.5, p.x(), p.y() + 0.1, p.z(), BAD);
        }
        Pace.stop(Pace.Part.BOXES, since);
    }

    private static Color thin(Color c) {
        return new Color(c.r, c.g, c.b, 45);
    }

    private static void block(List<Mark> l, Pos p, Color c) {
        l.add(new Mark(p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1, thin(c), c));
    }

    private static void frame(List<Mark> l, Chest c, Color color) {
        double x1 = Math.min(c.a().x(), c.b().x()), z1 = Math.min(c.a().z(), c.b().z());
        double x2 = Math.max(c.a().x(), c.b().x()) + 1, z2 = Math.max(c.a().z(), c.b().z()) + 1;
        double g = 0.0625;
        l.add(new Mark(x1 + g, c.a().y(), z1 + g, x2 - g, c.a().y() + 0.875, z2 - g, thin(color), color));
    }
}
