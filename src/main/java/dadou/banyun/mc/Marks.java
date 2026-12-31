package dadou.banyun.mc;

import dadou.banyun.hunt.Gate;
import meteordevelopment.meteorclient.MeteorClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * 把本子里的地方标到 Xaero 的小地图和大地图上。
 *
 * 用的是 Xaero 专门留给别的模组的那条路：标记只在内存里，不会写进你自己的路标文件，关掉就没了。
 * 没装 Xaero，或者以后它改了，这里就安静地不做事，不影响别的功能。
 */
public final class Marks {
    /**
     * 一个标记。
     *
     * @param color 颜色的名字，和 Xaero 里的一样
     */
    public record Mark(String dim, int x, int y, int z, String name, String symbol, String color) {
    }

    public static final boolean XAERO = FabricLoader.getInstance().isModLoaded("xaerominimap") || FabricLoader.getInstance().isModLoaded("xaerobetterpvp");
    private static final Identifier MINE = Identifier.fromNamespaceAndPath("dadou-banyun", "hunt");

    /** 现在地图上有的。 */
    private final Map<String, Mark> now = new HashMap<>();
    private Object root, map;
    private Method refresh;
    private boolean broken, noMap;
    private Api api;

    /** Xaero 里要用到的几个方法，用反射找，这样编译时不用带着它。 */
    private static final class Api {
        final Object module;
        final Method session, worlds, helper, folder, rootNow, path, resolve, sub, manager, origin, add, remove;
        final Constructor<?> waypoint;
        final Class<?> color;
        final Object normal;

        Api() throws ReflectiveOperationException {
            String h = "xaero.hud.minimap.";
            Class<?> hud = Class.forName(h + "BuiltInHudModules"), ses = Class.forName(h + "module.MinimapSession"), box = Class.forName(h + "world.container.MinimapWorldContainer"),
                man = Class.forName(h + "waypoint.thirdparty.ThirdPartyWaypointManager"), set = Class.forName(h + "waypoint.thirdparty.ThirdPartyWaypoints"),
                way = Class.forName("xaero.common.minimap.waypoints.Waypoint"), use = Class.forName(h + "waypoint.WaypointPurpose"), pat = Class.forName("xaero.hud.path.XaeroPath");
            color = Class.forName(h + "waypoint.WaypointColor");
            module = hud.getField("MINIMAP").get(null);
            session = module.getClass().getMethod("getCurrentSession");
            worlds = ses.getMethod("getWorldManager");
            helper = ses.getMethod("getDimensionHelper");
            folder = helper.getReturnType().getMethod("getDimensionDirectoryName", ResourceKey.class);
            rootNow = worlds.getReturnType().getMethod("getAutoRootContainer");
            path = box.getMethod("getPath");
            resolve = pat.getMethod("resolve", String.class);
            sub = box.getMethod("addSubContainer", pat);
            manager = box.getMethod("getThirdPartyWaypointManager");
            origin = man.getMethod("get", Identifier.class);
            add = set.getMethod("add", String.class, way);
            remove = set.getMethod("remove", String.class);
            waypoint = way.getConstructor(int.class, int.class, int.class, String.class, String.class, color, use);
            normal = use.getField("NORMAL").get(null);
        }
    }

    /** 能不能用。 */
    public boolean ok() {
        return XAERO && !broken;
    }

    /** 让地图上正好有这些标记，多的去掉，变了的换掉。在游戏线程里叫。 */
    public void show(Map<String, Mark> want) {
        if (!ok() || want.isEmpty() && now.isEmpty()) return;
        try {
            if (api == null) api = new Api();
            Object s = api.session.invoke(api.module);
            Object r = s == null ? null : api.rootNow.invoke(api.worlds.invoke(s));
            if (r == null) return;
            if (r != root) { // 换了服务器，那边是空的
                root = r;
                now.clear();
            }
            boolean changed = false;
            for (var i = now.entrySet().iterator(); i.hasNext(); ) {
                var e = i.next();
                Mark m = want.get(e.getKey());
                if (e.getValue().equals(m)) continue;
                api.remove.invoke(set(s, r, e.getValue().dim), e.getKey());
                i.remove();
                changed = true;
            }
            for (var e : want.entrySet()) {
                if (now.containsKey(e.getKey())) continue;
                Mark m = e.getValue();
                api.add.invoke(set(s, r, m.dim), e.getKey(), api.waypoint.newInstance(m.x, m.y, m.z, m.name, m.symbol, color(m.color), api.normal));
                now.put(e.getKey(), m);
                changed = true;
            }
            if (changed) redraw();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            MeteorClient.LOG.warn("大豆狩猎：标不到 Xaero 地图上，可能是它换了版本", e);
        }
    }

    /**
     * 大地图正开着的话，它手里的那份路标是打开时抄的，要请它重抄一遍，新标记才会马上出现。
     * 用的是它自己公开的「请刷新路标」。没装大地图、它改了名字，就算了：关掉再打开地图也一样能看到。
     */
    private void redraw() {
        if (noMap) return;
        try {
            if (refresh == null) {
                Object support = Class.forName("xaero.map.mods.SupportMods").getField("xaeroMinimap").get(null);
                if (support == null) return; // 大地图还没准备好，下次再试
                refresh = support.getClass().getMethod("requestWaypointsRefresh");
                map = support;
            }
            refresh.invoke(map);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            noMap = true;
        }
    }

    /** 退出服务器以后，地图那边会自己清掉。 */
    public void forget() {
        now.clear();
        root = null;
    }

    private Object color(String name) throws ReflectiveOperationException {
        return api.color.getField(name).get(null);
    }

    private Object set(Object session, Object r, String dim) throws ReflectiveOperationException {
        ResourceKey<Level> k = switch (dim) {
            case Gate.NETHER -> Level.NETHER;
            case Gate.END -> Level.END;
            case Gate.WORLD -> Level.OVERWORLD;
            default -> ResourceKey.create(Registries.DIMENSION, Identifier.withDefaultNamespace(dim));
        };
        String dir = (String) api.folder.invoke(api.helper.invoke(session), k);
        Object box = api.sub.invoke(r, api.resolve.invoke(api.path.invoke(r), dir));
        return api.origin.invoke(api.manager.invoke(box), MINE);
    }
}
