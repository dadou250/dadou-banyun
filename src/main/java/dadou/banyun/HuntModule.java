package dadou.banyun;

import com.mojang.blaze3d.platform.InputConstants;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Work;
import dadou.banyun.flow.Session;
import dadou.banyun.hunt.Atlas;
import dadou.banyun.hunt.Book;
import dadou.banyun.hunt.Clue;
import dadou.banyun.hunt.Finder;
import dadou.banyun.hunt.Gate;
import dadou.banyun.hunt.HuntSet;
import dadou.banyun.hunt.Journal;
import dadou.banyun.hunt.Lands;
import dadou.banyun.hunt.Lookout;
import dadou.banyun.hunt.Raw;
import dadou.banyun.hunt.Ready;
import dadou.banyun.hunt.Rescue;
import dadou.banyun.hunt.Ringer;
import dadou.banyun.hunt.Route;
import dadou.banyun.hunt.Settle;
import dadou.banyun.hunt.Site;
import dadou.banyun.hunt.Still;
import dadou.banyun.hunt.Thing;
import dadou.banyun.hunt.Trip;
import dadou.banyun.hunt.Where;
import dadou.banyun.hunt.Wounds;
import dadou.banyun.mc.Blows;
import dadou.banyun.mc.Herd;
import dadou.banyun.mc.Marks;
import dadou.banyun.mc.Navigator;
import dadou.banyun.mc.Rusher;
import dadou.banyun.mc.Scout;
import dadou.banyun.mc.Server;
import dadou.banyun.mc.Shot;
import dadou.banyun.ui.Ask;
import dadou.banyun.ui.Bar;
import dadou.banyun.ui.Look;
import dadou.banyun.ui.Panel;
import dadou.banyun.ui.Tags;
import dadou.banyun.ui.Toast;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.widgets.WWidget;
import meteordevelopment.meteorclient.gui.widgets.containers.WVerticalList;
import meteordevelopment.meteorclient.gui.widgets.pressable.WButton;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.KeybindSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.combat.AutoLog;
import meteordevelopment.meteorclient.systems.modules.combat.AutoTotem;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.render.NametagUtils;
import meteordevelopment.meteorclient.utils.world.TickRate;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 大豆的狩猎助手：一边飞一边找基地，找到的都记进本子，要紧的发到手机。 */
public final class HuntModule extends Module {
    private static final String OPEN = "Open panel  打开中文面板";
    private static final Path DIR = MeteorClient.FOLDER.toPath().resolve("dadou-banyun");

    private final Setting<Keybind> panelKey = settings.getDefaultGroup().add(new KeybindSetting.Builder()
        .name("panel-key-打开面板")
        .description("Opens the panel when the hauling module is off. 搬运助手没开的时候，按这个键打开中文面板。")
        .defaultValue(Keybind.fromKey(InputConstants.KEY_F7))
        .action(() -> safe(this::panelKey))
        .build()
    );

    private final BanyunModule haul;
    private final HuntSet set = new HuntSet(DIR);
    private final Book book = new Book(() -> mc.getUser().getName());
    /** 翻开的是哪个服务器的本子。没进服务器的时候是 2b2t 的，或者上次那本。 */
    private Journal journal = new Journal(DIR, "book");
    private String shelf = "2b2t";
    /** 交给后台去写、还没写完的几件事。关游戏的时候要补上。 */
    private volatile List<Book.Event> flying = List.of();
    private final Finder finder = new Finder(new Lands(Atlas.get()), book, set.get().rules);
    private final Scout scout = new Scout(finder);
    private final Herd herd = new Herd(finder);
    private final Shot shot = new Shot(DIR.resolve("pictures"));
    private final Marks marks = new Marks();
    private final Lookout lookout = new Lookout();
    private final Still still = new Still();
    /** 飞行自救：想的和动手的。 */
    private final Medic medic;
    private final Rescue rescue;
    /** 阶段飞行：到了一个点，自动飞下一个。 */
    private final Stages stages;
    /** 没打开的时候也要数着的刻数。 */
    private int beat, turn;
    /** 飞行自救用的钟：服务器卡着的时候它也停着。 */
    private long clock, lastPilot;
    /** 自己这边弹卡片、说一句；往手机上发。手机那边等久一点，看得更全。 */
    private final Settle show = new Settle(2500, 8000), ring = new Settle(6000, 25_000);
    private final ConcurrentLinkedQueue<Runnable> later = new ConcurrentLinkedQueue<>();

    /** 本子读完了没有。 */
    private boolean loaded, loading;
    /** 等本子读完再做的事。 */
    private final List<Runnable> opened = new ArrayList<>();
    /** 有人要看本子：开了模块，或者打开过面板。 */
    private boolean wanted;
    /** 这次打开以后才看到的，才值得说。 */
    private long since;
    private int age;
    private long lastCrash, lastPhoto, inside;
    private String insideId = "";
    /** 正盯着哪一条，它画出来有多久了，周围全画完有多久了。 */
    private String watched = "";
    private int drawn, calm;
    /** 抢着拍的，还没补过。 */
    private final Set<String> rough = new HashSet<>();
    private boolean dead, wasIn;
    private int left;
    private boolean syncing;
    /** 被什么弄伤的；从你走开算起的这一趟。 */
    private final Wounds wounds = new Wounds();
    private final Blows blows = new Blows();
    private final Trip trip = new Trip();
    /** 上一趟的小结，面板上还能再看；还没来得及说的，进了游戏再说。 */
    private List<String> last = List.of(), untold = List.of();
    /** 上一次碰键盘鼠标是什么时候；这一趟提醒过没有。 */
    private long touched = System.currentTimeMillis();
    private boolean reminded;
    /** 什么时候掉的线，后来又往手机上喊过几次。0 是没掉线。 */
    private long out;
    private int nags;
    /** 这次打开以后新找到几个：基地、可疑。 */
    private int bases, hints;

    public HuntModule(Category category, BanyunModule haul) {
        super(category, "DaDou-大豆的狩猎助手",
            "Finds hidden bases while you travel and keeps them in one notebook. 按 F7 打开中文面板。",
            "hunt", "狩猎", "找基地", "大豆");
        this.haul = haul;
        runInMainMenu = true;
        finder.home = this::home;
        medic = new Medic(haul, (text, bad) -> say(text, bad ? 0xFFC857 : 0x8FD3FF), this::phone);
        rescue = new Rescue(medic);
        stages = new Stages(this, haul, rescue, DIR);
    }

