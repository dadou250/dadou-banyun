package dadou.banyun.mc;

import dadou.banyun.hunt.Age;
import dadou.banyun.hunt.Atlas;
import dadou.banyun.hunt.Frames;
import dadou.banyun.hunt.Gate;
import dadou.banyun.hunt.Land;
import dadou.banyun.hunt.Raw;
import dadou.banyun.hunt.Sheet;
import dadou.banyun.hunt.Slate;
import dadou.banyun.hunt.Thing;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把一个区块从上到下数一遍。
 *
 * 游戏线程只把方块数据抄一份（几十微秒），数的事全在后台线程做，所以不会卡，也不怕数到一半方块变了。
 */
public final class Reader {
    /** 抄下来的一个区块。空的那几段是 null。biome 是从生物群系看出来的年代，看不出来就是 UNKNOWN；homes 是这里可能有哪些天然建筑；fresh 是这块地刚刚才生成。 */
    public record Copy(String dim, int cx, int cz, int minY, PalettedContainer<BlockState>[] sections, List<Slate.Board> boards, Age biome, int homes, boolean fresh, long at) {
    }

    /** 一种方块状态是什么。 */
    private static final class Kind {
        int id;
        /** 数进哪一样里去；不用单独数的是 -1。 */
        int count = -1;
        /** 每个世界一位：这里天然就有，不用数。early 是老地形里也有。 */
        int wild, early;
        byte cell;
        /** 要记下位置的。 */
        Thing spot;
        /** 横着放的，天然不会横。 */
        boolean turned;
        /** 横着的原木，要看看是不是树上的。 */
        boolean log, alongX;
        byte tree;
        boolean upright, wood, leaf, keep;
        /** 看年代用的，是下面这几种里的哪一种，都不是就是 0。 */
        byte sort;
    }

    private static final int PLAIN = 1, ODD = 2, SPOT = 4, TURNED = 8, LOG = 16, KEEP = 32, AIR = 64, CAVE = 128, STONE = 256, TREE = 512, LATE = 1024;

    /** 看年代用的几种方块。 */
    private static final byte ROCK = 1, MIXED = 2, RACK = 3, FRESH = 4, BUILT = 5;

    private final Atlas atlas;
    private final Map<BlockState, Kind> kinds = new IdentityHashMap<>();
    private final int doubleChest, doubleTrapped;

    public Reader(Atlas atlas) {
        this.atlas = atlas;
        doubleChest = atlas.id("=chest");
        doubleTrapped = atlas.id("=trapped_chest");
    }

    /** 在游戏线程里抄。 */
    @SuppressWarnings("unchecked")
    public static Copy copy(LevelChunk c, String dim, long now) {
        LevelChunkSection[] s = c.getSections();
        PalettedContainer<BlockState>[] p = new PalettedContainer[s.length];
        // 只有空气的不用抄。但是地狱里要分清是哪种空气
        boolean nether = dim.equals(Gate.NETHER);
        for (int i = 0; i < s.length; i++) if (!s[i].hasOnlyAir() || nether && s[i].getStates().maybeHas(b -> b.is(Blocks.CAVE_AIR))) p[i] = s[i].getStates().copy();
        List<Slate.Board> boards = new ArrayList<>();
        for (BlockEntity e : c.getBlockEntities().values()) if (e instanceof SignBlockEntity q && boards.size() < 200) boards.add(board(q));
        Age age = Age.UNKNOWN;
        int homes = -1;
        if (dim.equals(Gate.WORLD)) {
            homes = 0;
            for (int i = 0; i < 5; i++) {
                String b = biome(c, i);
                homes |= Land.in(b);
                // 樱花林是 1.20 才有的，苍白花园是 1.21.4 才有的。生物群系别人改不了
                if (b.equals("pale_garden")) age = Age.FIFTH;
                else if (b.equals("cherry_grove") && age == Age.UNKNOWN) age = Age.FOURTH;
            }
        }
        return new Copy(dim, c.getPos().x(), c.getPos().z(), c.getMinY(), p, boards, age, homes, fresh(c), now);
    }

