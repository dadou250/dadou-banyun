package dadou.banyun.mc;

import dadou.banyun.core.Pos;
import dadou.banyun.flow.Game;
import meteordevelopment.meteorclient.systems.friends.Friends;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 看周围有没有危险、床还能不能用。只看，不动手。 */
final class Peril {
    private Peril() {
    }

    /** 自己人打的不算：另一个号，和 Meteor 好友名单里的。 */
    private static boolean ours(Player p, String partner) {
        return !partner.isEmpty() && p.getGameProfile().name().equalsIgnoreCase(partner) || Friends.get().isFriend(p);
    }

    // ------------------------------------------------------------------ 受伤

    /** 刚才那一下是谁、是什么弄的。 */
    static Game.Hurt blame(String partner) {
        DamageSource s = mc.player.getLastDamageSource();
        if (s == null) return new Game.Hurt("", "受伤了");
        Entity e = s.getEntity();
        String id = s.getMsgId();
        String did = id.contains("xplosion") ? "炸了" : id.contains("arrow") || id.contains("trident") ? "射中了" : "打了";
        if (e instanceof Player p && p != mc.player) {
            String n = p.getGameProfile().name();
            return new Game.Hurt(ours(p, partner) ? "" : n, "被 " + n + " " + did);
        }
        if (e != null && e != mc.player) return new Game.Hurt("", "被" + e.getName().getString() + did);
        // 看不见是谁，但游戏说是玩家弄的
        if (id.equals("player") || id.endsWith(".player")) return new Game.Hurt("看不见的人", "被看不见的人" + did);
        return new Game.Hurt("", switch (id) {
            case "lava" -> "掉进岩浆了";
            case "inFire", "onFire", "campfire" -> "着火了";
            case "hotFloor" -> "踩到岩浆块了";
            case "fall", "flyIntoWall", "stalagmite" -> "摔伤了";
            case "explosion", "badRespawnPoint" -> "被炸了";
            case "drown" -> "呛水了";
            case "starve" -> "饿了";
            case "cactus", "sweetBerryBush" -> "被扎了";
            case "wither", "magic", "indirectMagic" -> "中毒或者凋零了";
            case "freeze" -> "冻伤了";
            case "inWall", "cramming" -> "被挤住了";
            case "fallingBlock", "anvil", "fallingStalactite" -> "被砸了";
            case "outOfWorld" -> "掉出世界了";
            default -> "受伤了";
        });
    }

    // ------------------------------------------------------------------ 马上就要出大事

    /** 掉进岩浆、苦力怕贴过来、旁边有点着的 TNT。没有返回 null。 */
    static String now() {
        if (mc.player.isInLava()) return "掉进岩浆了";
        if (mc.player.getY() < mc.level.getMinY() - 4) return "掉出世界了";
        if (mc.player.isUnderWater() && mc.player.getAirSupply() < 60) return "快淹死了";
        for (Entity e : mc.level.entitiesForRendering()) {
            double d = mc.player.distanceTo(e);
            if (d > 9) continue;
            if (e instanceof PrimedTnt) return "旁边有点着的 TNT";
            // 点着了才跑，常常来不及：看得见、又贴得很近的也算
            if (e instanceof Creeper c && c.isAlive() && (d < 7 && (c.getSwellDir() > 0 || c.isIgnited()) || d < 5 && mc.player.hasLineOfSight(c))) return "苦力怕贴过来了";
        }
        return null;
    }

    // ------------------------------------------------------------------ 地上的盒子