    // ------------------------------------------------------------------ 开关

    @Override
    public void onActivate() {
        since = System.currentTimeMillis();
        bases = hints = 0;
        shelf();
        open(false);
        lookout.reset();
        scout.again();
    }

    @Override
    public void onDeactivate() {
        scout.stop();
        herd.clear();
        shot.clear();
        marks.show(Map.of());
        sync(true);
        toast = null;
        bar = null;
        boxes = List.of();
        beams = List.of();
        tags = List.of();
    }

    /** 进了哪个服务器，就翻开哪个服务器的本子。 */
    private void shelf() {
        if (mc.level == null) return;
        String[] k = Server.book();
        shelf = k[1];
        Journal was = journal;
        if (k[0].equals(was.name)) return;
        // 上一本没写完的，写完再收起来
        List<Book.Event> mine = book.drain();
        if (!mine.isEmpty()) Work.run(() -> {
            was.sync(mine);
            return null;
        });
        book.clear();
        finder.forget();
        scout.forget();
        show.clear();
        ring.clear();
        rough.clear();
        bases = hints = 0;
        since = System.currentTimeMillis();
        journal = new Journal(DIR, k[0]);
        loaded = loading = syncing = false;
        open(false);
    }

    /** 在后台把本子读出来。 */
    private void open(boolean again) {
        wanted = true;
        if (loaded || loading && !again) return;
        loading = true;
        Journal j = journal;
        Work.run(() -> {
            try {
                var l = j.open();
                later.add(() -> {
                    if (journal != j) return;
                    // 以前就在本子里的，不用再说一遍
                    for (Site s : l.all()) {
                        show.hush(s.id, rank(s));
                        ring.hush(s.id, 3);
                    }
                    book.become(l);
                    loaded = true;
                    loading = false;
                    List<Runnable> now = List.copyOf(opened);
                    opened.clear();
                    now.forEach(Runnable::run);
                });
            } catch (IOException | RuntimeException e) {
                later.add(() -> {
                    if (journal != j) return;
                    loading = false;
                    warn("本子没读出来：" + e.getMessage() + "。这次找到的先记着，等会再试");
                });
            }
            return null;
        });
    }

    /** 没打开模块也能翻本子。 */
    public void peek() {
        if (!isActive()) shelf();
        open(false);
    }

    /** 翻开的是哪个服务器的本子，给人看的名字。 */
    public String shelfName() {
        return shelf;
    }

    /** 翻开的是不是 2b2t 的本子。 */
    public boolean tb() {
        return journal.name.equals("book");
    }

    @Override
    public WWidget getWidget(GuiTheme theme) {
        WVerticalList l = theme.verticalList();
        WButton a = l.add(theme.button(OPEN)).expandX().widget();
        a.action = () -> {
            if (!isActive()) toggle();
            haul.openHunt();
        };
        l.add(theme.label("Turn this on in game, then press F7. Everything is explained there."));
        return l;
    }

    private void panelKey() {
        if (!haul.isActive()) haul.panelKey();
    }

    private final Setting<Keybind> recordKey = settings.getDefaultGroup().add(new KeybindSetting.Builder()
        .name("record-key-录制模式")
        .description("Hides coordinates this addon shows, for recording or streaming. 录视频、直播的时候按一下，插件写在屏幕上的坐标都盖住；再按一下恢复。")
        .defaultValue(Keybind.none())
        .action(() -> safe(this::recordKey))
        .build()
    );

    /** 搬运助手也开着、设的又是同一个键的话，那边会管，这里不再按一次（按两次等于没按）。 */
    private void recordKey() {
        String mine = recordKey.get().isSet() ? recordKey.get().toString() : "";
        if (haul.isActive() && !mine.isEmpty() && mine.equals(haul.recordName())) return;
        record(!set.get().record);
    }

    /** 开关录制模式按哪个键。没设是空的。 */
    public String recordName() {
        return isActive() && recordKey.get().isSet() ? recordKey.get().toString() : "";
    }

    // ------------------------------------------------------------------ 给面板用的

    public HuntSet.Data set() {
        return set.get();
    }

    /** 开、关录制模式。两个窗口共用这个开关。 */
    public void record(boolean on) {
        set.get().record = on;
        set.save();
        dadou.banyun.core.Veil.set(on);
        if (mc.player != null) safe(this::plot);
        info(on ? "录制模式开了：这个插件写在屏幕上的坐标都盖住了，地图上的标记也收起来了。F3、小地图、别的端显示的坐标要你自己关" : "录制模式关了，坐标照常显示");
    }

    /** 改了设置。看什么、不看什么变了的话，眼前的重新看一遍。 */
    public void saved(boolean look) {
        set.save();
        if (!look || !isActive()) return;
        finder.lands.again();
        scout.again();
    }

    public Book book() {
        return book;
    }

    public Scout scout() {
        return scout;
    }

    public Finder finder() {
        return finder;
    }

    public Shot shot() {
        return shot;
    }

    public Marks marks() {
        return marks;
    }

    public boolean loaded() {
        return loaded;
    }

    /** 这次打开以后：看了多少秒、找到几个基地、几个可疑的。 */
    public int[] tally() {
        return new int[]{(int) ((System.currentTimeMillis() - since) / 1000), bases, hints};
    }

    /** 给一个地方拍张照，现在看到什么就拍什么。 */
    public void photo(Site s) {
        String name = s.id + "-" + Long.toString(System.currentTimeMillis(), 36) + ".png", old = s.pic;
        int far = mc.player == null ? 0 : (int) s.far(mc.player.getX(), mc.player.getZ());
        shot.take(name, file -> {
            Site now = book.get(s.id);
            if (now == null) {
                shot.delete(file);
                return;
            }
            book.photo(now, file, Math.max(1, far), System.currentTimeMillis());
            shot.delete(old);
        });
    }

    /** 不要这条了。 */
    public void ban(Site s) {
        shot.delete(s.pic);
        book.ban(s, System.currentTimeMillis());
    }

