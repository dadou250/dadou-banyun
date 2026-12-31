package dadou.banyun.mc;

import net.minecraft.client.multiplayer.PlayerInfo;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 从编号查玩家的名字：先看在线的，再用游戏自己的办法去 Mojang 问。问过的都记着，一次只问一个。 */
public final class Owners {
    private final Map<UUID, String> known = new ConcurrentHashMap<>();
    private final Map<UUID, Long> asked = new HashMap<>();
    private final ExecutorService line = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dadou-hunt-owners");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    /**
     * 还不知道就返回 null，过一会再来问。
     *
     * @param ask 允许去问 Mojang
     */
    public String name(UUID id, boolean ask) {
        String s = known.get(id);
        if (s != null) return s;
        PlayerInfo p = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(id);
        if (p != null) {
            known.put(id, p.getProfile().name());
            return p.getProfile().name();
        }
        long now = System.currentTimeMillis();
        // 问过一次没问到的，十分钟以后再问
        if (ask && now - asked.getOrDefault(id, 0L) > 600_000) {
            asked.put(id, now);
            line.execute(() -> {
                try {
                    mc.services().profileResolver().fetchById(id).ifPresent(g -> known.put(id, g.name()));
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException e) {
                    // 没网，或者问得太多，下次再说
                }
            });
        }
        return null;
    }
}
