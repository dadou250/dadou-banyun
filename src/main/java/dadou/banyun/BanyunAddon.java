package dadou.banyun;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.ResourcePacksReloadedEvent;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.world.item.Items;

/** 插件入口：注册分类、模块和指令。 */
public final class BanyunAddon extends MeteorAddon {
    private static final Category CATEGORY = new Category("DaDou 大豆", () -> Items.ENDER_PEARL.getDefaultInstance());

    private BanyunModule module;
    private int age;

    @Override
    public void onInitialize() {
        module = new BanyunModule(CATEGORY);
        Modules.get().add(module);
        Commands.add(new BanyunCommand(module));
        MeteorClient.EVENT_BUS.subscribe(this);
    }

    /** 模块没打开时收不到事件，所以准备汉字、看有没有卡住、关旁白这三件事放在这里。 */
    @EventHandler
    private void onTick(TickEvent.Pre event) {
        Pace.beat();
        module.safe(module::warm);
        if (++age % 20 == 1) module.safe(module::quiet);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    private void onFrame(Render2DEvent event) {
        module.safe(() -> module.frame(event.graphics));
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