    // ------------------------------------------------------------------ 每刻

    private void safe(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException | LinkageError e) {
            long now = System.currentTimeMillis();
            if (now - lastCrash < 5000) return;
            lastCrash = now;
            MeteorClient.LOG.error("大豆的狩猎助手出错了", e);
            Diary.error("出错", "狩猎助手自己出错了", e);
            warn("狩猎助手自己出错了：" + e + "。别的功能照常用。已经记进日志，跟 Claude 说一声就能修");
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        long t = Pace.start();
        safe(this::tick);
        Pace.stop(Pace.Part.HUNT, t);
    }

    /** 模块没开的时候，翻开的本子也要能看、能改、能存。 */
    void idle() {
        // 另一个窗口开了录制，这边也跟着盖
        dadou.banyun.core.Veil.set(set.get().record);
        safe(() -> pilot(System.currentTimeMillis()));
        if (isActive()) return;
        if (beat % 40 == 20 && mc.player != null) safe(this::plot);
        if (wanted) safe(this::chores);
        if (++beat % 20 == 0) safe(() -> {
            long now = System.currentTimeMillis();
            set.tick(now);
            haul.phone().tick();
            stuck(now);
        });
    }

    /** 这个号开没开卡住检测。 */
    public boolean guarding() {
        return set.get().stuck.contains(mc.getUser().getName());
    }

    public void guard(boolean on) {
        String me = mc.getUser().getName();
        if (on) set.get().stuck.add(me);
        else set.get().stuck.remove(me);
        still.reset();
        set.save();
    }

    /** 飞行自救：navigator 卡住了，替你关掉再开；还不行就走去宽敞的地方再飞。狩猎没打开也管。 */
    private void pilot(long now) {
        turn++;
        if (turn % 20 == 0) {
            Diary.tick();
            trace();
            // 刚生成的地和以前有人来过的地各看了多少，两分钟记一次
            if (turn % 2400 == 0 || mc.level == null) {
                String q = scout.tally();
                if (!q.isEmpty()) Diary.add("区块", q);
            }
        }
        body(now);
        stages.tick(now, turn);
        if (mc.player == null || mc.level == null) {
            rescue.away("掉线了，或者退出了服务器");
            medic.clear();
            Navigator.release();
            return;
        }
        if (!set.get().rescue || !Navigator.here()) {
            rescue.drop("你关掉了自救", true);
            medic.clear();
            return;
        }
        boolean hot = medic.tick(now);
        // 服务器卡住、游戏自己停住的那段时间不算：那时候谁都动不了
        long gone = Math.min(1000, now - lastPilot);
        lastPilot = now;
        if (TickRate.INSTANCE.getTimeSinceLastTick() < 5) clock += Math.max(0, gone);
        if (!hot && turn % 4 == 0) rescue.tick(set.get().stuckMinutes, clock);
        if (turn % 20 == 0) medic.note(now);
    }

    /** 不管狩猎开没开都看着：挨打了没有、这一趟飞了多远。 */
    private void body(long now) {
        if (mc.player == null || mc.level == null) {
            blows.forget();
            wounded(wounds.leave());
            return;
        }
        wounded(wounds.tick(mc.player.getHealth(), mc.player.getAbsorptionAmount(), blows.look(), Medic::doing, Blows::near, now));
        if (turn % 20 != 0 || Server.queueing()) return;
        trip.second(Boolean.TRUE.equals(Navigator.on()), mc.player.getX(), mc.player.getZ(), Medic.count(Items.FIREWORK_ROCKET), rescue.stuck(), rescue.saved(), now);
        for (String s : untold) chat(s, 0x8FD3FF); // 日志里已经写过了
        untold = List.of();
        remind(now);
    }

    private void wounded(Wounds.Hurt h) {
        if (h == null) return;
        Diary.add("受伤", h.say());
        trip.hurt(h);
    }

    /** 你碰了键盘或者鼠标：人在电脑前。 */
    void touched() {
        safe(this::greet);
        safe(stages::touched);
    }

    /** 走开很久以后第一次碰，就把这一趟说给你听。 */
    private void greet() {
        long now = System.currentTimeMillis();
        List<String> l = trip.say(now);
        if (!l.isEmpty()) {
            last = untold = l;
            Diary.add("小结", String.join("\n  ", l));
        }
        touched = now;
        reminded = false;
        trip.start(now, rescue.stuck(), rescue.saved());
    }

    /** 上一趟挂机的小结，没有就是空的。 */
    public List<String> last() {
        return last;
    }

    /** 挂机前该开的，各样开着没有。 */
    public List<Ready.Item> ready() {
        boolean known = BanyunModule.RUSHER && Rusher.saved() > 0;
        AutoReconnect auto = Modules.get().get(AutoReconnect.class);
        Boolean back = auto != null && auto.isActive() || Navigator.module("auto-reconnect") || known && Rusher.rejoins() ? Boolean.TRUE : BanyunModule.RUSHER && !known ? null : Boolean.FALSE;
        // 血少下线：RusherHack 没开的话，Meteor 和 Singularity 也有一样的功能
        float quit = known ? Rusher.quitAt() : -1;
        if (quit <= 0 && (Modules.get().isActive(AutoLog.class) || Navigator.module("auto-disconnect"))) quit = Ready.SOME;
        return Ready.look(new Ready.State(BanyunModule.RUSHER, haul.phone().on(), back, quit, known && Rusher.mute(), charm(known), Navigator.shuns(), Navigator.refills()));
    }

    /** 图腾在不在手上，不在的话有没有谁会替你拿。身上没有图腾、还不知道就是 null。 */
    private Boolean charm(boolean known) {
        if (mc.player == null || Medic.count(Items.TOTEM_OF_UNDYING) == 0) return null;
        if (mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || mc.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || Modules.get().isActive(AutoTotem.class) || Navigator.module("auto-totem") || known && Rusher.totem()) return true;
        return BanyunModule.RUSHER && !known ? null : Boolean.FALSE;
    }

    /** 面板上的「替我加上」：让 navigator 避开火。 */
    public void shun() {
        if (Navigator.shun()) info("加好了。以后落地补烟花，会离火两格远");
        else warn("没加上。要你自己去 Singularity 的 Navigator 里，在 Avoid Blocks（避免阻塞）加上 fire 和 soul_fire");
    }

