package dadou.banyun;

import com.mojang.blaze3d.platform.InputConstants;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.ResourcePacksReloadedEvent;
import meteordevelopment.meteorclient.events.meteor.KeyInputEvent;
import meteordevelopment.meteorclient.events.meteor.MouseClickEvent;
import meteordevelopment.meteorclient.events.meteor.MouseScrollEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.input.KeyAction;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.world.item.Items;

/** 插件入口：注册分类、两个模块（狩猎、物资搬运）和指令。 */
public final class BanyunAddon extends MeteorAddon {
    private static final Category CATEGORY = new Category("DaDou 大豆", () -> Items.SPYGLASS.getDefaultInstance());

    private BanyunModule module;
    private HuntModule hunt;
    private int age;

    @Override
    public void onInitialize() {
        module = new BanyunModule(CATEGORY);
        hunt = new HuntModule(CATEGORY, module);
        module.hunt(hunt);
        Modules.get().add(hunt);
        Modules.get().add(module);
        Commands.add(new BanyunCommand(module));
        Commands.add(new HuntCommand(hunt, module));
        // 关游戏时把本子里没写完的写完
        Runtime.getRuntime().addShutdownHook(new Thread(hunt::flush, "dadou-hunt-save"));
        MeteorClient.EVENT_BUS.subscribe(this);
    }

    /** 模块没打开时收不到事件，所以准备汉字、看有没有卡住、关旁白、翻本子这几件事放在这里。 */
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        Pace.beat();
        module.safe(module::warm);
        if (++age % 20 == 1) module.safe(module::quiet);
        hunt.idle();
        // 只开着狩猎的号，手机遥控也要有人管
        module.safe(module::away);
    }

    /** 你碰了键盘或者鼠标：人在电脑前。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onKey(KeyInputEvent event) {
        touched();
    }

    /** 在地图上加点的那一下右键，松开的时候也要拦住，不然地图会弹出它自己的菜单。 */
    private boolean swallowed;

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onClick(MouseClickEvent event) {
        touched();
        // Xaero 的大地图上按住 Alt 点右键：把那个位置加进阶段飞行的路线
        // 26.3 的鼠标键是 1 左、2 中、3 右，不是老版本的 0、1、2，所以用它自己的常数
        if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT) return;
        if (event.action == KeyAction.Release) {
            if (swallowed) event.cancel();
            swallowed = false;
            return;
        }
        // 两边都问：鼠标这一下带的修饰键，和键盘现在真的按着没有。有的系统上前一个不准
        if (event.action != KeyAction.Press || !(event.input.hasAltDown() || MeteorClient.mc.hasAltDown())) return;
        boolean shift = event.input.hasShiftDown() || MeteorClient.mc.hasShiftDown();
        boolean[] took = {false};
        module.safe(() -> took[0] = hunt.stages().picked(shift));
        if (!took[0]) return;
        swallowed = true;
        event.cancel();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onScroll(MouseScrollEvent event) {
        touched();
    }

    private void touched() {
        module.touched();
        hunt.touched();
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onFrame(Render2DEvent event) {
        module.safe(() -> module.frame(event.graphics));
        hunt.frame(event.graphics);
    }

    /**
     * 每次进服务器，字形也要重新准备。装了 ViaFabricPlus 时，只要服务器版本和游戏版本不一样，
     * 它每次连接、断开都会把游戏做好的字形全部清掉，之前准备的就白做了；不重新来的话，下次开面板又会卡一下。
     */
    @EventHandler
    private void onJoin(GameJoinedEvent event) {
        module.cold();
    }

    /** 换资源包、换语言以后，做好的字形都作废了，重新准备。 */
    @EventHandler
    private void onReload(ResourcePacksReloadedEvent event) {
        module.cold();
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }

    @Override
    public String getPackage() {
        return "dadou.banyun";
    }
}
