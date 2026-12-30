package dadou.pushui;

import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.commands.Commands;
import meteordevelopment.meteorclient.systems.modules.Modules;

/** 插件入口。 */
public final class PushuiAddon extends MeteorAddon {
    @Override
    public void onInitialize() {
        PushuiModule module = new PushuiModule();
        Modules.get().add(module);
        Commands.add(new PushuiCommand(module));
    }

    @Override
    public String getPackage() {
        return "dadou.pushui";
    }
}