    /** 人走开了、navigator 也飞起来了，还有没开的就提醒一次。 */
    private void remind(long now) {
        if (reminded || !set.get().remind || now - touched < 150_000 || trip.flew() < 60_000) return;
        // RusherHack 隔几分钟才存一次设置。你走开以后它还没存过的话，看到的是旧的，再等等
        if (BanyunModule.RUSHER && Rusher.saved() < touched && now - touched < 900_000) return;
        reminded = true;
        List<String> no = ready().stream().filter(i -> !i.ok() && i.must()).map(Ready.Item::say).toList();
        if (no.isEmpty()) return;
        warn("有 " + no.size() + " 样没开：" + String.join("", no));
        phone("有 " + no.size() + " 样没开", String.join("", no));
    }

    /** 上次记下来的：人在哪个世界、活着没有、搬运做到哪一步。 */
    private String was = "", did = "", gone = "";

    /** 进服务器、掉线、换了世界、死了、搬运走到下一步，都记一行。 */
    private void trace() {
        if (mc.gui.screen() instanceof DisconnectedScreen s) {
            if (!why(s).equals(gone)) {
                Diary.add("人", "掉线画面：" + (gone = why(s)));
                trip.left(brief(gone), System.currentTimeMillis());
            }
        } else gone = "";
        boolean in = mc.player != null && mc.level != null;
        if (in && was.isEmpty()) {
            trip.back(System.currentTimeMillis());
            HuntSet.Data d = set.get();
            Diary.add("人", "进了 " + Server.book()[1] + "，狩猎" + (isActive() ? "开着" : "没开") + "，飞行自救" + (d.rescue ? "开着，" + d.stuckMinutes + " 分钟算卡住" : "关着") + "，手机" + (haul.phone().on() ? "连着" : "没连"));
        } else if (!in && !was.isEmpty()) Diary.add("人", "离开了服务器");
        String at = !in ? "" : mc.player.isDeadOrDying() ? "人死了" : "人在" + Gate.title(Scout.dim()) + (Server.queueing() ? "，在排队" : "");
        if (!at.equals(was)) {
            was = at;
            if (!at.isEmpty()) Diary.add("人", String.format(Locale.ROOT, "%s，%.0f, %.0f, %.0f，血 %.0f", at, mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getHealth()));
        }
        String now = haul.step();
        if (!now.equals(did)) {
            did = now;
            Diary.add("搬运", now.isEmpty() ? "搬运停了" : "现在：" + now);
        }
    }

    public Rescue rescue() {
        return rescue;
    }

    public Stages stages() {
        return stages;
    }

    /** 把路线念一遍，写在聊天栏里。 */
    void routeSay() {
        Route r = stages.route();
        Route.Data d = r.data();
        if (d.stops.isEmpty()) {
            info("阶段飞行的路线里还没有点。加一个：.狩猎 路线 加 1200 -3400。也可以在面板「飞行」那一页填，或者在 Xaero 的大地图上按住 Alt 点右键");
            return;
        }
        info("阶段飞行：" + r.title() + "，一共 " + d.stops.size() + " 个点" + (mc.player == null || !r.on() ? "" : "。" + r.sub(mc.player.getX(), mc.player.getZ())));
        for (int i = 0; i < d.stops.size() && i < 12; i++) {
            Route.Stop s = d.stops.get(i);
            chat("  " + (i + 1) + "　" + s.x + ", " + s.z + (s.w == 1 ? "（主世界）" : s.w == 2 ? "（地狱）" : "") + (s.name.isEmpty() ? "" : "　" + s.name)
                + (s.at > 0 ? "　到了" : s.skipped ? "　跳过了" : r.on() && i == d.next ? "　正在飞" : ""), 0xD5DBE3);
        }
        if (d.stops.size() > 12) chat("  后面还有 " + (d.stops.size() - 12) + " 个", 0xD5DBE3);
    }

    /** 往 Xaero 的地图上标：本子里的地方（开着狩猎、也让标的时候），再加上路线上的点。 */
    private void plot() {
        Map<String, Marks.Mark> m = isActive() && set.get().map ? chart() : new HashMap<>();
        stages.chart(m);
        // 录制的时候地图上什么都不标：大地图、小地图一录进去，位置就露了
        if (dadou.banyun.core.Veil.on()) m.clear();
        marks.show(m);
    }

    /** 路线变了，地图上的标记马上跟着变。 */
    void charted() {
        safe(this::plot);
    }

    /** 狩猎没打开的时候，阶段飞行的那一条也要画出来。 */
    void frame(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        if (isActive() || mc.player == null || mc.gui.screen() instanceof Panel || mc.gui.screen() instanceof Ask || !set.get().hud) return;
        Bar.Info b = stages.bar();
        if (b != null) safe(() -> Bar.draw(g, b, haul.hudPlace(), haul.hudBottom()));
    }

    /** 你自己按的：不等了，现在就救。返回行不行。 */
    public boolean rescueNow() {
        return mc.player != null && Navigator.here() && rescue.now(clock);
    }

    /** 自动寻路卡住了没有。每秒看一次，狩猎没打开也看。 */
    private void stuck(long now) {
        // 开着自救的话，navigator 卡住了先让它自己救，救不回来它会响手机
        if (set.get().rescue && Navigator.here() && rescue.covers()) {
            still.reset();
            return;
        }
        // 排队的时候本来就动不了；搬运的时候珍珠号要一直蹲着，搬运号有它自己的一套
        if (!guarding() || mc.player == null || mc.level == null || haul.isActive() && haul.session().state() != Session.State.IDLE || Server.queueing()) {
            still.reset();
            return;
        }
        // 路线在一个点上歇着，或者刚飞完、人还在终点：不动是说好的，不是卡住
        if (stages.route().resting(mc.player.getX(), mc.player.getZ())) {
            still.reset();
            return;
        }
        int n = still.at(mc.player.getX(), mc.player.getZ(), touched, set.get().stuckMinutes, now);
        if (n == 0) return;
        Boolean nav = Navigator.on();
        String more = (mc.player.isDeadOrDying() ? "人死了，还停在死亡画面。" : "") + (nav == null ? "" : nav ? "Singularity 的寻路还开着。" : "Singularity 的寻路已经停了。");
        alarm("已经 " + n + " 分钟没走出 " + Still.NEAR + " 格，可能卡住了。" + more);
        phone("可能卡住了：" + n + " 分钟没动", "一直没走出 " + Still.NEAR + " 格。" + Gate.title(Scout.dim()) + "。" + more);
    }