    static List<Game.Drop> dropped(Pos center, double radius) {
        List<Game.Drop> l = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof ItemEntity i && !i.isRemoved() && McGame.kind(i.getItem()) == Game.Kind.BOX) {
                Pos p = Space.pos(e.blockPosition());
                if (p.dist(center) <= radius) l.add(new Game.Drop(e.getId(), p));
            }
        l.sort(Comparator.comparingDouble(d -> d.at().dist(center)));
        return l;
    }

    // ------------------------------------------------------------------ 能不能走动

    /** 人能过去的一格。门会自己开，不算墙。 */
    private static boolean open(BlockPos p) {
        BlockState s = mc.level.getBlockState(p);
        if (s.getBlock() instanceof DoorBlock || s.getBlock() instanceof FenceGateBlock) return true;
        return !s.getFluidState().is(FluidTags.LAVA) && s.getCollisionShape(mc.level, p).isEmpty();
    }

    /** 从这一格出发，走得到几格。数够了就不数了。 */
    static int room(BlockPos from, int enough) {
        Deque<BlockPos> q = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        q.add(from);
        seen.add(from);
        while (!q.isEmpty() && seen.size() < enough) {
            BlockPos c = q.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = c.relative(d);
                if (!open(n)) { // 前面挡着：跨得上去吗
                    n = n.above();
                    if (!open(n) || !open(c.above(2))) continue;
                }
                if (!open(n.above())) continue;
                for (int i = 0; i < 4 && open(n.below()); i++) n = n.below(); // 往下掉
                if (seen.add(n)) q.add(n);
            }
        }
        return seen.size();
    }

    // ------------------------------------------------------------------ 床

    private static boolean overworld() {
        return mc.level.dimension().identifier().toString().equals("minecraft:overworld");
    }

    private static boolean nether() {
        return mc.level.dimension().identifier().toString().equals("minecraft:the_nether");
    }

    /** 在这个世界里能当复活点的方块：主世界是床头那一格，地狱是重生锚。别的世界点床会爆炸，什么都不认。 */
    private static boolean rest(BlockState s) {
        return overworld() ? s.getBlock() instanceof AbstractBedBlock && s.getValue(AbstractBedBlock.PART) == BedPart.HEAD
            : nether() && s.getBlock() instanceof RespawnAnchorBlock;
    }

    /** 那一格的床现在怎么样。床没了也会返回。 */
    static Game.Bed bed(BlockPos p) {
        BlockState s = mc.level.getBlockState(p);
        if (!rest(s)) return new Game.Bed(Space.pos(p), nether() ? 0 : -1, (nether() ? "重生锚" : "床") + "没了", true);
        boolean anchor = s.getBlock() instanceof RespawnAnchorBlock;
        int charge = anchor ? s.getValue(RespawnAnchorBlock.CHARGE) : -1;
        String it = anchor ? "重生锚" : "床";
        if (charge == 0) return new Game.Bed(Space.pos(p), 0, "重生锚没电了", true);
        Optional<Vec3> up = anchor ? RespawnAnchorBlock.findStandUpPosition(mc.player.getType(), mc.level, p)
            : AbstractBedBlock.findStandUpPosition(mc.player.getType(), mc.level, p, s.getValue(AbstractBedBlock.FACING), 0);
        if (up.isEmpty()) return new Game.Bed(Space.pos(p), charge, it + "边没有地方站，被堵住了", true);
        BlockPos f = BlockPos.containing(up.get());
        for (BlockPos q : BlockPos.betweenClosed(f.offset(-1, -1, -1), f.offset(1, 1, 1))) {
            String n = nasty(mc.level.getBlockState(q));
            if (n != null) return new Game.Bed(Space.pos(p), charge, it + "边有" + n, false);
        }
        return new Game.Bed(Space.pos(p), charge, room(f, 5) < 5 ? it + "边被方块围住了" : null, false);
    }

    /** 一起来就会受伤、或者走不动的东西。 */
    private static String nasty(BlockState s) {
        if (s.getFluidState().is(FluidTags.LAVA)) return "岩浆";
        Block b = s.getBlock();
        if (b instanceof BaseFireBlock) return "火";
        if (b instanceof CampfireBlock) return s.getValue(CampfireBlock.LIT) ? "营火" : null;
        if (b == Blocks.MAGMA_BLOCK) return "岩浆块";
        if (b == Blocks.CACTUS) return "仙人掌";
        if (b == Blocks.WITHER_ROSE) return "凋灵玫瑰";
        if (b == Blocks.SWEET_BERRY_BUSH) return "甜浆果丛";
        if (b == Blocks.POWDER_SNOW) return "细雪";
        if (b == Blocks.COBWEB) return "蜘蛛网";
        return b == Blocks.TNT ? "TNT" : null;
    }

    /** 周围的床，近的在前。 */
    static List<Game.Bed> beds(Pos center, int radius) {
        List<Game.Bed> l = new ArrayList<>();
        for (BlockPos p : find(center, radius, Peril::rest)) l.add(bed(p));
        l.sort(Comparator.comparingDouble(b -> b.at().dist(center)));
        return l;
    }

    /** 找方块。一大片里根本没有这种方块的话整片跳过，所以很快。 */
    private static List<BlockPos> find(Pos o, int radius, Predicate<BlockState> want) {
        List<BlockPos> l = new ArrayList<>();
        int y0 = Math.max(mc.level.getMinY(), o.y() - radius), y1 = Math.min(mc.level.getMaxY(), o.y() + radius);
        for (int cx = o.x() - radius >> 4; cx <= o.x() + radius >> 4; cx++)
            for (int cz = o.z() - radius >> 4; cz <= o.z() + radius >> 4; cz++) {
                if (!mc.level.isLoaded(new BlockPos(cx << 4, o.y(), cz << 4))) continue;
                LevelChunk c = mc.level.getChunk(cx, cz);
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    LevelChunkSection s = c.getSection(c.getSectionIndexFromSectionY(sy));
                    if (s.hasOnlyAir() || !s.maybeHas(want)) continue;
                    for (int i = 0; i < 4096; i++) {
                        int x = i & 15, y = i >> 8, z = i >> 4 & 15;
                        if (!want.test(s.getBlockState(x, y, z))) continue;
                        BlockPos p = new BlockPos((cx << 4) + x, (sy << 4) + y, (cz << 4) + z);
                        if (Space.pos(p).dist(o) <= radius) l.add(p);
                    }
                }
            }
        return l;
    }
}
