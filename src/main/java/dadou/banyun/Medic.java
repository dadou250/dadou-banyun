package dadou.banyun;

import dadou.banyun.core.Work;
import dadou.banyun.flow.Session;
import dadou.banyun.hunt.Launch;
import dadou.banyun.hunt.Rescue;
import dadou.banyun.mc.Ground;
import dadou.banyun.mc.Lava;
import dadou.banyun.mc.Navigator;
import dadou.banyun.mc.Scout;
import dadou.banyun.mc.Server;
import dadou.banyun.mc.Walk;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 飞行自救里动手的那一半：看 navigator、关、开、找地方、走过去，还有写日志。想的那一半在 {@link Rescue}。 */
final class Medic implements Rescue.Hands {
    /** 这些功能让它停着，是在干正事，不是卡住。 */
    private static final Set<String> WORK = Set.of("InfinityMiner");
    /** 离这么远以内的怪才算在旁边。 */
    private static final double SIGHT = 48;
    /** 四周这么多个区块都到齐了，才能说它不该停。飞得比地形来得快的时候，它停下来等是对的。 */
    private static final int NEAR = 4;

    private final BanyunModule haul;
    private final BiConsumer<String, Boolean> say;
    private final BiConsumer<String, String> ring;
    private final Walk walk = new Walk();
    private final Lava lava = new Lava();

    private Navigator.See see;
    private Ground ground;
    private int wantX, wantZ;
    private List<int[]> avoid = List.of();
    private volatile Rescue.Found found;
    /** 最近看到的样子，卡住的时候一起写进日志。 */
    private final Deque<String> trail = new ArrayDeque<>();
    private String lastSeen = "";
    /** 真正要去的地方，和它现在写着的目的地。 */
    private int goalX, goalZ, seenX, seenZ;
    private long age;
    private boolean was, swapped;
    private long lastBeat;
    private double px, pz;
    private long pt;

    Medic(BanyunModule haul, BiConsumer<String, Boolean> say, BiConsumer<String, String> ring) {
        this.haul = haul;
        this.say = say;
        this.ring = ring;
    }

    // ------------------------------------------------------------------ 看

    @Override
    public Rescue.Look look() {
        see = Navigator.see();
        if (see == null || mc.player == null || mc.level == null) return null;
        boolean busy = mc.player.isDeadOrDying() || mc.player.isSpectator() || !Scout.dim().equals("the_nether") || Server.queueing() || see.why() == Navigator.Why.QUEUE || see.by().stream().anyMatch(WORK::contains) || haul.isActive() && haul.session().state() != Session.State.IDLE;
        String human = lacking(see);
        boolean fly = fly();
        // 这一趟是走路的话不归这里管
        return new Rescue.Look(see.on() && !see.walk(), see.paused(), see.by(), see.why().known(), human, see.phase().equals("REPLENISHING"), goalX, goalZ, swapped, see.quit(),
            mc.player.getX(), mc.player.getY(), mc.player.getZ(), fall(), mc.player.getHealth() + mc.player.getAbsorptionAmount(), mc.player.getAbsorptionAmount(), mc.player.hurtTime > 0, fly, fly && !mc.player.onGround(), mc.player.isInLava(), busy);
    }

    /** 少了要你来补的东西，说的是少什么；不少是空的。 */
    static String lacking(Navigator.See see) {
        String human = see.why().human() ? see.why().label : "";
        if (human.isEmpty() && !elytra()) human = "身上没有鞘翅";
        if (human.isEmpty() && count(Items.FIREWORK_ROCKET) == 0 && count(Items.ENDER_CHEST) == 0 && !boxes() && !see.phase().equals("REPLENISHING")) human = "没有烟花了";
        return human;
    }

    /** 它说在飞，四周的地形也都到齐了：这时候该一直往前走。 */
    private boolean fly() {
        if (!see.phase().equals("FLYING") || mc.player.isInLiquid()) return false;
        int cx = mc.player.getBlockX() >> 4, cz = mc.player.getBlockZ() >> 4;
        for (int a = -NEAR; a <= NEAR; a++) for (int b = -NEAR; b <= NEAR; b++) if (mc.level.getChunkSource().getChunkNow(cx + a, cz + b) == null) return false;
        return true;
    }

