package dadou.banyun.mc;

import net.minecraft.resources.ResourceKey;

import java.lang.reflect.Field;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Xaero 的大地图开着的时候，鼠标指着的是哪。
 *
 * 它没有公开源码，这里只是按名字去读它界面上现成的三个数（鼠标指着的 x、z 和是哪个世界），没有用它的代码，也不改它的界面。
 * 没装它，或者以后它改了名字，就当没有。
 */
public final class MapPick {
    /** 鼠标指着的地方。dim 是 overworld、the_nether 这样的名字。 */
    public record Spot(String dim, int x, int z) {
    }

    private static boolean looked;
    private static Class<?> gui;
    private static Field fx, fz, fdim;

    private MapPick() {
    }

    private static boolean ready() {
        if (looked) return gui != null;
        looked = true;
        try {
            Class<?> c = Class.forName("xaero.map.gui.GuiMap");
            fx = c.getDeclaredField("mouseBlockPosX");
            fz = c.getDeclaredField("mouseBlockPosZ");
            fdim = c.getDeclaredField("mouseBlockDim");
            fx.setAccessible(true);
            fz.setAccessible(true);
            fdim.setAccessible(true);
            gui = c;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            gui = null;
        }
        return gui != null;
    }

    /** 能不能用：装了 Xaero 的大地图，而且认得它。 */
    public static boolean able() {
        return ready();
    }

    /** 现在开着的是不是它的大地图。 */
    public static boolean open() {
        return ready() && gui.isInstance(mc.gui.screen());
    }

    /** 鼠标指着的地方。大地图没开、读不到是 null。 */
    public static Spot at() {
        if (!open()) return null;
        try {
            Object s = mc.gui.screen();
            return fdim.get(s) instanceof ResourceKey<?> k ? new Spot(k.identifier().getPath(), fx.getInt(s), fz.getInt(s)) : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
