package dadou.banyun.mc;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.PearlSim;
import dadou.banyun.core.Pos;
import dadou.banyun.core.ThrowPlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * 从你右键的牌子，找到它管的那一个珍珠点。
 *
 * 认两种造法：
 *   1. 牌子插在凸起的方块上，活板门贴在那块方块的侧面，下面是水柱（盖子一块，水里再一块触发用的）
 *   2. 牌子就在水柱正上方
 * 只顺着牌子插着的那块方块找，找到不止一个就让你直接右键活板门，绝不猜。
 */
public final class Finder {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private Finder() {
    }

    /** 同一条竖线上的活板门，从上到下。最下面一定连着水。 */
    public record Spot(BlockPos sign, List<BlockPos> doors) {
    }

    private static boolean trap(BlockPos p) {
        return mc.level.getBlockState(p).getBlock() instanceof TrapDoorBlock;
    }

    private static boolean sign(BlockPos p) {
        return mc.level.getBlockState(p).getBlock() instanceof SignBlock;
    }

    private static boolean wet(BlockPos p) {
        return mc.level.getFluidState(p).is(FluidTags.WATER);
    }

    /** 顺着牌子能找到的所有珍珠点。正常只有一个。 */
    public static List<Spot> fromSign(BlockPos sign) {
        List<Spot> found = new ArrayList<>();
        // 牌子插着的方块的四个侧面，活板门必须是贴在这块方块上的
        BlockPos base = sign.below();
        for (int[] d : SIDES) {
            List<BlockPos> doors = column(new BlockPos(base.getX() + d[0], base.getY(), base.getZ() + d[1]), 3);
            if (doors.stream().anyMatch(p -> hangs(p, d[0], d[1]))) found.add(new Spot(sign, doors));
        }
        // 牌子正下方
        List<BlockPos> under = column(sign.below(), 5);
        if (!under.isEmpty()) found.add(new Spot(sign, under));
        return found;
    }

    /** 直接右键了活板门：反过来找牌子，找不到就没有牌子。 */
    public static Spot fromDoor(BlockPos door) {
        BlockPos top = door;
        while (trap(top.above()) && top.getY() - door.getY() < 4) top = top.above();
        List<BlockPos> doors = column(top, 5);
        if (doors.isEmpty()) return null;
        for (int[] d : SIDES) {
            if (!hangs(top, d[0], d[1])) continue;
            for (int up = 1; up <= 3; up++) {
                BlockPos s = new BlockPos(top.getX() - d[0], top.getY() + up, top.getZ() - d[1]);
                if (sign(s)) return new Spot(s, doors);
            }
        }
        for (int up = 1; up <= 5; up++) if (sign(top.above(up))) return new Spot(top.above(up), doors);
        return new Spot(null, doors);
    }

    /** 从 top 往下数，收集活板门，直到碰到水。没有水、或者先碰到实心方块，就不是珍珠点。 */
    private static List<BlockPos> column(BlockPos top, int depth) {
        List<BlockPos> doors = new ArrayList<>();
        for (int i = 0; i < depth + 2; i++) {
            BlockPos p = top.below(i);
            if (trap(p)) {
                doors.add(p);
                continue;
            }
            if (wet(p)) return doors;
            if (i >= depth || !mc.level.getBlockState(p).getCollisionShape(mc.level, p).isEmpty()) break;
        }
        return !doors.isEmpty() && wet(doors.get(doors.size() - 1)) ? doors : List.of();
    }

    /** 这块活板门是不是贴在 (-dx, -dz) 那一边的方块上：打开时门板会竖在贴着的那一边。 */
    private static boolean hangs(BlockPos p, int dx, int dz) {
        BlockState s = mc.level.getBlockState(p);
        if (!(s.getBlock() instanceof TrapDoorBlock)) return false;
        List<AABB> l = s.setValue(TrapDoorBlock.OPEN, true).getCollisionShape(mc.level, p).toAabbs();
        if (l.isEmpty()) return false;
        AABB b = l.get(0);
        return ((b.minX + b.maxX) / 2 - 0.5) * -dx + ((b.minZ + b.maxZ) / 2 - 0.5) * -dz > 0.3;
    }