    /** 现在在做什么，写进受伤的那一行里。 */
    static String doing() {
        Navigator.See s = Navigator.see();
        if (s == null || !s.on()) return "没在用 navigator";
        return s.walk() ? "navigator 在走路" : switch (s.phase()) {
            case "REPLENISHING" -> "正在落地补烟花";
            case "FLYING" -> "正在飞";
            case "LIQUID" -> "正从水里或者岩浆里往外游";
            default -> "站着准备起飞";
        };
    }

    private static boolean elytra() {
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (s.is(Items.ELYTRA) && s.getMaxDamage() - s.getDamageValue() > 1) return true;
        }
        return false;
    }

    /** 身上有没有潜影盒。里面可能还有烟花，navigator 自己会去拿。 */
    private static boolean boxes() {
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++)
            if (mc.player.getInventory().getItem(i).getItem() instanceof BlockItem b && b.getBlock() instanceof ShulkerBoxBlock) return true;
        return false;
    }

    static int count(net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    /**
     * 每刻：盯着它要去哪。飞进死胡同的时候，它会悄悄把目的地换成旁边一个走得到的地方，过去以后说「到了」，然后关掉自己。
     * 换的时候路线的编号不变，你改目的地的话会变，靠这个分得出来。
     */
    private void aim() {
        long[] g = Navigator.goal();
        if (g == null || !Boolean.TRUE.equals(Navigator.on())) {
            was = false;
            return;
        }
        int x = (int) g[0], z = (int) g[1];
        boolean same = x == seenX && z == seenZ;
        if (was && !same && g[2] == age && Math.hypot(x - mc.player.getX(), z - mc.player.getZ()) < 200 && Math.hypot(goalX - mc.player.getX(), goalZ - mc.player.getZ()) > Rescue.FAR) {
            swapped = true;
            Diary.add("自救", "navigator 说这里飞不出去，自己把目的地从 " + goalX + ", " + goalZ + " 换成了旁边的 " + x + ", " + z);
        } else if (!was || !same) {
            goalX = x;
            goalZ = z;
            swapped = false;
        }
        was = true;
        seenX = x;
        seenZ = z;
        age = g[2];
    }

    /** 往下掉几格能落地。站着是 0，掉下去会死或者下面是岩浆是 -1。 */
    private static int fall() {
        if (mc.player.onGround()) return 0;
        double w = mc.player.getBbWidth() / 2 - 0.01;
        int y = mc.player.getBlockY(), best = Integer.MAX_VALUE;
        for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) {
            int x = (int) Math.floor(mc.player.getX() + a * w), z = (int) Math.floor(mc.player.getZ() + b * w);
            for (int k = 0; k < 40 && y - k > mc.level.getMinY(); k++) {
                int c = Ground.look(x, y - k, z);
                if ((c & Launch.HURT) != 0) return -1;
                if ((c & Launch.SOLID) == 0) continue;
                best = Math.min(best, k);
                break;
            }
        }
        // 每多一格半颗心，装备上的附魔能挡掉一些，留四颗心
        return best == Integer.MAX_VALUE || (best - 3) * soften() > mc.player.getHealth() - 8 ? -1 : Math.max(1, best);
    }

    /** 摔下去的伤害，装备上的附魔挡完以后还剩几成。保护每级挡 4%，摔落保护每级挡 12%，最多挡 80%。 */
    private static double soften() {
        try {
            var all = mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            var guard = all.getOrThrow(Enchantments.PROTECTION);
            var feather = all.getOrThrow(Enchantments.FEATHER_FALLING);
            int n = 0;
            for (EquipmentSlot s : EquipmentSlot.values()) if (s.isArmor()) {
                ItemStack i = mc.player.getItemBySlot(s);
                if (!i.isEmpty()) n += EnchantmentHelper.getItemEnchantmentLevel(guard, i) + 3 * EnchantmentHelper.getItemEnchantmentLevel(feather, i);
            }
            return 1 - Math.min(20, n) * 0.04;
        } catch (RuntimeException e) { // 查不到就当什么都没附
            return 1;
        }
    }

    /** 每刻：接着抄地形；蹭到细细的岩浆就往旁边挪。返回是不是正忙着挪，那时候先别想别的。 */
    boolean tick(long now) {
        aim();
        if (ground != null && ground.step()) {
            Ground g = ground;
            ground = null;
            search(g);
        }
        return lava.tick(see != null && see.on() && !see.walk() && Scout.dim().equals("the_nether"), goalX, goalZ);
    }

    /** 每秒：navigator 在飞的话，记下它说了什么；一分钟写一行。 */
    void note(long now) {
        if (see == null || mc.player == null || !see.on()) return;
        double x = mc.player.getX(), z = mc.player.getZ(), v = pt == 0 || now <= pt ? 0 : Math.hypot(x - px, z - pz) * 1000 / (now - pt);
        px = x;
        pz = z;
        pt = now;
        String s = see.phase() + "「" + see.status() + "」" + (see.paused() ? " 被 " + see.by() + " 暂停" : "");
        String line = String.format(Locale.ROOT, "%tT  %.1f, %.1f, %.1f  %.0f 格/秒  %s", now, x, mc.player.getY(), z, v, s);
        if (!s.equals(lastSeen)) {
            lastSeen = s;
            trail.add(line);
            if (trail.size() > 40) trail.poll();
        }
        if (now - lastBeat < 60_000) return;
        lastBeat = now;
        Diary.add("飞行", line + "  血 " + (int) mc.player.getHealth() + "  烟花 " + count(Items.FIREWORK_ROCKET) + "  还差 " + (int) Math.hypot(x - goalX, z - goalZ) + " 格");
    }

    // ------------------------------------------------------------------ 动 navigator

    @Override
    public void off() {
        Navigator.off();
    }

    @Override
    public void on(int x, int z) {
        Navigator.on(x, z);
    }

    @Override
    public void hold() {
        Navigator.hold();
    }

    @Override
    public void release() {
        Navigator.release();
    }

    @Override
    public List<String> free() {
        return Navigator.free();
    }

    // ------------------------------------------------------------------ 找地方

    @Override
    public void scan(int tx, int tz, List<int[]> bad) {
        found = null;
        wantX = tx;
        wantZ = tz;
        avoid = bad;
        ground = new Ground();
    }

    @Override
    public Rescue.Found found() {
        return found;
    }

    private void search(Ground g) {
        int x = mc.player.getBlockX(), y = (int) Math.floor(mc.player.getY() + 0.01), z = mc.player.getBlockZ(), tx = wantX, tz = wantZ, missing = g.missing();
        int deep = (int) Math.max(3, Math.min(12, mc.player.getHealth() - 8 + 3));
        List<Launch.Foe> foes = foes();
        List<int[]> bad = avoid;
        Work.run(() -> {
            try {
                found = Rescue.search(g.land(), x, y, z, tx, tz, foes, bad, deep, missing);
            } catch (RuntimeException e) {
                Diary.error("自救", "找地方的时候出错了", e);
                found = new Rescue.Found(List.of(), List.of(), "找地方的时候出错了：" + e);
            }
            return null;
        });
    }

    /** 附近不好惹的。 */
    private static List<Launch.Foe> foes() {
        List<Launch.Foe> l = new ArrayList<>();
        boolean gold = gold();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity v) || !v.isAlive() || e == mc.player || e.distanceTo(mc.player) > SIGHT + 24) continue;
            double far = reach(e.getType(), gold);
            if (far > 0) l.add(new Launch.Foe(e.getName().getString(), e.getX(), e.getY(), e.getZ(), far));
            else if (e instanceof Enemy) l.add(new Launch.Foe(e.getName().getString(), e.getX(), e.getY(), e.getZ(), 12));
        }
        return l;
    }

    /** 要离这种怪多远。0 是不用管，-1 是不认识。 */
    private static double reach(EntityType<?> t, boolean gold) {
        if (t == EntityTypes.PIGLIN) return gold ? 4 : 18;
        if (t == EntityTypes.PIGLIN_BRUTE) return 24;
        if (t == EntityTypes.HOGLIN || t == EntityTypes.ZOGLIN) return 18;
        if (t == EntityTypes.GHAST) return 20;
        if (t == EntityTypes.BLAZE) return 24;
        if (t == EntityTypes.WITHER_SKELETON || t == EntityTypes.SKELETON) return 16;
        if (t == EntityTypes.MAGMA_CUBE) return 12;
        if (t == EntityTypes.ENDERMAN) return 5;
        if (t == EntityTypes.ZOMBIFIED_PIGLIN) return 3;
        return t == EntityTypes.STRIDER ? 0 : -1;
    }

    /** 身上穿了一件金的，猪灵就不打你。 */
    private static boolean gold() {
        for (EquipmentSlot s : EquipmentSlot.values()) if (s.isArmor()) {
            String id = BuiltInRegistries.ITEM.getKey(mc.player.getItemBySlot(s).getItem()).getPath();
            if (id.startsWith("golden_")) return true;
        }
        return false;
    }

    @Override
    public String chased() {
        boolean gold = gold();
        Entity best = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity v) || !v.isAlive() || !(e instanceof Enemy) || e.distanceTo(mc.player) > 9) continue;
            if (reach(e.getType(), gold) < 6 && reach(e.getType(), gold) >= 0) continue;
            if (best == null || e.distanceTo(mc.player) < best.distanceTo(mc.player)) best = e;
        }
        return best == null ? "" : best.getName().getString();
    }

    // ------------------------------------------------------------------ 走

    @Override
    public void walk(Launch.Spot s, boolean dig) {
        walk.out(new BlockPos(s.x(), s.y(), s.z()), dig, s.drop());
    }

    @Override
    public boolean walking() {
        return walk.active();
    }

    @Override
    public void stop() {
        walk.restore();
        ground = null;
    }

    // ------------------------------------------------------------------ 说

    @Override
    public void log(String text) {
        Diary.add("自救", text);
    }

    @Override
    public void say(String text, boolean bad) {
        say.accept(text, bad);
    }

    @Override
    public void ring(String title, String text) {
        Diary.add("自救", "响手机：" + title + "　" + text);
        ring.accept(title, text);
    }

    /** 把这一刻能看到的全写下来，以后照着它就能知道当时怎么了。 */
    @Override
    public void report(String title) {
        StringBuilder b = new StringBuilder("==== ").append(title).append(" ====");
        if (mc.player == null || mc.level == null) {
            Diary.add("自救", b.append("（人不在游戏里）").toString());
            return;
        }
        Navigator.See s = Navigator.see();
        if (s != null) b.append("\n  navigator ").append(Navigator.version()).append("：").append(s.on() ? "开着" : "关着").append("，").append(s.phase()).append("，屏幕上写着「").append(s.status()).append("」")
            .append(s.paused() ? "，被 " + s.by() + " 暂停" : "").append(s.why().label.isEmpty() ? "" : "，" + s.why().label).append("\n  要去 ").append(goalX).append(", ").append(goalZ).append(s.x() == goalX && s.z() == goalZ ? "" : "，它自己改成了 " + s.x() + ", " + s.z()).append("\n  里面：").append(Navigator.detail());
        var p = mc.player;
        b.append(String.format(Locale.ROOT, "%n  人在 %.2f, %.2f, %.2f，%s，%s，速度 %.2f %.2f %.2f，血 %.0f + %.0f，饱食 %d", p.getX(), p.getY(), p.getZ(), p.onGround() ? "站在地上" : "在空中，往下 " + fall() + " 格", p.isFallFlying() ? "滑翔中" : "没在滑翔",
            p.getDeltaMovement().x, p.getDeltaMovement().y, p.getDeltaMovement().z, p.getHealth(), p.getAbsorptionAmount(), p.getFoodData().getFoodLevel()));
        ItemStack e = p.getItemBySlot(EquipmentSlot.CHEST);
        b.append(String.format(Locale.ROOT, "，摔落伤害剩 %.0f%%", soften() * 100)).append("\n  胸前 ").append(e.isEmpty() ? "空" : e.getHoverName().getString() + (e.isDamageableItem() ? " 还剩 " + (e.getMaxDamage() - e.getDamageValue()) : "")).append("，烟花 ").append(count(Items.FIREWORK_ROCKET)).append("，图腾 ").append(count(Items.TOTEM_OF_UNDYING))
            .append("，末影箱 ").append(count(Items.ENDER_CHEST)).append("，手上 ").append(p.getMainHandItem().isEmpty() ? "空" : p.getMainHandItem().getHoverName().getString()).append("，金装 ").append(gold() ? "有" : "没有");
        if (!p.getActiveEffects().isEmpty()) b.append("，效果 ").append(p.getActiveEffects().stream().map(MobEffectInstance::getDescriptionId).toList());
        PlayerInfo me = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(p.getUUID());
        b.append("\n  延迟 ").append(me == null ? "?" : me.getLatency()).append(" 毫秒，画面 ").append(mc.getFps()).append(" 帧，视距 ").append(mc.options.getEffectiveRenderDistance()).append("，界面 ").append(mc.gui.screen() == null ? "没开" : mc.gui.screen().getClass().getSimpleName());
        List<Entity> near = new ArrayList<>();
        for (Entity o : mc.level.entitiesForRendering()) if (o != p && o instanceof LivingEntity && o.distanceTo(p) <= 32) near.add(o);
        near.sort(Comparator.comparingDouble(o -> o.distanceTo(p)));
        b.append("\n  32 格内的生物：");
        if (near.isEmpty()) b.append("没有");
        for (int i = 0; i < Math.min(12, near.size()); i++) {
            Entity o = near.get(i);
            b.append(i == 0 ? "" : "，").append(o instanceof Player ? "玩家" : o.getName().getString()).append(String.format(Locale.ROOT, " %.0f 格(%+.0f %+.0f %+.0f)", o.distanceTo(p), o.getX() - p.getX(), o.getY() - p.getY(), o.getZ() - p.getZ()));
        }
        if (near.size() > 12) b.append(" 等 ").append(near.size()).append(" 只");
        if (!trail.isEmpty()) {
            b.append("\n  之前它说过：");
            for (String t : trail) b.append("\n    ").append(t);
        }
        map(b);
        Diary.add("自救", b.toString());
    }

    /** 周围的方块画成字：# 实心 . 空 ! 烫 v 藤 @ 人。从脚下一层画到头上三层。 */
    private static void map(StringBuilder b) {
        int x = mc.player.getBlockX(), y = (int) Math.floor(mc.player.getY() + 0.01), z = mc.player.getBlockZ(), r = 8;
        b.append("\n  周围（上面是北，一格一个字：# 实心，. 空，! 岩浆或火，v 藤，@ 人）");
        b.append("\n    ");
        for (int e = -1; e <= 4; e++) b.append(String.format(Locale.ROOT, "%-" + (2 * r + 4) + "s", "y=" + (y + e)));
        for (int c = z - r; c <= z + r; c++) {
            b.append("\n    ");
            for (int e = -1; e <= 4; e++) {
                for (int a = x - r; a <= x + r; a++) {
                    int v = Ground.look(a, y + e, c);
                    b.append(a == x && c == z && (e == 0 || e == 1) ? '@' : (v & Launch.VOID) != 0 ? '?' : (v & Launch.HURT) != 0 ? '!' : (v & Launch.SOLID) != 0 ? '#' : (v & Launch.CLING) != 0 ? 'v' : '.');
                }
                b.append("   ");
            }
        }
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        List<String> foot = new ArrayList<>();
        for (int e = -1; e <= 3; e++) foot.add(BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(q.set(x, y + e, z)).getBlock()).getPath());
        b.append("\n  从脚下往上：").append(String.join("、", foot));
    }

    void clear() {
        lava.stop();
        trail.clear();
        lastSeen = "";
        pt = 0;
        ground = null;
        found = null;
    }
}
