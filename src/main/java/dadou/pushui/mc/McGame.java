package dadou.pushui.mc;

import com.mojang.logging.LogUtils;
import dadou.pushui.core.Dir;
import dadou.pushui.core.Game;
import meteordevelopment.meteorclient.mixininterface.IClientPlayerInteractionManager;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerActionResponseS2CPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.Deque;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 把流程要用的动作接到真的游戏上。走路、转头、用桶都走原版的操作。 */
public final class McGame implements Game {
    private static final Logger LOG = LogUtils.getLogger();
    /** 副手在背包里的编号。 */
    private static final int OFFHAND = PlayerInventory.OFF_HAND_SLOT;

    private final Module module;
    private final BlockPos.Mutable pos = new BlockPos.Mutable();
    private volatile int tick;
    private boolean keys, eating;
    /** 光环是不是我们打开的，完了要关回去。 */
    private boolean aura;

    public McGame(Module module) {
        this.module = module;
    }

    public void next() {
        tick++;
    }

    @Override
    public int tick() {
        return tick;
    }

    // ================================================================== 周围

    @Override
    public Cell at(int x, int y, int z) {
        if (!mc.world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return Cell.UNKNOWN;
        pos.set(x, y, z);
        BlockState s = mc.world.getBlockState(pos);
        if (s.isAir()) return Cell.AIR;
        FluidState f = s.getFluidState();
        if (s.isOf(Blocks.WATER)) return f.isStill() ? Cell.SOURCE : Cell.FLOW;
        if (!f.isEmpty()) return Cell.JUNK;
        return s.isFullCube(mc.world, pos) ? Cell.SOLID : Cell.JUNK;
    }

    @Override
    public boolean obsidian(int x, int y, int z) {
        BlockState s = mc.world.getBlockState(pos.set(x, y, z));
        return s.isOf(Blocks.OBSIDIAN) || s.isOf(Blocks.CRYING_OBSIDIAN);
    }

    /** 从开始刷怪到天亮把怪晒死。 */
    private static final int DUSK = 12800, DAWN = 23200;

    @Override
    public boolean dark() {
        return left() < 0 || mc.world.isThundering();
    }

    /** 离天黑还有多少刻。现在就是晚上的话是负的，离天亮还有多少刻。 */
    public int left() {
        int t = (int) Math.floorMod(mc.world.getTimeOfDay(), 24000L);
        return t >= DAWN ? 24000 - t + DUSK : t < DUSK ? DUSK - t : t - DAWN;
    }

    private LivingEntity mob;

    @Override
    public double danger() {
        double best = 1e9;
        mob = null;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof Monster) || !(e instanceof LivingEntity l) || !l.isAlive()) continue;
            // 没惹到的末影人和僵尸猪人不管
            if (e instanceof EndermanEntity n && !n.isAngry() || e instanceof ZombifiedPiglinEntity p && !p.isAttacking()) continue;
            if (Math.abs(e.getY() - mc.player.getY()) > 8) continue;
            double d = mc.player.distanceTo(e);
            if (d >= best) continue;
            best = d;
            mob = l;
        }
        return best;
    }

    @Override
    public double dangerX() {
        return mob == null ? x() : mob.getX();
    }

    @Override
    public double dangerZ() {
        return mob == null ? z() : mob.getZ();
    }

    /** 上一刻已经对准的那只。对准的角度要先发给服务器，下一刻再砍。 */
    private LivingEntity aimed;

    @Override
    public void hit() {
        LivingEntity m = mob, last = aimed;
        aimed = null;
        if (m == null || !m.isAlive()) return;
        Vec3d eye = mc.player.getEyePos();
        Vec3d at = new Vec3d(MathHelper.clamp(eye.x, m.getBoundingBox().minX, m.getBoundingBox().maxX),
            MathHelper.clamp(eye.y, m.getBoundingBox().minY, m.getBoundingBox().maxY),
            MathHelper.clamp(eye.z, m.getBoundingBox().minZ, m.getBoundingBox().maxZ));
        if (eye.distanceTo(at) > 2.9) return;
        Vec3d d = m.getBoundingBox().getCenter().subtract(eye);
        look((float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90, (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
        aimed = m;
        if (last != m || mc.player.getAttackCooldownProgress(0.5f) < 1) return;
        mc.interactionManager.attackEntity(mc.player, m);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    // ================================================================== 延迟：自己量，动一下桶到服务器回话隔了几刻

    private record Sent(int seq, int tick, long at) {
    }

    private final Deque<Sent> waiting = new ArrayDeque<>();
    private final int[] trips = new int[12];
    private volatile int trip, quietAt;
    private volatile long heard = System.currentTimeMillis();

    /** 发出去的包。可能不在主线程。 */
    public void sent(Packet<?> p) {
        int seq = p instanceof PlayerInteractItemC2SPacket i ? i.getSequence() : p instanceof PlayerInteractBlockC2SPacket b ? b.getSequence()
            : p instanceof PlayerActionC2SPacket a ? a.getSequence() : 0;
        if (seq <= 0) return;
        synchronized (waiting) {
            waiting.addLast(new Sent(seq, tick, System.currentTimeMillis()));
            while (waiting.size() > 200) waiting.removeFirst();
        }
    }

    public void received(Packet<?> p) {
        heard = System.currentTimeMillis();
        if (!(p instanceof PlayerActionResponseS2CPacket r)) return;
        synchronized (waiting) {
            while (!waiting.isEmpty() && waiting.peekFirst().seq <= r.sequence()) {
                Sent s = waiting.removeFirst();
                if (s.seq == r.sequence()) trips[trip++ % trips.length] = tick - s.tick;
            }
            quietAt = tick;
        }
    }

    @Override
    public int ping() {
        int most = 0;
        for (int t : trips) most = Math.max(most, t);
        if (trip < 3) { // 还没量到，先看服务器列表里的
            PlayerListEntry e = mc.getNetworkHandler() == null ? null : mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            most = Math.max(most, Math.max(4, e == null ? 6 : e.getLatency() / 50 + 1));
        }
        return MathHelper.clamp(most + 1, 2, 20);
    }

    @Override
    public int quiet() {
        synchronized (waiting) {
            return waiting.isEmpty() ? tick - quietAt : 0;
        }
    }

    @Override
    public int oldest() {
        synchronized (waiting) {
            return waiting.isEmpty() ? -1 : waiting.peekFirst().tick;
        }
    }

    @Override
    public boolean stuck() {
        if (mc.currentScreen instanceof HandledScreen) return true;
        long now = System.currentTimeMillis();
        if (now - heard > 2500) return true;
        synchronized (waiting) {
            // 有的插件会吞掉回话，等太久就不等了
            while (!waiting.isEmpty() && now - waiting.peekFirst().at > 3500) {
                waiting.removeFirst();
                quietAt = tick;
            }
            return !waiting.isEmpty() && now - waiting.peekFirst().at > 1500;
        }
    }

    // ================================================================== 自己

    @Override
    public double x() {
        return mc.player.getX();
    }

    @Override
    public double y() {
        return mc.player.getY();
    }

    @Override
    public double z() {
        return mc.player.getZ();
    }

    @Override
    public double vx() {
        return mc.player.getVelocity().x;
    }

    @Override
    public double vy() {
        return mc.player.getVelocity().y;
    }

    @Override
    public double vz() {
        return mc.player.getVelocity().z;
    }

    @Override
    public boolean ground() {
        return mc.player.isOnGround();
    }

    @Override
    public boolean wet() {
        return mc.player.isTouchingWater();
    }

    @Override
    public double health() {
        return mc.player.getHealth();
    }

    @Override
    public double shield() {
        return mc.player.getAbsorptionAmount();
    }

    @Override
    public float yaw() {
        return mc.player.getYaw();
    }

    @Override
    public float pitch() {
        return mc.player.getPitch();
    }

    @Override
    public boolean using() {
        return mc.player.isUsingItem();
    }

    // ================================================================== 背包

    @Override
    public Item item(int slot) {
        ItemStack s = mc.player.getInventory().getStack(slot);
        if (s.isEmpty()) return Item.NONE;
        if (s.isOf(Items.WATER_BUCKET)) return Item.WATER;
        if (s.isOf(Items.BUCKET)) return Item.EMPTY;
        if (s.isOf(Items.OBSIDIAN) || s.isOf(Items.CRYING_OBSIDIAN)) return Item.BLOCK;
        if (s.isOf(Items.ENCHANTED_GOLDEN_APPLE) || s.isOf(Items.GOLDEN_APPLE)) return Item.APPLE;
        if (s.isOf(Items.NETHERITE_PICKAXE) || s.isOf(Items.DIAMOND_PICKAXE)) return Item.PICK;
        return s.isIn(ItemTags.SWORDS) ? Item.SWORD : Item.OTHER;
    }

    @Override
    public int count(int slot) {
        return mc.player.getInventory().getStack(slot).getCount();
    }

    @Override
    public int hand() {
        return mc.player.getInventory().getSelectedSlot();
    }

    @Override
    public void hold(int slot) {
        mc.player.getInventory().setSelectedSlot(slot);
    }

    @Override
    public void swap(int slot, int hotbar) {
        mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, slot, hotbar, SlotActionType.SWAP, mc.player);
    }

    // ================================================================== 动手

    @Override
    public void look(float yaw, float pitch) {
        // 顺着现在的角度转过去，不要一下子多转一整圈
        float now = mc.player.getYaw();
        mc.player.setYaw(now + MathHelper.wrapDegrees(yaw - now));
        mc.player.setPitch(pitch);
    }

    /** 按下或松开一个键。开了「切换潜行」时按一下是切换，所以要看实际状态。 */
    private static void press(KeyBinding key, boolean want) {
        if (key.isPressed() == want) return;
        key.setPressed(want);
        if (key.isPressed() != want) key.setPressed(true);
    }

    @Override
    public void walk(Dir way, Dir fix, boolean sneak, boolean jump) {
        keys = true;
        Dir f = Dir.of(mc.player.getYaw());
        press(mc.options.forwardKey, way == f || fix == f);
        press(mc.options.backKey, way == f.back() || fix == f.back());
        press(mc.options.leftKey, way == f.left() || fix == f.left());
        press(mc.options.rightKey, way == f.right() || fix == f.right());
        press(mc.options.sneakKey, sneak);
        press(mc.options.jumpKey, jump);
    }

    @Override
    public void use() {
        ActionResult r = mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
        if (r.isAccepted()) mc.player.swingHand(Hand.MAIN_HAND);
    }

    @Override
    public void place(int x, int y, int z, Dir face, Way way) {
        BlockPos p = new BlockPos(x, y, z);
        if (way == Way.SIDE && face != null) {
            BlockPos from = p.add(-face.dx, 0, -face.dz);
            Vec3d hit = Vec3d.ofCenter(p).add(-face.dx * 0.5, 0, -face.dz * 0.5);
            hand(new BlockHitResult(hit, direction(face), from, false));
            return;
        }
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(p), Direction.UP, p, false);
        if (way == Way.SWAP) swapHand(hit);
        else hand(hit);
    }

    private static Direction direction(Dir d) {
        return switch (d) {
            case NORTH -> Direction.NORTH;
            case EAST -> Direction.EAST;
            case SOUTH -> Direction.SOUTH;
            case WEST -> Direction.WEST;
        };
    }

    private static void hand(BlockHitResult hit) {
        ActionResult r = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        if (r.isAccepted()) mc.player.swingHand(Hand.MAIN_HAND);
    }

    /** 先和副手对换，用副手放，再换回来。三步在同一刻做完，副手的东西不会真的离开。 */
    private static void swapHand(BlockHitResult hit) {
        PlayerInventory inv = mc.player.getInventory();
        ((IClientPlayerInteractionManager) mc.interactionManager).meteor$syncSelected();
        exchange(inv);
        mc.interactionManager.interactBlock(mc.player, Hand.OFF_HAND, hit);
        mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.OFF_HAND));
        exchange(inv);
    }

    private static void exchange(PlayerInventory inv) {
        int slot = inv.getSelectedSlot();
        ItemStack a = inv.getStack(slot), b = inv.getStack(OFFHAND);
        inv.setStack(slot, b);
        inv.setStack(OFFHAND, a);
        mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ORIGIN, Direction.DOWN));
    }

    @Override
    public void dig(int x, int y, int z) {
        BlockUtils.breakBlock(new BlockPos(x, y, z), true);
    }

    @Override
    public void eat(boolean on) {
        if (!on) {
            if (eating) press(mc.options.useKey, false);
            eating = false;
            return;
        }
        eating = true;
        press(mc.options.useKey, true);
        if (!mc.player.isUsingItem()) mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
    }

    @Override
    public void fight() {
        Module m = Modules.get().get("kill-aura");
        if (m == null || m.isActive()) return;
        m.toggle();
        aura = true;
    }

    @Override
    public void quit(String why) {
        // 自动重连会马上又连回来，先关掉
        Module m = Modules.get().get("auto-reconnect");
        boolean off = m != null && m.isActive();
        if (off) m.toggle();
        mc.getNetworkHandler().onDisconnect(new DisconnectS2CPacket(Text.literal("[铺水] " + why + (off ? "\n\n自动重连帮你关了，要用再打开" : ""))));
    }

    /** 收工：松开所有按键，把打开的光环关回去。 */
    public void release() {
        if (mc.options == null) return;
        if (eating) press(mc.options.useKey, false);
        eating = false;
        if (keys) {
            press(mc.options.forwardKey, false);
            press(mc.options.backKey, false);
            press(mc.options.leftKey, false);
            press(mc.options.rightKey, false);
            press(mc.options.sneakKey, false);
            press(mc.options.jumpKey, false);
        }
        keys = false;
        if (aura) {
            Module m = Modules.get().get("kill-aura");
            if (m != null && m.isActive()) m.toggle();
            aura = false;
        }
    }

    // ================================================================== 说话

    @Override
    public void say(String text) {
        module.info(Text.literal(text));
        log(text);
    }

    @Override
    public void warn(String text) {
        module.warning("%s", text);
        log(text);
    }

    @Override
    public void log(String text) {
        LOG.info("[铺水] {}", text);
    }
}
