package dadou.banyun.mc;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.PearlSim;
import dadou.banyun.core.Pos;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.block.TrapDoorBlock;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * 选珍珠点时的检测：连续盯两秒，弄清楚里面有没有能拉的珍珠、坐标在哪、是谁扔的，
 * 再用珍珠上下浮动的高度，算出几块活板门里哪一块翻过来才碰得到它。
 */
public final class Probe {
    private static final int TICKS = 40;
    /** 客户端看到的高度和服务器差一点点是正常的。 */
    private static final double SLACK = 0.12;

    /**
     * 检测到的一颗珍珠。
     *
     * @param id     编号（实体 UUID）
     * @param low    两秒里最低浮到哪
     * @param high   两秒里最高浮到哪
     * @param owner  扔它的人，看不出来是空字串
     * @param steady 两秒里是不是一直待在机关里
     */
    public record Pearl(String id, double x, double y, double z, double low, double high, String owner, boolean steady) {
        /** 给人看的坐标。 */
        public String at() {
            return where(x, y, z);
        }
    }

    private static final class Track {
        ThrownEnderpearl pearl;
        double low = 1e9;
        double high = -1e9;
        int seen;
        String owner = "";
    }

    private final Finder.Spot spot;
    /** 只用来圈定水柱范围。 */
    private final Chamber c = new Chamber();
    private final Map<String, Track> tracks = new LinkedHashMap<>();
    private int t;
    private boolean sure;

    public Probe(Finder.Spot spot) {
        this.spot = spot;
        c.dim = mc.level.dimension().identifier().toString();
        c.door = Space.pos(spot.doors().get(spot.doors().size() - 1));
        if (spot.sign() != null) {
            c.sign = Space.pos(spot.sign());
            c.signText.addAll(McGame.signText(spot.sign()));
        }
    }

    public Chamber chamber() {
        return c;
    }

    /** 确定碰得到珍珠。false 表示没算出来，只能按常见造法挑最下面那块。 */
    public boolean sure() {
        return sure;
    }

    public static String where(double x, double y, double z) {
        return String.format(Locale.ROOT, "X %.2f  Y %.2f  Z %.2f", x, y, z);
    }

    /** 每刻看一次。看满两秒返回 true。 */
    public boolean tick() {
        for (ThrownEnderpearl p : McGame.pearls(c)) {
            Track k = tracks.computeIfAbsent(p.getUUID().toString(), id -> new Track());
            k.pearl = p;
            k.low = Math.min(k.low, p.getY());
            k.high = Math.max(k.high, p.getY());
            k.seen++;
            if (p.getOwner() instanceof Player o) k.owner = o.getGameProfile().name();
        }
        if (++t < TICKS) return false;
        decide();
        return true;
    }

    /** 挑出触发用的那一块，它上面的都算盖子。 */
    private void decide() {
        List<Pearl> l = pearls();
        double x = c.door.x() + 0.5, z = c.door.z() + 0.5;
        double[] y = Finder.bob(spot.doors().get(spot.doors().size() - 1));
        if (!l.isEmpty()) {
            x = l.get(0).x();
            z = l.get(0).z();
            y = new double[]{l.get(0).low(), l.get(0).high()};
        }
        int pick = spot.doors().size() - 1;
        // 从下往上找第一块翻过来碰得到珍珠的
        for (int i = pick; y != null && i >= 0 && !sure; i--)
            for (PearlSim.Box b : Finder.flipped(spot.doors().get(i)))
                if (b.blocks(x, z, y[0], y[1], SLACK)) {
                    pick = i;
                    sure = true;
                    break;
                }
        c.door = Space.pos(spot.doors().get(pick));
        c.armedOpen = open(spot.doors().get(pick));
        c.lids.clear();
        for (int i = 0; i < pick; i++) {
            c.lids.add(Space.pos(spot.doors().get(i)));
            c.lidsShut |= !open(spot.doors().get(i));
        }
    }

    private static boolean open(BlockPos p) {
        return mc.level.getBlockState(p).getBlock() instanceof TrapDoorBlock && mc.level.getBlockState(p).getValue(TrapDoorBlock.OPEN);
    }

    /** 机关里的珍珠。只是路过一下的不算。 */
    public List<Pearl> pearls() {
        List<Pearl> l = new ArrayList<>();
        tracks.forEach((id, k) -> {
            if (k.seen * 2 < t) return;
            ThrownEnderpearl p = k.pearl;
            l.add(new Pearl(id, p.getX(), p.getY(), p.getZ(), k.low, k.high, k.owner, k.seen >= t - 2));
        });
        return l;
    }

    /** 旁边 6 格内、不在这个机关里的珍珠坐标，近的在前。只是告诉你它们在哪，不会动它们。 */
    public List<String> others() {
        List<ThrownEnderpearl> l = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof ThrownEnderpearl p && !tracks.containsKey(p.getUUID().toString()) && c.door.dist(p.getX(), p.getY(), p.getZ()) < 6) l.add(p);
        Pos d = c.door;
        l.sort(Comparator.comparingDouble(p -> d.dist(p.getX(), p.getY(), p.getZ())));
        return l.stream().map(p -> where(p.getX(), p.getY(), p.getZ())).toList();
    }
}
