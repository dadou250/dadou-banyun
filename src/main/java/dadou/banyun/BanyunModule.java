package dadou.banyun;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Pos;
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
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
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
    private final McGame game = new McGame(this, () -> account().partner, this::save);
    private final Hub hub = new Hub(this, store, this, (to, text) -> mc.player.connection.sendCommand("w " + to + " " + text));
    private final Picker picker = new Picker(this, this, this::pickedChamber, this::safe);
    /** 别的线程里来的话，回到游戏线程再说。 */
    private final ConcurrentLinkedQueue<Runnable> later = new ConcurrentLinkedQueue<>();
    private final Phone phone = new Phone(MeteorClient.FOLDER.toPath().resolve("dadou-banyun"), s -> later.add(() -> info(s)));
    private final Rejoin rejoin = new Rejoin(this);

    private final Meter meter = new Meter();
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
        sync();
        if (half) session.restore(moved, trips);
    }

    /** 把设置同步给流程。 */
    private void sync() {
        if (Ink.plain(account.plainFont)) cold();
        game.silent = account.silent;
        game.soft = account.cfg.shallowOk;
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

    private void panelKey() {
        if (mc.gui.screen() instanceof Panel p) p.onClose();
        else if (mc.gui.screen() == null) open();
    }

    private void pauseKey() {
        if (!free() || mc.player == null) return;
        session.order(session.state() == Session.State.PAUSED ? Order.RESUME : Order.PAUSE);
    }

    private void stopKey() {
        if (free() && mc.player != null) session.order(Order.STOP);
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

    /** 搬了几盒、跑了几趟、一小时多少盒、跑了多少秒、收到几个放货的箱子、其中几个放满了、珍珠盒里还有几颗、还能放几盒。不知道的是 -1。 */
    public int[] tally() {
        return new int[]{session.mover.moved(), session.mover.trips(), meter.perHour(), meter.seconds(),
            account.chamber == null ? 0 : account.chamber.outputs.size(), session.mover.filled(), session.mover.stock(), session.mover.space()};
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
    public void save() {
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
        int n = Picker.addAll(c, game.doubleChestsNear(Space.pos(mc.player.blockPosition()), radius));
        save();
        info("附近 " + radius + " 格内新选上 " + n + " 个，现在一共 " + c.outputs.size() + " 个放货的箱子" + (c.outputs.isEmpty() ? "" : "，最多放 " + c.outputs.size() * Picker.EACH + " 盒"));
    }

    public void clearStores() {
        if (account.chamber == null) return;
        account.chamber.outputs.clear();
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
            try {
                session.pause(account.role == Session.Role.PEARL ? "BOT" : "MOVER", "插件自己出错了", true);
                game.halt();
                alarm("插件自己出错了：" + e + "。请把 logs 文件夹里的 latest.log 发给 Claude 来修");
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
        if (++age % 200 == 0) remember();
        hub.tick(chatReady());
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
        // 状态栏和画框不用每帧都算，隔几刻算一次，画的时候直接用
        if (age % 5 == 0) refresh();
        if (!fought && Body.fought()) {
            fought = true;
            info("有别的功能每刻都在把视角拧回去（多半是 Singularity 的 No Rotate，里面的 Eager Leading 开着）。没关系，插件会自己按住角度，照样能干活");
        }
        String news = Pace.news();
        if (!news.isEmpty()) warn(news);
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
        if (on == account.unfinished && (!on || moved == account.moved && trips == account.trips)) return;
        account.unfinished = on;
        account.moved = on ? moved : 0;
        account.trips = on ? trips : 0;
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
            if (new Panel(this).words(warm++, Ink::prepare)) return;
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
        game.clock.reset();
        Body.forget();
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) {
        safe(() -> {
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
        ChatUtils.sendMsg("大豆搬运", Component.literal(text).withStyle(s -> s.withColor(rgb)));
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
        String who = account.role == Session.Role.PEARL ? "珍珠号" : "搬运号";
        phone.send(title.startsWith(who) ? title : who + "：" + title, text);
    }

    @Override
    public void note(String text) {
        MeteorClient.LOG.info("大豆搬运：{}", text);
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
        safe(() -> status(event));
    }

    /** 状态栏上写什么，没有就是不画。 */
    private Bar.Info bar;

    private void refresh() {
        bar = account.hud && (account.role != Session.Role.NONE || picker.mode() != Picker.Mode.OFF) ? info() : null;
        marks = account.boxes ? marks() : List.of();
    }

    private Bar.Info info() {
        Look k = Look.of(account.role);
        if (picker.mode() != Picker.Mode.OFF)
            return new Bar.Info(k, Look.WARN, false, picker.probing() ? "正在检测里面有没有可以拉的珍珠，先别走开" : picker.mode().label, picker.count() > 0 ? "已选 " + picker.count() + " 个" : "",
                picker.probing() ? List.of() : List.of(picker.mode().how, (picker.mode() == Picker.Mode.CHAMBER ? "不选了就按 " : "选好后按 ") + panelName() + " 回面板"));
        String buddy = hub.buddyDoing(), other = (account.partner.isEmpty() ? "另一个号" : account.partner) + "：" + (buddy.isEmpty() ? hub.status() : buddy);
        boolean mover = account.role == Session.Role.MOVER;
        return switch (session.state()) {
            case PAUSED -> session.returning()
                ? new Bar.Info(k, Look.WARN, false, "掉线停下来了，等两个号都到位会自己接着搬", "", List.of(why(), other))
                : new Bar.Info(k, Look.BAD, true, "停下来了：" + why(), "", List.of("处理好以后" + (pauseName().isEmpty() ? "" : "按 " + pauseName() + " 或者") + "在面板里点继续"));
            case RUNNING -> {
                int[] n = mover ? tally() : hub.buddyNumbers();
                String side = n == null ? "" : (mover ? "第 " + session.mover.round() + " 趟　" : "") + n[0] + " 盒" + (n[2] > 0 ? "　" + n[2] + " 盒/时" : ""), wait = mover ? session.mover.waiting() : "";
                yield new Bar.Info(k, wait.isEmpty() ? Look.GOOD : Look.WARN, false, mover ? session.mover.phase().label : session.pearl.phase().label, side, wait.isEmpty() ? List.of(other) : List.of(wait, other));
            }
            case STARTING -> new Bar.Info(k, Look.WARN, false, session.doing(), "", List.of(other));
            default -> new Bar.Info(k, k.soft, false, session.pearl.phase() != PearlFlow.Phase.OFF ? session.doing() : account.role.label, "", List.of("没在运行，按 " + panelName() + " 打开面板", other));
        };
    }

    private void status(Render2DEvent event) {
        if (bar == null || mc.gui.screen() instanceof Panel || mc.gui.screen() instanceof Ask) return;
        long since = Pace.start();
        Bar.draw(event.graphics, bar, account.hudMid ? 2 : account.hudRight ? 3 : 1);
        Pace.stop(Pace.Part.HUD, since);
    }

    private static final Color FULL = new Color(123, 216, 143), DONE = new Color(120, 126, 136), BAD = new Color(255, 96, 96),
        HOME = new Color(94, 170, 255), DOOR = new Color(80, 220, 235), ASK = new Color(255, 214, 90);

    /** 要画的一个框。隔几刻算一次，每帧只管画。 */
    private record Mark(double x1, double y1, double z1, double x2, double y2, double z2, Color side, Color line) {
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

    private List<Mark> marks = List.of();

    private List<Mark> marks() {
        List<Mark> l = new ArrayList<>();
        String dim = game.dim();
        if (account.role == Session.Role.MOVER && dim.equals(account.sourceDim))
            for (Chest c : account.sources) {
                int n = session.mover.leftIn(c);
                frame(l, c, n == -2 ? BAD : n == 0 ? DONE : FULL);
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