    /**
     * 这块地是不是刚刚才生成的，在你之前从来没有人来过。
     *
     * 服务器造新区块的时候，先把生物群系全填成平原，再一格一格换成真的。换完以后，名单里还留着「平原」这两个字，
     * 要等存进硬盘、下次再读出来，名单才会重新整理。所以名单里有平原、实际上一格平原都没有，就是刚生成的。
     * 这个办法是看 XaeroPlus（rfresh2，MIT）学来的，最早想到看名单的是 etianl。
     */
    public static boolean fresh(LevelChunk c) {
        boolean[] b = new boolean[2];
        for (LevelChunkSection s : c.getSections()) {
            PalettedContainerRO<Holder<Biome>> p = s.getBiomes();
            if (p.bitsPerEntry() > 3) continue; // 种类太多的时候没有名单，用的是整本总表
            b[0] = b[1] = false;
            p.forEachInPalette(h -> b[0] |= h.is(Biomes.PLAINS));
            if (!b[0]) continue;
            p.getAll(h -> b[1] |= h.is(Biomes.PLAINS));
            if (!b[1]) return true;
        }
        return false;
    }

    /** 地面上五个点的生物群系：正中间和四个角。 */
    private static String biome(LevelChunk c, int i) {
        int x = c.getPos().getMinBlockX() + (i == 0 ? 8 : (i & 1) == 0 ? 1 : 14), z = c.getPos().getMinBlockZ() + (i == 0 ? 8 : i < 3 ? 1 : 14);
        Holder<Biome> b = c.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(c.getHeight(Heightmap.Types.WORLD_SURFACE, x, z)), QuartPos.fromBlock(z));
        return b.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
    }

    private static Slate.Board board(SignBlockEntity e) {
        SignText f = e.getText(SignTextSlot.FRONT), b = e.getText(SignTextSlot.BACK);
        boolean[] wrapped = {false};
        List<String> front = lines(f, wrapped), back = lines(b, wrapped);
        String name = BuiltInRegistries.BLOCK.getKey(e.getBlockState().getBlock()).getPath();
        boolean painted = f.getColor() != DyeColor.BLACK || f.hasGlowingText() || e.isWaxed();
        return new Slate.Board(e.getBlockPos().getX(), e.getBlockPos().getY(), e.getBlockPos().getZ(), front, back, wrapped[0], Slate.wood(name), painted);
    }

    /** 1.8 到 1.12 那些年的服务器，存牌子时每一行外面都多包一层空的，字在里面。 */
    private static List<String> lines(SignText t, boolean[] wrapped) {
        List<String> l = new ArrayList<>();
        for (Component c : t.getMessages(false)) {
            l.add(c.getString());
            if (c.getContents() instanceof PlainTextContents p && p.text().isEmpty() && !c.getSiblings().isEmpty()) wrapped[0] = true;
        }
        return l;
    }

    private Kind kind(BlockState s) {
        Kind k = kinds.get(s);
        if (k == null) kinds.put(s, k = make(s));
        return k;
    }

    private Kind make(BlockState s) {
        Kind k = new Kind();
        String name = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        k.id = atlas.id(name);
        for (int d = 0; d < 3; d++) {
            if (atlas.wild(d, k.id)) k.wild |= 1 << d;
            if (atlas.early(d, k.id)) k.early |= 1 << d;
        }
        k.cell = s.is(Blocks.CAVE_AIR) ? Frames.CAVE : s.isAir() ? Frames.AIR : s.is(Blocks.OBSIDIAN) ? Frames.OBSIDIAN : s.is(Blocks.NETHER_PORTAL) ? Frames.PORTAL
            : s.canBeReplaced() || s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty() ? Frames.OPEN : Frames.SOLID;
        if (s.isAir() || k.cell == Frames.PORTAL) return k;

        k.sort = switch (name) {
            case "stone" -> ROCK;
            case "andesite", "granite", "diorite" -> MIXED;
            case "netherrack" -> RACK;
            case "nether_gold_ore", "ancient_debris", "soul_soil", "crimson_nylium", "warped_nylium" -> FRESH;
            case "basalt", "blackstone" -> BUILT;
            default -> 0;
        };
        k.count = k.id;
        // 床只数床头，大箱子只数左半边，不然一个会数成两个
        if (s.hasProperty(BlockStateProperties.BED_PART) && s.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT) k.count = -1;
        if (s.hasProperty(BlockStateProperties.CHEST_TYPE)) {
            ChestType t = s.getValue(BlockStateProperties.CHEST_TYPE);
            if (t == ChestType.RIGHT) k.count = -1;
            else if (t == ChestType.LEFT) k.count = name.equals("trapped_chest") ? doubleTrapped : doubleChest;
        }
        Thing t = k.count < 0 ? null : Atlas.kind(name, k.count == doubleChest || k.count == doubleTrapped);
        if (t != null && t != Thing.BUILT && t != Thing.LIGHT && t != Thing.FARM && t != Thing.REDSTONE && t != Thing.RAIL) k.spot = t;

        k.leaf = name.endsWith("_leaves");
        if (k.leaf) {
            k.keep = s.hasProperty(BlockStateProperties.PERSISTENT) && s.getValue(BlockStateProperties.PERSISTENT);
            if (!k.keep) k.cell = name.equals("oak_leaves") || name.endsWith("azalea_leaves") ? Sheet.OAK_LEAF : name.equals("cherry_leaves") ? Sheet.CHERRY_LEAF : name.contains("poplar") ? Sheet.POPLAR_LEAF : Frames.OPEN;
        }
        k.wood = name.endsWith("_log");
        if (s.hasProperty(BlockStateProperties.AXIS) && !name.equals("bone_block") && !name.equals("creaking_heart") && !name.endsWith("chain")) {
            Direction.Axis a = s.getValue(BlockStateProperties.AXIS);
            boolean growing = k.wood && !name.startsWith("stripped");
            k.upright = growing && a == Direction.Axis.Y;
            if (a != Direction.Axis.Y) {
                k.alongX = a == Direction.Axis.X;
                k.log = growing;
                k.turned = !growing;
                k.tree = name.equals("oak_log") ? Sheet.OAK_LEAF : name.equals("cherry_log") ? Sheet.CHERRY_LEAF : name.equals("poplar_log") ? Sheet.POPLAR_LEAF : 0;
            }
        }
        return k;
    }

    /** 在后台线程里数。 */
    public Sheet read(Copy c) {
        int dim = 1 << Atlas.dim(c.dim);
        Raw raw = new Raw(c.dim, c.cx, c.cz, c.at);
        Sheet sheet = new Sheet(raw, c.minY, c.sections.length, c.at);
        List<int[]> trunks = new ArrayList<>();
        sheet.age = age(c);
        sheet.boards = c.boards;
        sheet.homes = c.homes;
        sheet.fresh = raw.fresh = c.fresh;
        boolean old = sheet.age.old();
        int[] seen = {0};
        for (int s = 0; s < c.sections.length; s++) {
            PalettedContainer<BlockState> p = c.sections[s];
            if (p == null) {
                sheet.whole(s, Frames.AIR);
                continue;
            }
            seen[0] = 0;
            p.forEachInPalette(b -> seen[0] |= flags(kind(b), dim));
            int f = seen[0];
            int y = c.minY + s * 16;
            if ((f & ODD) != 0) p.count((b, n) -> {
                Kind k = kind(b);
                if (n <= 0 || k.count < 0 || (k.wild & dim) != 0) return;
                raw.odd.merge(k.count, n, Integer::sum);
                raw.level(y, n);
            });
            // 老地形里不该有的新方块。主世界 16 格以下是后来补过的，不看
            if (old && (f & LATE) != 0 && (dim != 1 || c.minY + s * 16 >= 16)) p.count((b, n) -> {
                Kind k = kind(b);
                if (n > 0 && k.count >= 0 && (k.wild & dim) != 0 && (k.early & dim) == 0) raw.late.merge(k.count, n, Integer::sum);
            });
            // 只有石头和普通空气的，门再怎么拆也看不出来，不用留底稿。但是地狱里要看清普通空气连到哪里去，所以都留着
            boolean keep = (f & (CAVE | STONE | TREE)) != 0 || dim == 2 && (f & AIR) != 0 && f != AIR;
            // 主世界的山洞本来就是两种空气混着的，看不出门来
            if (dim == 2) {
                sheet.airy[s] = (f & (AIR | STONE)) != 0;
                sheet.cavey[s] = (f & CAVE) != 0;
            }
            if (!keep) sheet.whole(s, (f & AIR) == 0 ? Frames.SOLID : f == AIR ? Frames.AIR : Frames.UNKNOWN);
            if (keep || (f & (SPOT | TURNED | LOG | KEEP)) != 0) cells(c, s, p, raw, sheet, keep, dim, trunks);
        }
        // 上面空着的一截立着的原木：倒下的树留下的树桩
        for (int[] t : trunks) {
            BlockState up = state(c, t[0], t[1] + 1, t[2]);
            if (up != null && !up.isAir()) {
                Kind k = kind(up);
                if (k.wood || k.leaf || k.cell == Frames.SOLID) continue;
            }
            int s = t[1] - c.minY >> 4;
            sheet.set(s, (t[1] - c.minY & 15) << 8 | t[2] << 4 | t[0], Sheet.STUMP);
        }
        return sheet;
    }

    /** 数一数石头，看这块地是什么时候生成的。 */
    private Age age(Copy c) {
        int[] n = new int[6];
        if (c.dim.equals(Gate.NETHER)) {
            for (PalettedContainer<BlockState> p : c.sections) if (p != null) p.count((b, i) -> n[kind(b).sort] += i);
            return Age.nether(n[FRESH], n[BUILT], n[RACK]);
        }
        int s = -c.minY >> 4;
        if (!c.dim.equals(Gate.WORLD) || c.minY > 0 || s >= c.sections.length || c.sections[s] == null) return Age.UNKNOWN;
        int deep = 0, flat = 0;
        for (int y = 5; y <= 7; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            BlockState b = c.sections[s].get(x, y, z);
            if (b.is(Blocks.DEEPSLATE)) deep++;
            else if (b.is(Blocks.STONE)) flat++;
        }
        Age a = Age.world(deep, flat, 0, 0);
        if (a.late()) return c.biome == Age.UNKNOWN ? a : c.biome;
        if (!a.old()) return a;
        for (int i = s + 1; i < Math.min(s + 8, c.sections.length); i++) if (c.sections[i] != null) c.sections[i].count((b, k) -> n[kind(b).sort] += k);
        return Age.world(deep, flat, n[MIXED], n[ROCK]);
    }

    private static int flags(Kind k, int dim) {
        int f = k.cell == Frames.AIR ? AIR : k.cell == Frames.CAVE ? CAVE : k.cell == Frames.OBSIDIAN || k.cell == Frames.PORTAL ? STONE : PLAIN;
        if (k.count >= 0 && (k.wild & dim) == 0) f |= ODD;
        if (k.count >= 0 && (k.wild & ~k.early & dim) != 0) f |= LATE;
        if (k.spot != null && (k.wild & dim) == 0) f |= SPOT;
        if (k.turned) f |= TURNED;
        if (k.log) f |= LOG;
        if (k.keep) f |= KEEP;
        if (k.upright || k.cell >= Sheet.OAK_LEAF) f |= TREE;
        return f;
    }

    private void cells(Copy c, int s, PalettedContainer<BlockState> p, Raw raw, Sheet sheet, boolean keep, int dim, List<int[]> trunks) {
        if (keep) sheet.open(s);
        int x0 = c.cx * 16, z0 = c.cz * 16, y0 = c.minY + s * 16;
        BlockState last = null;
        Kind k = null;
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, z = i >> 4 & 15, y = i >> 8;
            BlockState b = p.get(x, y, z);
            if (b != last) {
                last = b;
                k = kind(b);
            }
            if (keep && !k.upright && k.cell != 0) sheet.set(s, i, k.cell);
            if (k.count < 0 && k.cell == Frames.AIR) continue;
            if (k.spot != null && (k.wild & dim) == 0) raw.spot(k.spot, x0 + x, y0 + y, z0 + z);
            if (k.cell == Frames.OBSIDIAN) sheet.obsidian.add(new int[]{x0 + x, y0 + y, z0 + z});
            else if (k.cell == Frames.PORTAL) sheet.portals.add(new int[]{x0 + x, y0 + y, z0 + z});
            if (k.keep) {
                raw.leaves++;
                if (raw.leaves <= 4) raw.spot(Thing.LEAVES, x0 + x, y0 + y, z0 + z);
            }
            if (k.turned) {
                raw.turned.merge(k.id, 1, Integer::sum);
                raw.spot(Thing.TURNED, x0 + x, y0 + y, z0 + z);
            }
            if (k.log) sheet.logs.add(new Sheet.Log(x0 + x, y0 + y, z0 + z, k.id, k.tree, k.alongX));
            if (k.upright) trunks.add(new int[]{x, y0 + y, z});
        }
    }

    private static BlockState state(Copy c, int x, int y, int z) {
        int s = y - c.minY >> 4;
        if (s < 0 || s >= c.sections.length || c.sections[s] == null) return null;
        return c.sections[s].get(x, y - c.minY & 15, z);
    }
}
