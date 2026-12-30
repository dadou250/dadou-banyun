package dadou.pushui;

import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Modules;

/** 插件入口。 */
public final class PushuiAddon extends MeteorAddon {
    @Override
    public void onInitialize() {
        Modules.get().add(new PushuiModule());
    }

    @Override
    public String getPackage() {
        return "dadou.pushui";
    }
}
