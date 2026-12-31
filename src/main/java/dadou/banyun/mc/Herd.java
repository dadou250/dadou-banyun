package dadou.banyun.mc;

import dadou.banyun.hunt.Beast;
import dadou.banyun.hunt.Finder;
import dadou.banyun.hunt.Land;
import dadou.banyun.hunt.Thing;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 看活物和摆设：不该在这儿的动物、挂名牌的、有主人的、拿着好装备的怪，还有展示框、盔甲架这些。 */
public final class Herd {
    private final Finder finder;
    private final Owners owners = new Owners();
    /** 每个区块里的摆设，见过的最多有几个。东西是一批一批出来的，刚看到时数不全。 */
    private final Map<Long, Map<Thing, Integer>> decor = new HashMap<>();
    /** 眼前那些不一般的活物，和说它哪里不一般的那句话。 */
    private final Map<Mob, String> odd = new LinkedHashMap<>();
    private String dim = "";

    public Herd(Finder finder) {
        this.finder = finder;
    }

    public void clear() {
        decor.clear();
        odd.clear();
    }

    public Map<Mob, String> odd() {
        return odd;
    }

    /**
     * 每秒一次。
     *
     * @param mine 这个编号是不是自己人的
     */
    public void look(String d, Predicate<UUID> mine, boolean ask, long now) {
        if (!d.equals(dim)) {
            dim = d;
            decor.clear();
        }
        Map<Long, Map<Thing, Integer>> seen = new HashMap<>();
        Map<String, Integer> kinds = new HashMap<>();
        Map<Long, int[]> at = new HashMap<>();
        odd.clear();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof Player) continue;
            String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
            int x = e.getBlockX(), y = e.getBlockY(), z = e.getBlockZ();
            long c = (long) (x >> 4) << 32 | z >> 4 & 0xFFFFFFFFL;
            Thing t = still(e, type);
            if (t != null) {
                seen.computeIfAbsent(c, k -> new EnumMap<>(Thing.class)).merge(t, 1, Integer::sum);
                at.putIfAbsent(c, new int[]{x, y, z});
            }
            if (!(e instanceof Mob m)) continue;
            if (Beast.farm(type)) {
                kinds.merge(type + "@" + c, 1, Integer::sum);
                at.putIfAbsent(c, new int[]{x, y, z});
            }
            one(d, m, type, x, y, z, mine, ask, now);
        }
        kinds.forEach((k, n) -> {
            int over = Beast.penned(n);
            if (over > 0) seen.computeIfAbsent(Long.parseLong(k.substring(k.indexOf('@') + 1)), q -> new EnumMap<>(Thing.class)).merge(Thing.PENNED, over, Integer::sum);
        });
        seen.forEach((c, has) -> count(d, c, has, at.get(c), now));
    }

    private void count(String d, long c, Map<Thing, Integer> has, int[] p, long now) {
        int cx = (int) (c >> 32), cz = (int) c;
        // 天然建筑里本来就有的扣掉
        boolean town = finder.lands.in(d, cx, cz, Land.VILLAGE) || finder.lands.in(d, cx, cz, Land.OLD_VILLAGE);
        if (town) {
            less(has, Thing.VILLAGER, 8);
            less(has, Thing.STAND, 2);
            less(has, Thing.PENNED, 8);
        }
        if (finder.lands.in(d, cx, cz, Land.END_CITY)) less(has, Thing.FRAME, 1);
        if (has.isEmpty()) return;
        Map<Thing, Integer> old = decor.computeIfAbsent(c, k -> new EnumMap<>(Thing.class));
        boolean more = false;
        for (var e : has.entrySet()) if (e.getValue() > old.getOrDefault(e.getKey(), 0)) {
            old.put(e.getKey(), e.getValue());
            more = true;
        }
        if (more) finder.decor(d, cx, cz, p[0], p[1], p[2], old, now);
    }

    private static void less(Map<Thing, Integer> has, Thing t, int n) {
        int v = has.getOrDefault(t, 0) - n;
        if (v > 0) has.put(t, v);
        else has.remove(t);
    }

    /** 摆着不动的东西算哪一样。 */
    private static Thing still(Entity e, String type) {
        if (e instanceof ItemFrame f) return f.hasFramedMap() ? Thing.MAP : Thing.FRAME;
        if (type.endsWith("_chest_boat") || type.endsWith("_chest_raft")) return Thing.CART;
        return switch (type) {
            case "armor_stand" -> Thing.STAND;
            case "painting" -> Thing.PAINTING;
            case "hopper_minecart", "furnace_minecart", "command_block_minecart" -> Thing.CART;
            case "villager" -> Thing.VILLAGER;
            default -> null;
        };
    }

    private void say(String d, Mob m, String id, int x, int y, int z, Thing t, String text, long now) {
        if (finder.animal(d, id, x, y, z, t, text, now) != null) odd.put(m, text);
    }

    private void one(String d, Mob m, String type, int x, int y, int z, Predicate<UUID> mine, boolean ask, long now) {
        UUID owner = owner(m);
        if (owner != null && mine.test(owner)) return;
        String name = Beast.title(type, m.getType().getDescription().getString()), id = m.getUUID().toString();
        String tag = m.hasCustomName() && m.getCustomName() != null ? m.getCustomName().getString().strip() : "";
        if (owner != null || tame(m)) {
            String who = owner == null ? null : owners.name(owner, ask);
            say(d, m, id, x, y, z, Thing.TAMED, name + (tag.isEmpty() ? "" : "「" + tag + "」") + (owner == null ? "，被人驯服过" : who != null ? "，主人是 " + who : "，有主人，名字还没查到") + (m instanceof AbstractChestedHorse h && h.hasChest() ? "，还背着箱子" : ""), now);
            return;
        }
        if (!tag.isEmpty()) {
            say(d, m, id, x, y, z, Thing.NAMED, name + "，名牌上写着「" + tag + "」", now);
            return;
        }
        if (m instanceof AbstractChestedHorse h && h.hasChest()) {
            say(d, m, id, x, y, z, Thing.LOADED, name + "，背着箱子", now);
            return;
        }
        List<String> worn = new ArrayList<>();
        ItemStack best = ItemStack.EMPTY;
        for (EquipmentSlot s : EquipmentSlot.VALUES) {
            ItemStack i = m.getItemBySlot(s);
            if (!i.isEmpty()) worn.add(item(i));
        }
        String gear = Beast.gear(worn);
        // 试炼密室里的怪，自己就会带着钻石剑、钻石甲出来
        if (gear != null && !(gear.startsWith("diamond_") && finder.lands.in(d, x >> 4, z >> 4, Land.TRIAL))) {
            for (EquipmentSlot s : EquipmentSlot.VALUES) if (item(m.getItemBySlot(s)).equals(gear)) best = m.getItemBySlot(s);
            say(d, m, id, x, y, z, Thing.GEARED, name + "，身上有" + best.getHoverName().getString(), now);
            return;
        }
        if (Beast.stray(d, type)) {
            say(d, m, id, x, y, z, Thing.STRAY, name + (type.equals("zombified_piglin") ? "，附近多半有亮着的下界门" : "，不是这个世界的"), now);
            return;
        }
        if (Beast.pumpkin(item(m.getItemBySlot(EquipmentSlot.HEAD)))) say(d, m, id, x, y, z, Thing.PUMPKIN, name + "，戴着南瓜头。只有万圣节那天生成的才会戴，那天有人来过", now);
    }

    private static String item(ItemStack i) {
        return i.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(i.getItem()).getPath();
    }

    private static boolean tame(LivingEntity e) {
        return e instanceof TamableAnimal t && t.isTame() || e instanceof AbstractHorse h && h.isTamed();
    }

    private static UUID owner(LivingEntity e) {
        EntityReference<LivingEntity> r = e instanceof TamableAnimal t ? t.getOwnerReference() : e instanceof AbstractHorse h ? h.getOwnerReference() : null;
        return r == null ? null : r.getUUID();
    }
}
