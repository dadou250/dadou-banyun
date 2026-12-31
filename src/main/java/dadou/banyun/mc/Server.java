package dadou.banyun.mc;

import dadou.banyun.hunt.Place;
import meteordevelopment.meteorclient.MeteorClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.util.Locale;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 认一认现在连的是哪个服务器、是什么版本。 */
public final class Server {
    /** 1.21.4 的协议号。 */
    private static final int TB = 769;

    /** 测试的时候假装在别的服务器上。 */
    public static Place force;

    private Server() {
    }

    public static Place place() {
        if (force != null) return force;
        // 2b2t 是 1.21.4。客户端自己是 26.3，看不出来，只能认地址
        if (tb()) return Place.TB;
        if (mc.hasSingleplayerServer()) return new Place(false, true);
        int v = via();
        return new Place(false, v <= 0 || v > TB);
    }

    /** 这个服务器的本子：文件叫什么、给人看叫什么。 */
    public static String[] book() {
        if (place().tb()) return new String[]{"book", "2b2t"};
        IntegratedServer own = mc.getSingleplayerServer();
        if (own != null) {
            // 不去问存档放在哪个文件夹：那个方法不能两个线程一起用，正好碰上服务器线程在存盘就会崩
            String name = own.getWorldData().getLevelName();
            return new String[]{"book-single-" + safe(name) + "-" + Long.toHexString(own.getWorldGenSettings().options().seed() & 0xFFFFFFL), "单机存档「" + name + "」"};
        }
        ServerData s = mc.getCurrentServer();
        String ip = s == null || s.ip == null || s.ip.isBlank() ? "别的服务器" : s.ip.toLowerCase().strip();
        return new String[]{"book-" + safe(ip), ip};
    }

    /** 在 2b2t 门口排队。排队的时候人是动不了的，Tab 列表最上面写着排到第几个。 */
    public static boolean queueing() {
        if (mc.player == null || !place().tb()) return false;
        if (mc.player.isSpectator()) return true;
        String s = header().toLowerCase(Locale.ROOT);
        return s.contains("2b2t is full") || s.contains("in queue") || s.contains("pending");
    }

    private static Field header;

    /** Tab 列表最上面那几行字。游戏没有给人读的方法，只能直接去看。 */
    private static String header() {
        try {
            if (header == null) {
                header = PlayerTabOverlay.class.getDeclaredField("header");
                header.setAccessible(true);
            }
            Component c = (Component) header.get(mc.gui.hud.getTabList());
            return c == null ? "" : c.getString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    /** 能当文件名的字。中文这些不一定每台电脑都认，换掉以后在后面加几个字符，免得两个不一样的名字变成一样。 */
    private static String safe(String s) {
        String t = s.replaceAll("[^A-Za-z0-9._-]", "_");
        if (t.length() > 60) t = t.substring(0, 60);
        return t.equals(s) ? t : t + "-" + Integer.toHexString(s.hashCode());
    }

    /** 地址是 2b2t.org；从自己的代理绕过去的，看服务器报的名字。 */
    private static boolean tb() {
        ServerData s = mc.getCurrentServer();
        String ip = s == null || s.ip == null ? "" : s.ip.toLowerCase();
        if (ip.contains("2b2t.org")) return true;
        String brand = mc.getConnection() == null ? null : mc.getConnection().serverBrand();
        return brand != null && brand.toLowerCase().contains("2b2t") && !ip.contains("2b2t.");
    }

    /** 装了 ViaFabricPlus 的话，问它正在用哪个版本连。没装、问不到返回 0。 */
    private static int via() {
        if (!FabricLoader.getInstance().isModLoaded("viafabricplus")) return 0;
        try {
            Object api = Class.forName("com.viaversion.viafabricplus.ViaFabricPlus").getMethod("api").invoke(null);
            Object v = Class.forName("com.viaversion.viafabricplus.api.ViaFabricPlusAPI").getMethod("targetVersion").invoke(api);
            return (int) v.getClass().getMethod("getVersion").invoke(v);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            MeteorClient.LOG.info("大豆狩猎：问不到 ViaFabricPlus 用的是哪个版本：{}", String.valueOf(e));
            return 0;
        }
    }
}
