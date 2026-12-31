package dadou.banyun.mc;

import dadou.banyun.hunt.Launch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.Arrays;
import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 把人周围的地形抄一份下来，给找起飞点用。一刻只抄几个区块，画面不会顿。 */
public final class Ground {
    /** 往四周各抄这么远。 */
    public static final int R = 64;
    /** 地狱只到 128 格高，上面是基岩。 */
    private static final int H = 128;
    /** 一刻抄几个区块。 */
    private static final int BITE = 8;

    /** 别人的方块，看名字就知道：要塞、堡垒。 */
    private static final Set<Block> KEEP = Set.of(
        Blocks.NETHER_BRICKS, Blocks.NETHER_BRICK_FENCE, Blocks.NETHER_BRICK_STAIRS, Blocks.NETHER_BRICK_SLAB, Blocks.NETHER_BRICK_WALL, Blocks.CRACKED_NETHER_BRICKS, Blocks.CHISELED_NETHER_BRICKS, Blocks.NETHER_WART,
        Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL,
        Blocks.CHISELED_POLISHED_BLACKSTONE, Blocks.GILDED_BLACKSTONE, Blocks.GOLD_BLOCK, Blocks.SPAWNER, Blocks.POLISHED_BASALT);

    /** 每种方块状态是什么，认过一次就记住。0 是还没认过，存的时候加一。 */
    private static byte[] known = new byte[0];

    private final int cx, cz, x0, z0;
    private final byte[] cells;
    private int next;
    private int missing;

    public Ground() {
        x0 = mc.player.getBlockX();
        z0 = mc.player.getBlockZ();
        cx = (x0 - R) >> 4;
        cz = (z0 - R) >> 4;
        int n = 2 * R + 1;
        cells = new byte[n * n * H];
        Arrays.fill(cells, (byte) Launch.VOID);
        if (known.length < Block.BLOCK_STATE_REGISTRY.size()) known = new byte[Block.BLOCK_STATE_REGISTRY.size()];
    }

    /** 接着抄。抄完了返回 true。 */
    public boolean step() {
        int w = ((x0 + R) >> 4) - cx + 1, d = ((z0 + R) >> 4) - cz + 1;
        for (int k = 0; k < BITE && next < w * d; k++, next++) copy(cx + next / d, cz + next % d);
        return next >= w * d;
    }

    /** 几个区块没有加载。 */
    public int missing() {
        return missing;
    }

    public Launch.Land land() {
        return new Launch.Land(cells, x0, z0, 0, R, H);
    }

    private void copy(int x, int z) {
        LevelChunk c = mc.level.getChunkSource().getChunkNow(x, z);
        if (c == null) {
            missing++;
            return;
        }
        int n = 2 * R + 1, ax = Math.max(x * 16, x0 - R), bx = Math.min(x * 16 + 15, x0 + R), az = Math.max(z * 16, z0 - R), bz = Math.min(z * 16 + 15, z0 + R);
        LevelChunkSection[] all = c.getSections();
        for (int s = 0; s < 8; s++) {
            int i = c.getSectionIndex(s * 16);
            if (i < 0 || i >= all.length) continue;
            LevelChunkSection e = all[i];
            boolean air = e.hasOnlyAir();
            PalettedContainer<BlockState> p = e.getStates();
            for (int a = ax; a <= bx; a++) for (int b = az; b <= bz; b++) {
                int at = ((a - x0 + R) * n + b - z0 + R) * H + s * 16;
                if (air) Arrays.fill(cells, at, at + 16, (byte) 0);
                else for (int y = 0; y < 16; y++) cells[at + y] = code(p.get(a & 15, y, b & 15));
            }
        }
    }

    /** 看一格。没加载的是 VOID。 */
    public static int look(int x, int y, int z) {
        if (known.length < Block.BLOCK_STATE_REGISTRY.size()) known = new byte[Block.BLOCK_STATE_REGISTRY.size()];
        LevelChunk c = mc.level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (c == null) return Launch.VOID;
        int i = c.getSectionIndex(y);
        if (i < 0 || i >= c.getSections().length) return y < 0 ? Launch.HURT : 0;
        return code(c.getSections()[i].getBlockState(x & 15, y & 15, z & 15));
    }

    /** 这种方块对走路和起飞来说是什么。 */
    static byte code(BlockState s) {
        int id = Block.BLOCK_STATE_REGISTRY.getId(s);
        if (id < 0 || id >= known.length) return (byte) judge(s);
        if (known[id] == 0) known[id] = (byte) (judge(s) + 1);
        return (byte) (known[id] - 1);
    }

    private static int judge(BlockState s) {
        if (s.isAir()) return 0;
        Block b = s.getBlock();
        int v = 0;
        if (s.getFluidState().is(FluidTags.LAVA) || b instanceof BaseFireBlock || b instanceof CampfireBlock || b == Blocks.MAGMA_BLOCK || b == Blocks.CACTUS || b == Blocks.WITHER_ROSE || b == Blocks.SWEET_BERRY_BUSH
            || b == Blocks.NETHER_PORTAL || b == Blocks.END_PORTAL || b == Blocks.POWDER_SNOW) v |= Launch.HURT;
        if (b == Blocks.COBWEB || b == Blocks.WEEPING_VINES || b == Blocks.WEEPING_VINES_PLANT || b == Blocks.TWISTING_VINES || b == Blocks.TWISTING_VINES_PLANT || b == Blocks.VINE || b == Blocks.LADDER || b == Blocks.SCAFFOLDING
            || !s.getFluidState().isEmpty() && (v & Launch.HURT) == 0) v |= Launch.CLING;
        if (b == Blocks.SOUL_SAND || b == Blocks.HONEY_BLOCK || b == Blocks.SLIME_BLOCK) v |= Launch.SLOW;
        if (KEEP.contains(b)) v |= Launch.KEEP;
        boolean hard, top;
        try {
            hard = !s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
            top = s.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
        } catch (RuntimeException e) { // 有几种方块要看周围才知道自己什么形状，当它是墙
            hard = true;
            top = false;
        }
        if (hard) v |= Launch.SOLID;
        // 灵魂沙矮一点点，也站得住
        if (top || b == Blocks.SOUL_SAND) v |= Launch.FLOOR;
        return v;
    }
}
