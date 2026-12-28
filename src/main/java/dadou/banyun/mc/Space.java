package dadou.banyun.mc;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.PearlSim;
import dadou.banyun.core.Pos;
import dadou.banyun.core.ThrowPlanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 看地形：哪里能站、水柱什么样、哪里能够到容器。 */
public final class Space {
    private Space() {
    }

    public static BlockPos bp(Pos p) {
        return new BlockPos(p.x(), p.y(), p.z());
    }

    public static Pos pos(BlockPos p) {
        return new Pos(p.getX(), p.getY(), p.getZ());
    }

    private static boolean soft(BlockPos p) {
        VoxelShape s = mc.level.getBlockState(p).getCollisionShape(mc.level, p);
        return (s.isEmpty() || s.max(Direction.Axis.Y) <= 0.07) && mc.level.getFluidState(p).isEmpty();
    }

    /** 脚下那一格的顶面高度（0 到 1）。站不住返回 -1。 */
    private static double floor(BlockPos under) {
        BlockState u = mc.level.getBlockState(under);
        if (u.getBlock() instanceof TrapDoorBlock || u.getBlock() instanceof ShulkerBoxBlock) return -1;
        VoxelShape s = u.getCollisionShape(mc.level, under);
        if (s.isEmpty()) return -1;
        double top = s.max(Direction.Axis.Y);
        return top >= 0.45 && top <= 1.0 ? top : -1;
    }

    /** 这一格能不能站人。活板门、水、牌子那一格都不算，免得踩到机关。 */
    public static boolean standable(BlockPos feet) {
        if (mc.level.getBlockState(feet).getBlock() instanceof TrapDoorBlock || mc.level.getBlockState(feet).getBlock() instanceof SignBlock) return false;
        return floor(feet.below()) > 0 && soft(feet) && soft(feet.above());
    }

    /** 冲过头会掉下去的地方：掀开的活板门、水面、空洞。墙和实心方块不算，会挡住人。 */
    public static boolean pit(BlockPos feet) {
        BlockState s = mc.level.getBlockState(feet);
        if (s.getBlock() instanceof TrapDoorBlock) return s.getValue(TrapDoorBlock.OPEN);
        return soft(feet) && floor(feet.below()) < 0;
    }

    /** 站在这一格时脚底的真实高度。站在半砖、箱子上会低一点。 */
    public static double feetY(BlockPos feet) {
        return feet.getY() - 1 + Math.max(0, floor(feet.below()));
    }

    /**
     * 找能看到并够到目标方块的站位，离自己近的排前面。
     * 要看上千条视线，所以一刻只看一部分，看不完下一刻接着看，画面不会顿一下。
     *
     * 接下来还要开别的箱子的话，再比一比：站在哪一格能顺手打开的最多。站一次多开几个，就不用开一个走一步。
     */
    public static final class Scan {
        private static final int PER_TICK = 700;
        /** 少走一趟，抵得上多走这么多格。 */
        private static final double WORTH = 3;

        private final List<BlockPos> targets, order;
        private final List<BlockPos> good = new ArrayList<>();
        private boolean fine;
        private int next;
        private int tries;
        /** 接下来还要开的箱子，每个两格。 */
        private final List<BlockPos[]> soon;
        private final Vec3 from = mc.player.position();
        /** 正在给第几个站位打分、最好的分是多少。 */
        private int judged;
        private double best = -1e9;
        private BlockPos pick;

        public Scan(List<BlockPos> targets, Set<BlockPos> tried, Chamber avoid) {
            this(targets, tried, avoid, List.of());
        }