    /** 活板门翻到另一面时，门板占的空间。 */
    public static List<PearlSim.Box> flipped(BlockPos p) {
        BlockState s = mc.level.getBlockState(p);
        return s.getBlock() instanceof TrapDoorBlock ? boxes(p, s.setValue(TrapDoorBlock.OPEN, !s.getValue(TrapDoorBlock.OPEN)).getCollisionShape(mc.level, p)) : List.of();
    }

    private static List<PearlSim.Box> boxes(BlockPos p, VoxelShape s) {
        List<PearlSim.Box> l = new ArrayList<>();
        if (!s.isEmpty()) for (AABB b : s.toAabbs())
            l.add(new PearlSim.Box(p.getX() + b.minX, p.getY() + b.minY, p.getZ() + b.minZ, p.getX() + b.maxX, p.getY() + b.maxY, p.getZ() + b.maxZ));
        return l;
    }

    /**
     * 水柱是空的时候，推算珍珠会浮在什么高度：气泡只到最上面那格气泡柱为止，再往上没有气泡托着，
     * 珍珠会冲出去一点再掉回来。返回 {最低, 最高}，没有气泡柱返回 null。
     */
    public static double[] bob(BlockPos lowest) {
        for (int i = 0; i < 5; i++) {
            BlockPos p = lowest.below(i);
            if (mc.level.getBlockState(p).getBlock() != Blocks.BUBBLE_COLUMN) continue;
            double top = p.getY() + 1;
            return new double[]{top - 0.3, top + (wet(p.above()) ? 0.45 : 1.2)};
        }
        return null;
    }

    // ------------------------------------------------------------------ 珍珠号站哪里