    private void chores() {
        age++;
        for (Runnable r; (r = later.poll()) != null; ) r.run();
        shot.tick();
        haul.phone().tick(); // 搬运助手没开的时候，也要看看另一个窗口改没改手机的设置
        if (age % 60 == 0) sync(false);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        chores();
        if (set.tick(now) && mc.level != null) {
            finder.lands.again();
            scout.again();
        }
        if (left > 0 && --left == 0) dropped();
        if (out > 0) nag(now);
        if (mc.player == null || mc.level == null) {
            if (age % 5 == 0) bar = null;
            still.reset();
            return;
        }
        wasIn = true;
        scout.tick();
        String bad = scout.trouble();
        if (!bad.isEmpty()) warn("数区块的时候出错了：" + bad + "。已经跳过那一块，接着看");
        if (age % 20 == 7) stuck(now);
        if (age % 20 == 0) herd.look(Scout.dim(), this::ours, set.get().owners, now);
        if (age % 10 == 0) around(now);
        if (age % 10 == 5) news(now);
        if (age % 40 == 0) plot();
        if (age % 5 == 0) refresh(now);
        if (mc.player.isDeadOrDying()) {
            if (!dead && set.get().lost && !haul.session().running()) phone("死了一次", "狩猎的时候死了。" + Gate.title(Scout.dim()) + "。");
            dead = true;
        } else dead = false;
    }

    /** 自己、另一个号、Meteor 里加过的朋友。 */
    private boolean ours(UUID id) {
        if (id.equals(mc.player.getUUID())) return true;
        PlayerInfo p = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(id);
        return p != null && (haul.mine(p.getProfile().name()) || Friends.get().isFriend(p));
    }

    /** 自己家不用记。搬运助手里选好的珍珠点就是自己家。 */
    private boolean home(String dim, int x, int z) {
        Chamber c = haul.known().chamber;
        int r = set.get().home;
        if (c == null || c.door == null || r <= 0) return false;
        String d = c.dim.replace("minecraft:", "");
        int hx = c.door.x(), hz = c.door.z();
        // 家在主世界的话，地狱里对应的那一小片也是自己的门
        if (d.equals(Gate.WORLD) && dim.equals(Gate.NETHER)) {
            hx = Math.floorDiv(hx, 8);
            hz = Math.floorDiv(hz, 8);
            r = r / 8 + 16;
        } else if (!d.equals(dim)) return false;
        return Math.abs(hx - x) <= r && Math.abs(hz - z) <= r;
    }

    /** 搬运助手把这些箱子全搬空了，本子里那几条跟着标成搬空了。 */
    void emptied(String dim, List<Chest> chests) {
        if (!loaded) {
            peek();
            opened.add(() -> emptied(dim, chests));
            return;
        }
        long now = System.currentTimeMillis();
        for (Chest c : chests) for (Site s : book.near(dim.replace("minecraft:", ""), c.a().x(), c.a().z(), 24)) if (s.state != Site.State.EMPTY) {
            book.state(s, Site.State.EMPTY, now);
            info("「" + s.title() + "」搬空了，本子里已经标好");
        }
    }