        /** @param avoid 离这个机关的水柱太近的格子不要，人挡在旁边会碰到珍珠 */
        public Scan(List<BlockPos> targets, Set<BlockPos> tried, Chamber avoid, List<BlockPos[]> soon) {
            this.targets = targets;
            this.soon = soon;
            Set<BlockPos> cells = new LinkedHashSet<>();
            for (BlockPos t : targets)
                for (int dy = -5; dy <= 3; dy++)
                    for (int dx = -4; dx <= 4; dx++)
                        for (int dz = -4; dz <= 4; dz++) {
                            BlockPos c = new BlockPos(t.getX() + dx, t.getY() + dy, t.getZ() + dz);
                            if (targets.contains(c) || tried.contains(c)) continue;
                            if (avoid != null && beside(avoid, c)) continue;
                            if (standable(c)) cells.add(c);
                        }
            order = new ArrayList<>(cells);
            Vec3 me = mc.player.position();
            order.sort(Comparator.comparingDouble(c -> sq(c.getX() + 0.5 - me.x) + sq(c.getY() - me.y) * 2 + sq(c.getZ() + 0.5 - me.z)));
        }

        /** 接着看。全部看完返回 true。 */
        public boolean step() {
            int stop = Body.rays + PER_TICK;
            while (true) {
                if (next >= order.size() || good.size() >= (soon.isEmpty() ? 30 : 60) || tries > (soon.isEmpty() ? 400 : 700)) {
                    // 粗看一遍一个都没有，再细看一遍
                    if (fine || !good.isEmpty()) return judge(stop);
                    fine = true;
                    next = 0;
                    tries = 0;
                    continue;
                }
                if (Body.rays - stop > 0) return false;
                BlockPos c = order.get(next++);
                Vec3 eye = new Vec3(c.getX() + 0.5, feetY(c) + 1.62, c.getZ() + 0.5);
                for (BlockPos t : targets) {
                    if (sq(t.getX() + 0.5 - eye.x) + sq(t.getY() + 0.5 - eye.y) + sq(t.getZ() + 0.5 - eye.z) > 25) continue;
                    tries++;
                    if (Body.visible(eye, t, fine) != null) {
                        good.add(c);
                        break;
                    }
                }
            }
        }

        /** 给每个站位打分：能顺手打开几个，再减去要走多远。 */
        private boolean judge(int stop) {
            if (soon.isEmpty()) return true;
            for (; judged < good.size(); judged++) {
                if (Body.rays - stop > 0) return false;
                BlockPos c = good.get(judged);
                Vec3 eye = new Vec3(c.getX() + 0.5, feetY(c) + 1.62, c.getZ() + 0.5);
                int n = 0;
                for (BlockPos[] t : soon) if (Body.glance(eye, t[0]) || Body.glance(eye, t[1])) n++;
                double score = n * WORTH - Math.sqrt(sq(c.getX() + 0.5 - from.x) + sq(c.getY() - from.y) + sq(c.getZ() + 0.5 - from.z));
                if (score > best) {
                    best = score;
                    pick = c;
                }
            }
            return true;
        }

        public List<BlockPos> cells() {
            return good;
        }

        /** 最划算的那一格。没有要比较的就返回 null。 */
        public BlockPos pick() {
            return pick;
        }
    }

    /** 紧挨着水柱的格子。 */
    public static boolean beside(Chamber c, BlockPos p) {
        return Math.abs(p.getX() - c.door.x()) <= 1 && Math.abs(p.getZ() - c.door.z()) <= 1 && Math.abs(p.getY() - c.door.y()) <= 3;
    }

    private static double sq(double d) {
        return d * d;
    }

    // ------------------------------------------------------------------ 机关

    /** 水柱：最上面和最下面那格水的 y。没有水返回 null。 */
    public static int[] water(Chamber c) {
        int top = Integer.MIN_VALUE, low = 0;
        for (int y = c.door.y() + 1; y > c.door.y() - 40; y--) {
            boolean wet = mc.level.getFluidState(new BlockPos(c.door.x(), y, c.door.z())).is(FluidTags.WATER);
            if (wet) {
                if (top == Integer.MIN_VALUE) top = y;
                low = y;
            } else if (top != Integer.MIN_VALUE) {
                break;
            } else if (y < c.door.y() - 4) {
                return null;
            }
        }
        return top == Integer.MIN_VALUE ? null : new int[]{top, low};
    }

    /** 把机关周围的碰撞箱收集起来，交给模拟器试扔。盖子按掀开算、触发门按待命算，因为扔的时候一定是这样。 */
    public static PearlSim.World world(Chamber c) {
        return world(c, false);
    }

