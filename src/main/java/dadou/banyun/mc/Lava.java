package dadou.banyun.mc;

import dadou.banyun.Diary;
import dadou.banyun.hunt.Launch;
import net.minecraft.world.effect.MobEffects;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * 飞的时候蹭到一条细细的岩浆，往旁边挪半步就出来了。
 *
 * navigator 一碰到岩浆就当自己掉进了岩浆湖，只会往上游；要是碰到的是从顶上流下来的那种，会贴着它一直烫到死。
 * 三格以内没有干的地方，说明真的是湖，那就不管，它自己会游出来。
 */
public final class Lava {
    private static final int FAR = 3;
    /** 在里面待够这么多刻才动手：飞快地穿过去的不用管。 */
    private static final int AFTER = 3;
    /** 最多挪这么久。 */
    private static final int LIMIT = 70;

    private final Body body = new Body();
    private int in, busy, tx, tz;
    private float from;

    /** 每刻叫一次。返回是不是正在往外挪。 */
    public boolean tick(boolean flying, int x, int z) {
        boolean hot = mc.player.isInLava();
        if (busy == 0) {
            in = hot && flying && !mc.player.hasEffect(MobEffects.FIRE_RESISTANCE) && mc.player.isAlive() ? in + 1 : 0;
            if (in < AFTER || mc.player.getDeltaMovement().horizontalDistance() > 0.5) return false;
            if (next() == null) return false;
            busy = 1;
            tx = x;
            tz = z;
            from = mc.player.getHealth();
            Navigator.off();
        }
        double[] to = next();
        if (!hot || to == null || ++busy > LIMIT || !mc.player.isAlive()) {
            done(!hot);
            return false;
        }
        double dx = to[0] - mc.player.getX(), dz = to[1] - mc.player.getZ();
        mc.player.setYRot(Body.roundYaw(Math.toDegrees(Math.atan2(-dx, dz))));
        body.move(Math.hypot(dx, dz) > 0.03, false, false, false);
        return true;
    }

    private void done(boolean out) {
        body.release();
        Diary.add("自救", String.format(Locale.ROOT, "蹭到一条细细的岩浆，%s，用了 %.1f 秒，血 %.0f → %.0f", out ? "往旁边挪出来了" : "没挪出来", busy / 20.0, from, mc.player.getHealth()));
        busy = in = 0;
        if (mc.player.isAlive()) Navigator.on(tx, tz);
    }

    /** 人不在了，或者不用救了：松开按键。 */
    public void stop() {
        body.release();
        busy = in = 0;
    }

    /** 下一步往哪挪：最近的干地方，三格以内。没有是 null。 */
    private static double[] next() {
        int x = mc.player.getBlockX(), y = (int) Math.floor(mc.player.getY() + 0.01), z = mc.player.getBlockZ();
        Map<Long, long[]> seen = new HashMap<>();
        Deque<int[]> q = new ArrayDeque<>();
        q.add(new int[]{0, 0});
        seen.put(key(0, 0), new long[]{0, 0});
        while (!q.isEmpty()) {
            int[] c = q.poll();
            int all = Ground.look(x + c[0], y, z + c[1]) | Ground.look(x + c[0], y + 1, z + c[1]);
            if ((all & (Launch.SOLID | Launch.VOID)) != 0) continue;
            if ((all & Launch.HURT) == 0) {
                // 沿着来路倒回去，找第一步
                int a = c[0], b = c[1];
                while (true) {
                    long[] p = seen.get(key(a, b));
                    if (p[0] == 0 && p[1] == 0) break;
                    a = (int) p[0];
                    b = (int) p[1];
                }
                return new double[]{x + a + 0.5, z + b + 0.5};
            }
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int a = c[0] + d[0], b = c[1] + d[1];
                if (Math.max(Math.abs(a), Math.abs(b)) > FAR || seen.putIfAbsent(key(a, b), new long[]{c[0], c[1]}) != null) continue;
                q.add(new int[]{a, b});
            }
        }
        return null;
    }

    private static long key(int a, int b) {
        return (long) a << 32 ^ b & 0xffffffffL;
    }
}
