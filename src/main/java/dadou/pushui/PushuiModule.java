package dadou.pushui;

import dadou.pushui.core.Worker;
import dadou.pushui.mc.McGame;
import meteordevelopment.meteorclient.events.entity.player.ClipAtLedgeEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.item.Items;

import java.util.ArrayList;
import java.util.List;

/** 大豆的铺水助手：站到方环外侧那一排上打开，沿着路走一圈，把内侧那一排铺上水。 */
public final class PushuiModule extends Module {
    /** 开着会把人带偏，或者会动水和方块的功能。 */
    private static final String[] TROUBLE = {
        "speed", "flight", "freecam", "auto-walk", "auto-jump", "scaffold", "anti-afk", "blink", "timer", "nuker",
        "liquid-filler", "bucket-fill", "liquid-interact", "auto-clicker", "rotation", "spider", "jesus", "liquid-walk", "anchor",
        "slippy", "parkour", "no-interact", "auto-replenish", "air-jump", "click-tp", "auto-eat", "auto-gap", "navigator", "excavator", "auto-swim",
    };

    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Integer> limit = sg.add(new IntSetting.Builder()
        .name("limit-先铺几格")
        .description("铺够这么多格就停下，0 是一直铺完。第一次用可以先填 20 看看。")
        .defaultValue(0)
        .min(0)
        .sliderMax(100)
        .build()
    );

    private final Setting<Integer> gap = sg.add(new IntSetting.Builder()
        .name("gap-倒水间隔")
        .description("两次倒水至少隔几刻。服务器经常不认的话调大一点。")
        .defaultValue(3)
        .range(1, 20)
        .sliderRange(1, 10)
        .build()
    );

    private final Setting<Integer> click = sg.add(new IntSetting.Builder()
        .name("click-换桶间隔")
        .description("在背包和快捷栏之间换水桶，两下至少隔几刻。")
        .defaultValue(2)
        .range(1, 20)
        .sliderRange(1, 10)
        .build()
    );

    private final Setting<Boolean> day = sg.add(new BoolSetting.Builder()
        .name("day-only-天黑下线")
        .description("天黑或者打雷会刷怪，自动下线。天亮再上来接着铺。")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> quit = sg.add(new IntSetting.Builder()
        .name("quit-health-低血下线")
        .description("血（不算金心）低到这么多就下线。")
        .defaultValue(10)
        .range(0, 19)
        .sliderRange(0, 19)
        .build()
    );

    private final Setting<Boolean> shield = sg.add(new BoolSetting.Builder()
        .name("keep-shield-保持金心")
        .description("金心没了就吃一个金苹果。")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> guard = sg.add(new IntSetting.Builder()
        .name("guard-怪物距离")
        .description("怪离这么近就停手，拿剑开光环等它死。")
        .defaultValue(7)
        .range(3, 16)
        .sliderRange(3, 16)
        .build()
    );

    private McGame game;
    private Worker worker;
    private int count;
    /** 指令给的格数，只管这一次。 */
    int once = -1;

    public PushuiModule() {
        super(Categories.World, "pushui-铺水", "站到黑曜石方环外侧那一排上打开，沿着路走一圈，把内侧铺上水。", "铺水", "水墙", "pushui", "water wall");
    }

    private Worker.Cfg cfg() {
        Worker.Cfg c = new Worker.Cfg();
        c.limit = once >= 0 ? once : limit.get();
        c.gap = gap.get();
        c.click = click.get();
        c.dayOnly = day.get();
        c.quitBelow = quit.get();
        c.keepShield = shield.get();
        c.guard = guard.get();
        return c;
    }

    @Override
    public void onActivate() {
        worker = null;
        // 上次没关就下线了，这次一进来会自己打开，不能让它自己跑
        if (mc.player.age < 40) {
            info("%s", "刚进服，要铺的话等两秒再开。");
            toggle();
            return;
        }
        List<String> on = new ArrayList<>();
        for (String n : TROUBLE) {
            Module m = Modules.get().get(n);
            if (m != null && m.isActive()) on.add(m.title);
        }
        if (!on.isEmpty()) {
            error("%s", "先关掉这几个功能再开：" + String.join("、", on));
            toggle();
            return;
        }
        game = new McGame(this);
        if (day.get() && game.dark()) {
            int left = game.left();
            error("%s", (left < 0 ? "现在是晚上，还要 " + (-left / 1200 + 1) + " 分钟左右才天亮" : "正在打雷，会刷怪") + "，等一下再开。一定要现在铺，就把「天黑下线」关掉。");
            game = null;
            toggle();
            return;
        }
        worker = new Worker(game, cfg());
        String no = worker.start();
        if (no != null) {
            worker = null;
            error("%s", no);
            toggle();
            return;
        }
        count = 60;
        if (!mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) warning("%s", "副手没有图腾，有的话先放上，更保险。");
        info("%s", "3 秒后开始，方向不对就再按一次关掉。离天黑还有 " + Math.max(0, game.left() / 1200) + " 分钟，一圈大概要 10 分钟。");
    }

    @Override
    public void onDeactivate() {
        once = -1;
        if (game != null) game.release();
        if (worker != null && worker.finished() == null) {
            worker.stop();
            info("%s", "停了，" + worker.status() + "。已铺 " + worker.done() + " 格。");
        }
        worker = null;
        game = null;
    }

    /** 不动手，只看看认得对不对。 */
    void scan() {
        if (isActive()) {
            info("%s", worker == null ? "还没开始" : worker.status());
            return;
        }
        String no = new Worker(new McGame(this), cfg()).start();
        if (no != null) error("%s", no);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onTick(TickEvent.Pre event) {
        if (worker == null || !Utils.canUpdate()) return;
        if (mc.player.isDead()) {
            error("%s", "人没了，停下。");
            toggle();
            return;
        }
        game.next();
        if (count > 0) {
            count--;
            return;
        }
        try {
            worker.tick();
        } catch (RuntimeException e) {
            game.log("出错了：" + e);
            e.printStackTrace();
            error("%s", "插件出错，停下了：" + e);
            toggle();
            return;
        }
        String end = worker == null ? null : worker.finished();
        if (end == null) return;
        if (game != null) game.log(end);
        info("%s", end);
        if (isActive()) toggle();
    }

    /** 站在边上不会滑出去，和一直蹲着一样，但是走得快。 */
    @EventHandler
    private void onLedge(ClipAtLedgeEvent event) {
        if (worker != null && worker.clip()) event.setClip(true);
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        McGame g = game;
        if (g != null) g.sent(event.packet);
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        McGame g = game;
        if (g != null) g.received(event.packet);
    }

    @EventHandler
    private void onLeft(GameLeftEvent event) {
        worker = null;
        game = null;
    }

    @Override
    public String getInfoString() {
        return worker == null ? null : worker.status();
    }
}