    /** @param soft 水底当成碰不到的（「水柱浅也照扔」打开时） */
    public static PearlSim.World world(Chamber c, boolean soft) {
        int[] w = water(c);
        if (w == null) return null;
        int cx = c.door.x(), cz = c.door.z();
        List<PearlSim.Box> boxes = new ArrayList<>();
        for (int x = cx - 1; x <= cx + 1; x++)
            for (int z = cz - 1; z <= cz + 1; z++)
                for (int y = w[1] - 1; y <= Math.max(c.door.y(), w[0]) + 4; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState b0 = mc.level.getBlockState(p);
                    if (b0.getBlock() instanceof TrapDoorBlock) {
                        if (pos(p).equals(c.door)) b0 = b0.setValue(TrapDoorBlock.OPEN, c.armedOpen);
                        else if (c.lids.contains(pos(p))) b0 = b0.setValue(TrapDoorBlock.OPEN, true);
                    }
                    VoxelShape s = b0.getCollisionShape(mc.level, p);
                    if (s.isEmpty()) continue;
                    for (AABB b : s.toAabbs()) boxes.add(new PearlSim.Box(x + b.minX, y + b.minY, z + b.minZ, x + b.maxX, y + b.maxY, z + b.maxZ));
                }
        BlockPos topPos = new BlockPos(cx, w[0], cz), floor = new BlockPos(cx, w[1] - 1, cz);
        FluidState f = mc.level.getFluidState(topPos);
        VoxelShape fs = mc.level.getBlockState(floor).getCollisionShape(mc.level, floor);
        double low = w[1] - 1 + (fs.isEmpty() ? 0 : fs.max(Direction.Axis.Y));
        // 水柱这一列从水底那块方块起，每一格是什么：气泡柱才会把珍珠往上托，泡在水里的活板门那一格只有水、没有气泡
        int base = w[1] - 1;
        byte[] column = new byte[Math.max(c.door.y(), w[0]) + 8 - base];
        for (int i = 0; i < column.length; i++) {
            BlockPos p = new BlockPos(cx, base + i, cz);
            BlockState s = mc.level.getBlockState(p);
            if (s.getBlock() == Blocks.BUBBLE_COLUMN) column[i] = s.getValue(BubbleColumnBlock.DRAG_DOWN) ? PearlSim.DOWN : PearlSim.UP;
            else if (mc.level.getFluidState(p).is(FluidTags.WATER)) column[i] = PearlSim.STILL;
            else column[i] = s.isAir() ? PearlSim.EMPTY : PearlSim.OTHER;
        }
        return new PearlSim.World(boxes, cx, cz, w[0] + f.getHeight(mc.level, topPos), low, base, column, soft);
    }

    /** 从水柱出来，再往前一格的那个位置。 */
    private static BlockPos step(Chamber c, ThrowPlanner.Side s, int n) {
        return new BlockPos(c.door.x() + s.dx() * n, (int) Math.floor(s.feet() + 0.51), c.door.z() + s.dz() * n);
    }

    /** 再往前是坑：多半是隔壁的珍珠点。 */
    public static boolean pitBeyond(Chamber c, ThrowPlanner.Side s) {
        return pit(step(c, s, 2));
    }

    /** 这一边是不是正前方：对面是插牌子的那块凸起方块。 */
    public static boolean front(Chamber c, ThrowPlanner.Side s) {
        BlockPos p = step(c, s, -1);
        BlockState b = mc.level.getBlockState(p);
        return !(b.getBlock() instanceof TrapDoorBlock) && !b.getCollisionShape(mc.level, p).isEmpty();
    }

    /** 水柱四边能站人的位置。 */
    public static List<ThrowPlanner.Side> sides(Chamber c) {
        List<ThrowPlanner.Side> l = new ArrayList<>();
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            for (int y : new int[]{c.door.y() + 1, c.door.y(), c.door.y() - 1, c.door.y() + 2}) {
                BlockPos feet = new BlockPos(c.door.x() + d[0], y, c.door.z() + d[1]);
                if (!standable(feet)) continue;
                l.add(new ThrowPlanner.Side(d[0], d[1], feetY(feet)));
                break;
            }
        }
        return l;
    }
}
