package dadou.pushui;

import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;

public final class PushuiModule extends Module {
    public PushuiModule() {
        super(Categories.World, "pushui", "沿着黑曜石方环的内侧自动铺水。", "铺水", "水墙");
    }
}