    /** 身边的事：有人靠近、东西快用完、走进了一个记过的地方、要不要拍照。 */
    private void around(long now) {
        HuntSet.Data d = set.get();
        // 出生点附近人来人往，见一个说一个太吵了
        if (!d.rules.crowd(Scout.dim(), mc.player.getBlockX(), mc.player.getBlockZ())) for (AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player || mc.getConnection() == null || mc.getConnection().getPlayerInfo(p.getUUID()) == null || ours(p.getUUID())) continue;
            String name = p.getGameProfile().name();
            if (!lookout.near(name, now)) continue;
            int far = (int) p.distanceTo(mc.player);
            alarm("有人靠近：" + name + "，离你 " + far + " 格");
            if (d.near && !haul.session().running()) phone("有人靠近：" + name, "离你 " + far + " 格。" + Gate.title(Scout.dim()) + "。");
        }
        int rockets = 0, totem = 0, sum = 0, most = 0;
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (s.is(Items.FIREWORK_ROCKET)) rockets += s.getCount();
            else if (s.is(Items.TOTEM_OF_UNDYING)) totem++;
            else if (s.is(Items.ELYTRA)) {
                most += s.getMaxDamage();
                sum += s.getMaxDamage() - s.getDamageValue();
            }
        }
        String low = lookout.supplies(mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA), rockets, d.rockets, most == 0 ? -1 : (double) sum / most, totem);
        if (low != null) {
            alarm(low);
            if (d.low && !haul.session().running()) phone("东西快用完了", low + "。");
        }

        Site here = nearest(72);
        if (here == null || here.level() == Site.Level.SCRAP) {
            insideId = "";
            return;
        }
        double far = here.far(mc.player.getX(), mc.player.getZ());
        if (far > 12) insideId = "";
        else if (!here.id.equals(insideId)) {
            insideId = here.id;
            inside = now;
        } else if (now - inside > 4000 && here.state == Site.State.NEW) book.state(here, Site.State.SEEN, now);
        // 第一张：那边一画出来就拍，飞得快的话等不起。四周还没画完就拍了的，等画完了还在看着它就补一张；后来走得更近了也重拍一张
        watch(here);
        boolean hasty = rough.contains(here.id) && far <= here.picFar * 1.15 + 4, nearer = far < here.picFar * 0.55 && here.picFar > 8;
        if (d.photo && !shot.busy() && mc.gui.screen() == null && now - lastPhoto > 3000 && now - here.seen > 2000 && facing(here)
            && (here.pic.isEmpty() ? drawn >= 2 : calm >= 4 && (hasty || nearer))) {
            lastPhoto = now;
            if (calm >= 4) rough.remove(here.id);
            else rough.add(here.id);
            photo(here);
        }
    }

    /**
     * 盯着一个地方看它画出来了没有，半秒看一次。刚进游戏、刚传送过来的时候，区块到了也还要过一会才画得出来，
     * 那时候拍的照片只有天空。
     */
    private void watch(Site s) {
        if (!s.id.equals(watched)) {
            watched = s.id;
            drawn = calm = 0;
        }
        boolean there = mc.levelRenderer.isSectionCompiledAndVisible(new BlockPos(s.x(), s.y(), s.z()), 0);
        drawn = there ? drawn + 1 : 0;
        calm = there && mc.levelRenderer.hasRenderedAllSections() ? calm + 1 : 0;
    }

    /** 那个地方在画面里，不在最边上。从高处飞过去、低头斜着看也算。 */
    private boolean facing(Site s) {
        Vec3 at = new Vec3(s.x() + 0.5, s.y() + 0.5, s.z() + 0.5);
        if (at.distanceTo(mc.player.getEyePosition()) < 3) return false;
        Vector3d v = new Vector3d(at.x, at.y, at.z);
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
        return NametagUtils.to2D(v, 1, false) && v.x > w * 0.12 && v.x < w * 0.88 && v.y > h * 0.12 && v.y < h * 0.9;
    }

    /** 离得最近的、分数最高的那条。 */
    private Site nearest(double most) {
        String dim = Scout.dim();
        Site best = null;
        double v = 0;
        for (Site s : book.near(dim, mc.player.getX(), mc.player.getZ(), most)) {
            double q = s.score() / (s.far(mc.player.getX(), mc.player.getZ()) + 16);
            if (best == null || q > v) {
                best = s;
                v = q;
            }
        }
        return best;
    }

    private static int rank(Site s) {
        return s.level().ordinal();
    }

    /** 新找到的、升级了的，说一声。 */
    private void news(long now) {
        for (String id : List.copyOf(finder.hot)) {
            Site s = book.get(id);
            // 过了一分钟还没说的，就是不值得说
            if (s == null || now - s.seen > 60_000) {
                finder.hot.remove(id);
                continue;
            }
            int r = rank(s);
            if (show.ripe(s.id, r, s.score(), now)) tell(s, r);
            Ringer.Ring q = Ringer.of(s, set.get().rules.ring);
            if (loaded && ring.ripe(s.id, q == null ? 0 : q.level(), s.score(), now)) claim(s, q, now);
        }
    }

    /** 屏幕上弹一张小卡片，聊天栏里写一句。 */
    private void tell(Site s, int r) {
        if (r >= 2) bases++;
        else hints++;
        trip.found(r >= 2);
        // 刚找到就穿门走了的话，离多远就没有意义了
        String where = s.dim.equals(Scout.dim()) ? Where.from(mc.player.getX(), mc.player.getZ(), s.x(), s.z()) : "在" + Gate.title(s.dim);
        if (set.get().toast) toast = new Toast(s, where, System.currentTimeMillis());
        String what = String.join("、", s.best().stream().limit(4).map(e -> e.getKey().label + " " + e.getValue()).toList());
        say(s.level().found() + "，" + s.score() + " 分：" + what + "。在 " + s.x() + ", " + s.z() + "（" + where + "）", r >= 2 ? 0xFFB454 : 0xD5DBE3);
        if (set.get().sound) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), r >= 2 ? 1.6f : 1.1f, 0.7f));
    }

    /** 两个窗口都看到了的话，只让一个往手机上发。 */
    private void claim(Site s, Ringer.Ring q, long now) {
        if (!haul.phone().on()) return;
        boolean here = s.dim.equals(Scout.dim());
        String body = Ringer.body(s, here ? mc.player.getX() : Double.NaN, mc.player.getZ(), tb()), dim = s.dim, title = q.title();
        int x = s.x(), z = s.z(), level = q.level();
        Journal j = journal;
        Work.run(() -> {
            try {
                if (j.claim(dim, x, z, level, now)) later.add(() -> phone(title, body));
            } catch (IOException e) {
                later.add(() -> phone(title, body)); // 文件用不了的话，宁可多响一次
            }
            return null;
        });
    }

    private void phone(String title, String text) {
        Diary.add("手机", title + "　" + text);
        haul.phone().send(mc.getUser().getName() + "　" + title, text, haul.buttons());
    }

    /** 你上一次碰键盘鼠标是什么时候。 */
    public long touchedAt() {
        return touched;
    }

    // ------------------------------------------------------------------ 本子和文件

    /** 变过的写进文件，另一个窗口写的收进来。 */
    private void sync(boolean now) {
        if (!loaded) {
            if (!loading && age % 200 == 0) open(false);
            return;
        }
        if (syncing && !now) return;
        List<Book.Event> mine = book.drain();
        if (mine.isEmpty() && !journal.news()) return;
        syncing = true;
        flying = mine;
        Journal j = journal;
        Work.run(() -> {
            try {
                var fresh = j.sync(mine);
                flying = List.of();
                later.add(() -> {
                    if (journal != j) return;
                    syncing = false;
                    if (fresh != null) book.become(fresh);
                });
            } catch (IOException | RuntimeException e) {
                later.add(() -> {
                    if (journal != j) return;
                    syncing = false;
                    book.again(mine);
                    if (System.currentTimeMillis() - lastCrash < 60_000) return;
                    lastCrash = System.currentTimeMillis();
                    warn("本子没存上：" + e.getMessage() + "，等会再试");
                });
            }
            return null;
        });
    }

    /** 关游戏的时候把没写完的写完。 */
    void flush() {
        Diary.flush();
        if (!loaded) return;
        // 后台那几行可能刚写了一半游戏就关了，再写一遍不要紧，读的时候会合起来
        List<Book.Event> mine = new ArrayList<>(flying);
        mine.addAll(book.drain());
        if (mine.isEmpty()) return;
        try {
            journal.sync(mine);
        } catch (IOException e) {
            MeteorClient.LOG.warn("大豆狩猎：关游戏时本子没存上", e);
        }
    }

    // ------------------------------------------------------------------ 地图

    private static final int CHART = 400;

    /** 地图上该有哪些标记：可疑以上的地方，还有下界门的另一边。 */
    private Map<String, Marks.Mark> chart() {
        Map<String, Marks.Mark> m = new HashMap<>();
        for (Site s : book.all()) {
            if (!s.map || m.size() >= CHART) continue;
            if (s.level() != Site.Level.SCRAP) {
                String color = s.state == Site.State.EMPTY ? "GRAY" : s.level() == Site.Level.BIG ? "RED" : s.level() == Site.Level.BASE ? "GOLD" : "YELLOW";
                m.put(s.id, new Marks.Mark(s.dim, s.x(), s.y(), s.z(), s.title() + "　" + s.score() + " 分", s.level() == Site.Level.HINT ? "疑" : "基", color));
            }
            if (s.count(Thing.GATE) == 0) continue;
            for (Clue c : s.clues.values()) {
                if (!c.has.containsKey(Thing.GATE)) continue;
                String o = Gate.other(s.dim);
                // 另一边的门已经亲眼见过了，就不用再标算出来的那个
                if (o.isEmpty() || Gate.match(book, s.dim, c.x, c.z) != null) continue;
                m.put(s.id + c.key, new Marks.Mark(o, Gate.across(s.dim, c.x), 64, Gate.across(s.dim, c.z), "门的另一边（" + s.title() + "）", "门", "PURPLE"));
            }
        }
        return m;
    }

    // ------------------------------------------------------------------ 事件

    @EventHandler
    private void onChunk(ChunkDataEvent event) {
        safe(() -> scout.arrived(event.chunk()));
    }

    @EventHandler
    private void onJoin(GameJoinedEvent event) {
        safe(() -> {
            shelf();
            herd.clear();
            lookout.reset();
            show.clear();
            ring.clear();
            left = 0;
        });
    }

    @EventHandler
    private void onLeave(GameLeftEvent event) {
        safe(() -> {
            scout.stop();
            marks.forget();
            rescue.away("离开服务器了");
            Navigator.release();
            medic.clear();
            toast = null;
            boxes = List.of();
            beams = List.of();
            tags = List.of();
            if (wasIn) left = 20; // 等一秒，看是不是掉线
            wasIn = false;
        });
    }

    /** 掉线画面上写的原因。 */
    private static String why(DisconnectedScreen s) {
        return s.getNarrationMessage().getString().strip().replaceAll("\\s*\\n\\s*", " ");
    }

    /** 你自己点的退出不会出现掉线画面。 */
    private void dropped() {
        if (!(mc.gui.screen() instanceof DisconnectedScreen s) || !set.get().lost || haul.session().running() || haul.session().returning() || haul.session().parting() != null) return;
        String why = why(s);
        long now = System.currentTimeMillis();
        boolean self = own(why);
        Wounds.Hurt h = wounds.recent(30_000, now);
        phone(self ? "血少，自己下线了" : "掉线了", plain(why) + (h == null ? "" : "。掉线前：" + h.say())
            + (self && Rusher.mute() || ready().stream().anyMatch(i -> !i.ok() && i.what() == Ready.What.REJOIN) ? "。没人会替你连回来，要你自己进。" : ""));
        out = now;
        nags = 0;
    }

    /** 掉线以后一直没连回来，再喊一次。你已经在电脑前了就不喊。 */
    private void nag(long now) {
        if (mc.player != null && mc.level != null) {
            if (nags > 0) phone("又连回来了", "在外面待了 " + Trip.time(now - out) + "。");
            out = 0;
        } else if (touched > out) out = 0;
        else if (now - out >= (nags == 0 ? 120_000 : 900_000) && nags < 2) {
            nags++;
            phone("掉线 " + Trip.time(now - out) + "了，还没连回来", "没人替你连的话，要你自己进一次。");
        }
    }

    /** 是不是自己电脑上的功能因为血少主动断开的。 */
    private static boolean own(String why) {
        return why.contains("AutoDisconnect") || why.contains("Auto Disconnect") || why.contains("AutoLog") || why.contains("自动断开") || why.contains("生命值低于") || why.contains("生命值将低于");
    }

    /** 掉线的原因，发到手机上的。RusherHack 写的是英文，换成中文。 */
    private static String plain(String why) {
        Matcher m = Pattern.compile("AutoDisconnect .*only have ([0-9.]+) health").matcher(why);
        if (m.find()) return "血剩 " + m.group(1) + " 的时候，RusherHack 的 AutoDisconnect 把你断开了";
        return why.length() > 120 ? why.substring(0, 120) + "…" : why;
    }

    /** 掉线的原因，短一点。 */
    private static String brief(String why) {
        if (own(why)) return "血少，自己下线了";
        return why.length() > 40 ? why.substring(0, 40) + "…" : why;
    }

    // ------------------------------------------------------------------ 说话

    private void say(String text, int rgb) {
        Diary.add("狩猎", text);
        chat(text, rgb);
    }

    /** 飞行这边要说的话。bad 是要你留意的。 */
    void note(String text, boolean bad) {
        say(text, bad ? 0xFFC857 : 0x8FD3FF);
    }

    /** 发到手机。 */
    void ring(String title, String text) {
        phone(title, text);
    }

    private static void chat(String text, int rgb) {
        ChatUtils.sendMsg("大豆狩猎", Component.literal(dadou.banyun.core.Veil.mask(text)).withStyle(s -> s.withColor(rgb)));
    }

    public void info(String text) {
        say(text, 0xD5DBE3);
    }

    public void warn(String text) {
        say(text, 0xFFC857);
    }

    private void alarm(String text) {
        say(text, 0xFF7A7A);
        if (set.get().sound) mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.8f, 1));
    }

    // ------------------------------------------------------------------ 画

    private Bar.Info bar;
    private Toast toast;

    private record Box(double x1, double y1, double z1, double x2, double y2, double z2, Color line, Color side) {
    }

    private record Beam(double x, double y, double z, Color color) {
    }

    private List<Box> boxes = List.of();
    private List<Beam> beams = List.of();
    private List<Tags.Tag> tags = List.of();

    private static final Color STORE = new Color(255, 180, 84), LIVE = new Color(154, 219, 123), GATES = new Color(190, 120, 255), TRACE = new Color(90, 215, 255), OTHER = new Color(230, 225, 200);

    private static Color color(Thing t) {
        return t.compareTo(Thing.CRAFTER) <= 0 ? STORE : t.compareTo(Thing.VILLAGER) >= 0 && t.compareTo(Thing.PUMPKIN) <= 0 ? LIVE : t == Thing.GATE ? GATES : t.compareTo(Thing.HALF) >= 0 ? TRACE : OTHER;
    }

    private void refresh(long now) {
        HuntSet.Data d = set.get();
        if (d.hud && rescue.working()) bar = new Bar.Info(Look.HUNT, Look.WARN, rescue.failing(), "飞行自救", rescue.step().label, List.of());
        else bar = !d.hud ? null : new Bar.Info(Look.HUNT, scout.left() > 40 ? Look.WARN : Look.GOOD, false, "狩猎中", "看过 " + scout.total() + " 区块" + (bases + hints > 0 ? "　找到 " + (bases + hints) + " 处" : ""), List.of());
        if (toast != null && toast.over(now)) toast = null;
        List<Box> l = new ArrayList<>();
        List<Beam> b = new ArrayList<>();
        if (d.boxes) {
            String dim = Scout.dim();
            double px = mc.player.getX(), pz = mc.player.getZ();
            for (Raw.Spot s : finder.spots(dim, (int) px >> 4, (int) pz >> 4, 8)) {
                if (l.size() >= 400) break;
                Color c = color(s.what());
                l.add(new Box(s.x() + 0.03, s.y() + 0.03, s.z() + 0.03, s.x() + 0.97, s.y() + 0.97, s.z() + 0.97, c, new Color(c.r, c.g, c.b, 40)));
            }
            for (Finder.Outline o : finder.outlines(dim)) {
                if (Math.abs(o.x1() - px) > 160 || Math.abs(o.z1() - pz) > 160) continue;
                Color c = o.lit() ? GATES : TRACE;
                l.add(new Box(o.x1(), o.y1(), o.z1(), o.x2(), o.y2(), o.z2(), c, new Color(c.r, c.g, c.b, 60)));
            }
            for (Site s : book.near(dim, px, pz, 700)) {
                if (s.level() == Site.Level.SCRAP || s.state == Site.State.EMPTY) continue;
                b.add(new Beam(s.x() + 0.5, s.y(), s.z() + 0.5, s.level() == Site.Level.HINT ? new Color(245, 195, 91, 150) : new Color(255, 130, 90, 210)));
            }
        }
        boxes = l;
        beams = b;
        tags = d.labels ? tags() : List.of();
    }

    /** 写在画面上的字：近处的牌子和门，还有眼前那些不一般的动物。近的排前面。 */
    private List<Tags.Tag> tags() {
        String dim = Scout.dim();
        Vec3 me = mc.player.getEyePosition();
        Map<Tags.Tag, Double> far = new IdentityHashMap<>();
        List<Tags.Tag> l = new ArrayList<>();
        for (Site s : book.near(dim, me.x, me.z, 96)) for (Clue c : s.clues.values()) {
            boolean sign = c.key.startsWith("s");
            if (!sign && !c.key.startsWith("p")) continue;
            double x = c.x + 0.5, y = c.y + (sign ? 1.2 : 3), z = c.z + 0.5, d = me.distanceTo(new Vec3(x, y, z));
            if (d < 2 || d > (sign ? 64 : 96)) continue;
            String text, sub;
            int color;
            if (sign) {
                int a = c.text.indexOf('「'), b = c.text.lastIndexOf('」');
                // 空牌子不用说；以前见过、现在已经被人拆了的也不画
                if (a != 0 || b < 1 || !(mc.level.getBlockEntity(new BlockPos(c.x, c.y, c.z)) instanceof SignBlockEntity)) continue;
                text = c.text.substring(1, b);
                sub = c.text.substring(b + 1).replaceAll("^，", "");
                color = c.has.containsKey(Thing.OLD_SIGN) ? Look.LEVEL[2] : Look.HUNT.soft;
            } else {
                boolean lit = c.has.containsKey(Thing.GATE);
                if (lit && !mc.level.getBlockState(new BlockPos(c.x, c.y + 1, c.z)).is(Blocks.NETHER_PORTAL)) continue;
                text = lit ? "下界门" : c.has.containsKey(Thing.GHOST) ? "拆掉的下界门" : "拆剩的门框";
                sub = "另一边 " + Gate.across(dim, c.x) + ", " + Gate.across(dim, c.z);
                color = lit ? 0xFFCF9BFF : 0xFF7FE0FF;
            }
            Tags.Tag t = new Tags.Tag(x, y, z, null, text, sub, color, sign);
            far.put(t, d);
            l.add(t);
        }
        herd.odd().forEach((m, text) -> {
            double d = m.distanceTo(mc.player);
            if (d > 64 || m.isRemoved()) return;
            Tags.Tag t = new Tags.Tag(0, 0, 0, m, text, "", 0xFFB4E08F, false);
            far.put(t, d);
            l.add(t);
        });
        l.sort(Comparator.comparingDouble(far::get));
        return l.size() > 60 ? List.copyOf(l.subList(0, 60)) : l;
    }

    /** 这时候世界刚画完，手、准星、别的模块画的框都还没画上去，正好拍照。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onRender3D(Render3DEvent event) {
        if (shot.busy()) safe(shot::frame);
        if (mc.player == null) return;
        for (Box q : boxes) event.renderer.box(q.x1, q.y1, q.z1, q.x2, q.y2, q.z2, q.side, q.line, ShapeMode.Both, 0);
        for (Beam q : beams) event.renderer.line(q.x, Math.min(q.y, mc.level.getMinY()), q.z, q.x, 400, q.z, q.color);
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (mc.gui.screen() instanceof Panel || mc.gui.screen() instanceof Ask) return;
        safe(() -> {
            Tags.draw(event.graphics, tags, event.tickDelta);
            int low = haul.hudBottom();
            if (bar != null) low = Bar.draw(event.graphics, bar, haul.hudPlace(), low);
            Bar.Info more = stages.bar();
            if (more != null && set.get().hud) Bar.draw(event.graphics, more, haul.hudPlace(), low);
            Toast t = toast;
            if (t != null) t.draw(event.graphics, System.currentTimeMillis());
        });
    }
}