    /**
     * 珍珠号该站哪一格：站在这一格中间，触发门和盖子不管开着还是关着都点得到，而且不能挨着水柱。
     * 从你现在站的那一格开始，由近到远找。都不行返回 null。
     * 正前方那条道尽量让出来：搬运号要从那里爬出来，也要站在那里扔珍珠。
     */
    public static Pos stand(Chamber c) {
        Vec3 me = mc.player.position();
        List<BlockPos> cells = new ArrayList<>();
        for (int dy = -1; dy <= 3; dy++)
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -4; dz <= 4; dz++) {
                    BlockPos p = new BlockPos(c.door.x() + dx, c.door.y() + dy, c.door.z() + dz);
                    if (!Space.beside(c, p) && Space.standable(p)) cells.add(p);
                }
        cells.sort(Comparator.comparingDouble(p -> Space.pos(p).dist(me.x, me.y + 0.5, me.z)));
        for (boolean polite : new boolean[]{true, false})
            for (double room : new double[]{0.15, 0})
                for (BlockPos p : cells)
                    if ((!polite || !blocksFront(c, p)) && works(c, p, room)) return Space.pos(p);
        return null;
    }

    /** 站在这里会不会堵住正前方那一格。 */
    private static boolean blocksFront(Chamber c, BlockPos p) {
        for (ThrowPlanner.Side s : Space.sides(c))
            if (Space.front(c, s) && Math.abs(p.getX() - c.door.x() - s.dx()) <= 1 && Math.abs(p.getZ() - c.door.z() - s.dz()) <= 1) return true;
        return false;
    }

    /** 站在这一格中间，往四边各偏 room 也都点得到。 */
    private static boolean works(Chamber c, BlockPos p, double room) {
        double y = Space.feetY(p) + 1.62;
        for (double[] o : room > 0 ? new double[][]{{0, 0}, {room, 0}, {-room, 0}, {0, room}, {0, -room}} : new double[][]{{0, 0}})
            if (!works(c, new Vec3(p.getX() + 0.5 + o[0], y, p.getZ() + 0.5 + o[1]))) return false;
        return true;
    }

    private static boolean works(Chamber c, Vec3 eye) {
        for (boolean open : new boolean[]{true, false}) {
            if (!sees(c, eye, c.door, open)) return false;
            for (Pos lid : c.lids) if (!sees(c, eye, lid, open)) return false;
        }
        return true;
    }

    /** 假设其他盖子都掀着、目标处于指定状态，从这里能不能直接点到它。 */
    private static boolean sees(Chamber c, Vec3 eye, Pos target, boolean open) {
        BlockPos t = Space.bp(target);
        List<PearlSim.Box> wall = new ArrayList<>();
        int x1 = (int) Math.floor(Math.min(eye.x, t.getX())), x2 = (int) Math.floor(Math.max(eye.x, t.getX() + 0.99));
        int y1 = (int) Math.floor(Math.min(eye.y, t.getY())), y2 = (int) Math.floor(Math.max(eye.y, t.getY() + 0.99));
        int z1 = (int) Math.floor(Math.min(eye.z, t.getZ())), z2 = (int) Math.floor(Math.max(eye.z, t.getZ() + 0.99));
        for (int x = x1; x <= x2; x++)
            for (int y = y1; y <= y2; y++)
                for (int z = z1; z <= z2; z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (p.equals(t)) continue;
                    BlockState s = mc.level.getBlockState(p);
                    Pos q = Space.pos(p);
                    if (s.getBlock() instanceof TrapDoorBlock) {
                        if (c.lids.contains(q)) s = s.setValue(TrapDoorBlock.OPEN, true);
                        else if (q.equals(c.door)) s = s.setValue(TrapDoorBlock.OPEN, c.armedOpen);
                    }
                    wall.addAll(boxes(p, s.getShape(mc.level, p)));
                }
        BlockState s = mc.level.getBlockState(t);
        if (!(s.getBlock() instanceof TrapDoorBlock)) return false;
        for (PearlSim.Box b : boxes(t, s.setValue(TrapDoorBlock.OPEN, open).getShape(mc.level, t)))
            for (double fx : Body.FINE)
                for (double fy : Body.FINE)
                    for (double fz : Body.FINE) {
                        double px = b.x1() + (b.x2() - b.x1()) * fx, py = b.y1() + (b.y2() - b.y1()) * fy, pz = b.z1() + (b.z2() - b.z1()) * fz;
                        if (eye.distanceToSqr(new Vec3(px, py, pz)) > Body.REACH * Body.REACH) continue;
                        if (steady(eye, px, py, pz, b, wall)) return true;
                    }
        return false;
    }

    /** 从这里看过去没有东西挡着，而且准星偏半度也还能点到。 */
    private static boolean steady(Vec3 eye, double px, double py, double pz, PearlSim.Box target, List<PearlSim.Box> wall) {
        double dx = px - eye.x, dy = py - eye.y, dz = pz - eye.z, flat = Math.sqrt(dx * dx + dz * dz), d = Math.sqrt(flat * flat + dy * dy);
        double yaw = Math.atan2(dz, dx), pitch = Math.atan2(dy, flat), w = Math.toRadians(0.6);
        for (double[] o : new double[][]{{0, 0}, {w, 0}, {-w, 0}, {0, w}, {0, -w}}) {
            double f = Math.cos(pitch + o[1]) * 4.5;
            double x = eye.x + Math.cos(yaw + o[0]) * f, y = eye.y + Math.sin(pitch + o[1]) * 4.5, z = eye.z + Math.sin(yaw + o[0]) * f;
            double hit = PearlSim.enter(target, eye.x, eye.y, eye.z, x, y, z);
            if (hit > 1) return false;
            for (PearlSim.Box b : wall) if (PearlSim.enter(b, eye.x, eye.y, eye.z, x, y, z) < hit) return false;
        }
        return d > 0;
    }
}
