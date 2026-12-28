package dadou.banyun.mc;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Clock;
import dadou.banyun.core.PearlSim;
import dadou.banyun.core.Pos;
import dadou.banyun.core.ThrowPlanner;
import dadou.banyun.core.Work;
import dadou.banyun.flow.Game;
import dadou.banyun.flow.Ui;
import meteordevelopment.meteorclient.pathing.BaritoneUtils;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.world.TickRate;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 把流程要的每个动作，变成真的走路、看、点、扔。 */
public final class McGame implements Game {
    /** 看机关里的珍珠最远能信多远。再远服务器可能不发实体。 */
    private static final double SEE = 28;

    private final Ui ui;
    /** 另一个号的名字。珍珠号用它认出“这颗珍珠是搬运号扔的”。 */
    private final Supplier<String> partner;
    private final Runnable trustedChanged;
    private final Body body = new Body();
    private Walk walk;

    /** 开箱时不弹界面，这样你随时能打开面板点暂停。 */
    public boolean silent = true;
    /** 水柱浅也照扔：试扔时把水底当成碰不到的。 */
    public boolean soft;

    private int synced = -1;
    private boolean expecting;
    /** 刚点了箱子就被暂停：箱子要是晚一步才打开，悄悄关掉，不弹出来。还剩几刻。 */
    private int late;
    private boolean closing;
    private boolean clicking;
    private Hand hand;

    public McGame(Ui ui, Supplier<String> partner, Runnable trustedChanged) {
        this.ui = ui;
        this.partner = partner;
        this.trustedChanged = trustedChanged;
    }

    // ------------------------------------------------------------------ 从事件里知道的事

    /** 服务器把某个容器的整页内容发过来了。 */
    public void synced(int containerId) {
        if (containerId != 0) synced = containerId; // 0 是自己的背包
    }

    /** 要不要拦下这个界面。只拦我们自己开的容器，以及关掉它时顺带关掉你面板的那一下。 */
    public boolean blockScreen(Screen screen) {
        if (!silent || mc.player == null) return false;
        // 界面真的显示着的时候要让它正常关掉
        if (screen == null) return closing && !(mc.gui.screen() instanceof AbstractContainerScreen<?>);
        return (expecting || late > 0) && mc.player.containerMenu != mc.player.inventoryMenu;
    }

    /** 按服务器的报时算它跑得多快。 */
    public final Clock clock = new Clock();

    /** 每刻一次，不管有没有在运行。 */
    public void tick() {
        feel();
        if (late <= 0) return;
        late--;
        if (mc.player == null || expecting || mc.player.containerMenu == mc.player.inventoryMenu) return;
        late = 0;
        closeMenu();
    }

    // ------------------------------------------------------------------ 看着发出去的包

    /** 正在出手的珍珠只准用这个角度扔。不在出手就是 null。 */
    private float[] shot;
    /** 出手时角度被改了，拦下来了。 */
    private boolean spoiled;
    /** 搬运号正在跑：手里的珍珠只准由流程扔出去。 */
    public boolean guarding;
    private long scolded;

    /** 有一个包要发给服务器了。返回 true 就拦下来：珍珠只能由流程、用验过的角度扔出去。 */
    public boolean stop(Packet<?> p) {
        if (p instanceof ServerboundUseItemPacket u && shot != null) {
            if (Body.near(u.yRot(), u.xRot(), shot[0], shot[1])) return false;
            spoiled = true;
            return true;
        }
        return (p instanceof ServerboundUseItemPacket || p instanceof ServerboundUseItemOnPacket) && !clicking && hands();
    }

    /** 手里拿着珍珠时，自动吃东西、快速使用、手滑右键都会把它乱扔出去。返回 true 就是不许用。 */
    public boolean hands() {
        if (!guarding || shot != null || mc.player == null || mc.player.getMainHandItem().getItem() != Items.ENDER_PEARL) return false;
        long now = System.currentTimeMillis();
        if (now - scolded > 3000) ui.warn("刚才有别的功能（或者右键）想用手里的珍珠，拦下来了。珍珠只能由插件来扔");
        scolded = now;
        return true;
    }

    /** 这一下是不是插件自己点的。 */
    public boolean clicking() {
        return clicking;
    }

    /** 流程正在出手扔珍珠，这一下不许拦。 */
    public boolean shooting() {
        return shot != null;
    }

    // ------------------------------------------------------------------ 自己的状态

    @Override
    public String missing() {
        return BaritoneUtils.IS_AVAILABLE ? null : "没找到 Baritone 寻路。把 baritone-fabric 26.3 的 jar 也放进 mods 文件夹，重启游戏";
    }

    @Override
    public String risk() {
        return Rusher.quits() ? "RusherHack 的 AutoDisconnect 开着，血量低会自动退出。搬运号每趟都要自杀，多半会被它踢下线。先在搬运号上关掉它（已经关了就再点一次开始）" : null;
    }

    @Override
    public boolean ready() {
        return mc.player != null && mc.level != null && mc.gameMode != null && mc.getConnection() != null && there(mc.player.blockPosition());
    }

    @Override
    public boolean alive() {
        return mc.player == null || mc.player.isAlive() && !mc.player.isDeadOrDying();
    }

    @Override
    public boolean lagging() {
        return ready() && TickRate.INSTANCE.getTimeSinceLastTick() > 4;
    }

    @Override
    public double pace() {
        double v = clock.speed(System.nanoTime());
        if (v < 0) { // 自己还没数出来，先用 Meteor 的
            float t = TickRate.INSTANCE.getTickRate();
            v = t > 0 ? t / 20 : 1;
        }
        return Math.max(0.1, Math.min(1, v));
    }

    @Override
    public boolean still() {
        return Body.still();
    }

    @Override
    public String dim() {
        return mc.level == null ? "" : mc.level.dimension().identifier().toString();
    }

    @Override
    public double x() {
        return mc.player == null ? 0 : mc.player.getX();
    }

    @Override
    public double y() {
        return mc.player == null ? 0 : mc.player.getY();
    }

    @Override
    public double z() {
        return mc.player == null ? 0 : mc.player.getZ();
    }

    public static Kind kind(ItemStack s) {
        if (s.isEmpty()) return Kind.EMPTY;
        if (s.getItem() == Items.ENDER_PEARL) return Kind.PEARL;
        return s.getItem() instanceof BlockItem b && b.getBlock() instanceof ShulkerBoxBlock ? Kind.BOX : Kind.OTHER;
    }

    @Override
    public Bag bag() {
        int[] n = new int[Kind.values().length];
        for (int i = 0; i < 36; i++) n[kind(mc.player.getInventory().getItem(i)).ordinal()]++;
        int gear = 0;
        for (EquipmentSlot s : GEAR) if (!mc.player.getItemBySlot(s).isEmpty()) gear++;
        return new Bag(n[Kind.BOX.ordinal()], n[Kind.EMPTY.ordinal()], n[Kind.OTHER.ordinal()], n[Kind.PEARL.ordinal()], gear, mc.player.containerMenu.getCarried().isEmpty());
    }

    private static final EquipmentSlot[] GEAR = {EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** 上面五个位置在背包界面里的格子编号，顺序一致。 */
    private static final int[] GEAR_SLOTS = {45, 5, 6, 7, 8};

    // ------------------------------------------------------------------ 简单动作

    @Override
    public void command(String text) {
        mc.player.connection.sendCommand(text);
    }

    @Override
    public void respawn() {
        if (mc.player != null) mc.player.respawn();
    }

    @Override
    public boolean takeOffOne() {
        if (mc.player.containerMenu != mc.player.inventoryMenu) {
            closeMenu();
            return true;
        }
        if (bag().empty() == 0) return false;
        for (int i = 0; i < GEAR.length; i++)
            if (!mc.player.getItemBySlot(GEAR[i]).isEmpty()) {
                click(mc.player.inventoryMenu, GEAR_SLOTS[i], 0, ContainerInput.QUICK_MOVE);
                return true;
            }
        return true;
    }

    @Override
    public void idle() {
        if (mc.getConnection() != null) mc.getConnection().send(new ServerboundPunchPacket());
    }

    @Override
    public void guard() {
        if (mc.player.onGround()) body.move(false, false, false, true);
    }

    @Override
    public void halt() {
        if (hand != null && hand.open()) hand.close();
        hand = null;
        expecting = false;
        rest();
    }

    /** 不走了：停寻路、松按键。 */
    private void rest() {
        if (walk != null) walk.restore();
        body.release();
    }

    private Walk walk() {
        if (walk == null) walk = new Walk();
        return walk;
    }

    private static void click(AbstractContainerMenu m, int slot, int button, ContainerInput how) {
        mc.gameMode.handleContainerInput(m.containerId, slot, button, how, mc.player);
    }

    private void closeMenu() {
        closing = true;
        try {
            mc.player.closeContainer();
        } finally {
            closing = false;
        }
    }

    private void use(BlockHitResult h) {
        clicking = true;
        try {
            InteractionResult r = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, h);
            if (swings(r)) mc.player.swing(InteractionHand.MAIN_HAND, mc.player.getMainHandItem().getInteractAnimation(), false);
        } finally {
            clicking = false;
        }
    }

    /** 这一下要不要挥手。和原版按右键时一样：只有结果写明「客户端自己挥」才挥。 */
    private static boolean swings(InteractionResult r) {
        return r instanceof InteractionResult.Success s && s.swingSource() == InteractionResult.SwingSource.PREDICTED;
    }

    // ------------------------------------------------------------------ 已经打开的容器

    private final class Hand implements Box {
        private final AbstractContainerMenu menu;

        Hand(AbstractContainerMenu menu) {
            this.menu = menu;
        }

        @Override
        public boolean open() {
            return mc.player != null && mc.player.containerMenu == menu;
        }

        @Override
        public int size() {
            return menu.slots.size() - 36;
        }

        @Override
        public Kind at(int slot) {
            return kind(menu.getSlot(slot).getItem());
        }

        @Override
        public int count(int slot) {
            return menu.getSlot(slot).getItem().getCount();
        }

        @Override
        public void shift(int slot) {
            click(menu, slot, 0, ContainerInput.QUICK_MOVE);
        }

        @Override
        public void left(int slot) {
            click(menu, slot, 0, ContainerInput.PICKUP);
        }

        @Override
        public void right(int slot) {
            click(menu, slot, 1, ContainerInput.PICKUP);
        }

        @Override
        public boolean handEmpty() {
            return menu.getCarried().isEmpty();
        }

        @Override
        public void close() {
            if (open()) closeMenu();
        }

        @Override
        public boolean glow(int slot) {
            return menu.getSlot(slot).getItem().getItem() == Items.GLOWSTONE;
        }
    }

    // ------------------------------------------------------------------ 要花时间的动作

    private abstract class Act implements Job {
        private State state = State.RUNNING;
        private String why = "";
        /** 总共用了多少刻。 */
        int all;
        final int limit;

        Act(int limit) {
            this.limit = limit;
        }

        @Override
        public final State poll() {
            if (state != State.RUNNING) return state;
            if (++all > limit) fail("用了太久还没做完");
            else step();
            return state;
        }

        @Override
        public final String why() {
            return why;
        }

        @Override
        public void cancel() {
            if (state == State.RUNNING) {
                state = State.FAILED;
                why = "被取消";
                rest();
            }
        }

        abstract void step();

        private int bent;

        /** 站直了没有。蹲着看过去的角度不一样，还容易把手里的东西放出去，所以要点方块前先站起来。 */
        final boolean upright() {
            if (mc.player.getEyeHeight() > 1.5 || ++bent > 20) return true;
            body.stand();
            return false;
        }

        final void ok() {
            state = State.OK;
            rest();
        }

        final void fail(String w) {
            state = State.FAILED;
            why = w;
            rest();
        }
    }

    /** 走一段路。走不动、太久没到都会停下，到没到由外面再看。 */
    private final class Trip {
        private final List<BlockPos> cells;
        private int t;
        private int rest;
        private int stuck;
        private int nudge;
        private Vec3 last = Vec3.ZERO;
        /** 站在现在这里就够用了，不用再一点一点挪到格子正中间。 */
        private final BooleanSupplier enough;

        Trip(List<BlockPos> cells) {
            this(cells, () -> false);
        }

        Trip(List<BlockPos> cells, BooleanSupplier enough) {
            this.cells = cells;
            this.enough = enough;
            walk().to(cells);
        }

        Trip(BlockPos around, int range) {
            cells = List.of();
            enough = () -> true;
            walk().near(around, range);
        }

        /** 走完了（不管到没到）返回 true。 */
        boolean done() {
            t++;
            if (walk().active()) {
                rest = 0;
                Vec3 p = mc.player.position();
                if (t % 20 == 0) {
                    stuck = p.distanceToSqr(last) < 0.2 ? stuck + 1 : 0;
                    last = p;
                }
                if (stuck >= 12 || t > 20 * 100) walk().stop();
                return false;
            }
            if (t < 3) return false;
            walk().stop();
            if (enough.getAsBoolean()) {
                if (nudge > 0) body.release();
                return Body.slow() || ++rest > 40;
            }
            if (centering()) return false;
            return Body.still() && ++rest >= 2 || ++rest > 40;
        }

        /** Baritone 踏进格子就算到了，不一定站在中间。挪到中间，之前算好的“从这一格点得到”才作数。 */
        private boolean centering() {
            BlockPos c = cell();
            if (nudge < 50 && cells.contains(c) && mc.player.onGround()) {
                Vec3 p = mc.player.position(), v = mc.player.getDeltaMovement();
                double tx = c.getX() + 0.5, tz = c.getZ() + 0.5;
                if (Math.hypot(tx - p.x - v.x * 2.2, tz - p.z - v.z * 2.2) > MIDDLE) {
                    nudge++;
                    Body.turn(Body.roundYaw(ThrowPlanner.yaw(p.x, p.z, tx, tz)), Body.roundPitch(30));
                    body.move(true, false, false, true);
                    return true;
                }
            }
            if (nudge > 0) body.release();
            return false;
        }
    }

    /** 离格子正中间多近算站好了。 */
    private static final double MIDDLE = 0.12;

    /**
     * 瞄准一个方块：先算好要转到的角度，每刻都重新摆一遍，等服务器真的收到了这个角度，才算瞄好。
     *
     * 准星用自己算好的角度去看，不看游戏里现在的视角。有的功能每刻都会把视角拧回去（比如 Singularity 的 No Rotate），
     * 那时服务器收到的角度其实是对的，只看视角就会以为没对准，白白换好多个位置。
     */
    private final class Aim {
        private float yaw, pitch;
        private int held;
        private int bowed;
        private boolean nudge;
        int misses;
        /** 角度摆好了，服务器却一直收不到的次数。换位置没有用。 */
        int unsent;

        /** 角度已经摆好，正等着服务器收到。 */
        boolean holding() {
            return held > 0;
        }

        /**
         * 瞄好了返回准星点到的面，还没好返回 null。
         *
         * @param at 要瞄的点。角度已经摆好的时候用不到，可以是 null
         */
        BlockHitResult on(Vec3 at, List<BlockPos> targets) {
            body.stand();
            Vec3 eye = mc.player.getEyePosition();
            if (held == 0) {
                double[] a = Body.angles(eye, at);
                yaw = Body.roundYaw(a[0]) + (nudge ? (float) Body.step() : 0);
                pitch = Body.roundPitch(a[1]);
            }
            Body.turn(yaw, pitch);
            if (mc.player.isShiftKeyDown()) {
                held = 0;
                if (++bowed % 5 == 0) misses++;
                return null;
            }
            // 人还在滑、方块变了，只要这个角度看过去还是它就行
            BlockHitResult h = Body.ray(eye, yaw, pitch);
            if (h.getType() != HitResult.Type.BLOCK || !targets.contains(h.getBlockPos())) {
                misses++;
                held = 0;
                return null;
            }
            if (++held < 2) return null;
            if (!Body.known(yaw, pitch)) {
                // 角度没变过的话原版不会再发一次。等一秒还没收到，就偏一格重新摆，逼它发
                if (held > 20) {
                    unsent++;
                    nudge = !nudge;
                    held = 0;
                }
                return null;
            }
            held = 0;
            nudge = false;
            return h;
        }

        /** 该放弃了就返回理由。 */
        String lost() {
            return unsent >= 3 ? "有别的功能在改发给服务器的视角，瞄不准。把 KillAura、Rotation 这类会转头的功能关掉再继续" : null;
        }

        void reset() {
            held = 0;
        }
    }

    // ------------------------------------------------------------------ 开容器

    private final class OpenAct extends Act implements Open {
        private final List<BlockPos> targets;
        private final boolean chest;
        /** 接下来还要开的箱子。 */
        private final List<BlockPos[]> soon;
        private final Set<BlockPos> tried = new HashSet<>();
        private final Aim aim = new Aim();
        private Trip trip;
        private Space.Scan scan;
        private int trips;
        private int clicks;
        private int wait;
        private boolean asked;
        private Hand box;

        OpenAct(List<BlockPos> targets, boolean chest, List<BlockPos[]> soon) {
            super(20 * 240);
            this.targets = targets;
            this.chest = chest;
            this.soon = soon;
        }

        /** 从现在的位置直接能点到的那个点，点不到返回 null。 */
        private Vec3 reach() {
            Vec3 eye = mc.player.getEyePosition();
            for (BlockPos p : targets) {
                Vec3 at = Body.target(eye, p);
                if (at != null) return at;
            }
            return null;
        }

        @Override
        public Box box() {
            return box;
        }

        @Override
        public void cancel() {
            if (asked && box == null) late = 40;
            super.cancel();
            expecting = false;
            if (box != null) {
                box.close();
                if (hand == box) hand = null;
            }
        }

        @Override
        void step() {
            if (asked) {
                waiting();
                return;
            }
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            if (scan != null) {
                search();
                return;
            }
            if (missing() != null) {
                giveUp(missing());
                return;
            }
            for (BlockPos p : targets)
                if (!there(p)) {
                    if (++trips > 3) giveUp("那边的区块一直没加载，走不过去");
                    else trip = new Trip(p, 4);
                    return;
                }
            String bad = broken();
            if (bad != null) {
                giveUp(bad);
                return;
            }
            if (!upright()) return;
            // 能从现在的位置直接点就不走路
            Vec3 at = null;
            if (!aim.holding()) {
                if (!tried.contains(cell()) && Body.slow()) at = reach();
                if (at == null) {
                    if (!Body.slow() && all < 40) return;
                    scan = new Space.Scan(targets, tried, null, soon);
                    search();
                    return;
                }
            }
            int before = aim.misses;
            BlockHitResult h = aim.on(at, targets);
            if (h == null) {
                if (aim.lost() != null) giveUp(aim.lost());
                else if (aim.misses > 12) giveUp("准星对不准它");
                else if (aim.misses > before && aim.misses % 4 == 0) tried.add(cell());
                return;
            }
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                closeMenu();
                return;
            }
            synced = -1;
            late = 0;
            expecting = true;
            asked = true;
            wait = 0;
            use(h);
        }

        /** 找能打开它的位置，找到了就走过去。 */
        private void search() {
            if (!scan.step()) return;
            List<BlockPos> cells = scan.cells();
            BlockPos pick = scan.pick();
            scan = null;
            if (cells.isEmpty()) giveUp("旁边没有能站的位置，或者被别的方块挡住了");
            else if (++trips > 3) giveUp("走不过去，路可能被挡住了");
            // 第一次去最划算的那一格。没走到的话，哪一格能走到就去哪一格
            else trip = new Trip(trips == 1 && pick != null ? List.of(pick) : cells, () -> reach() != null);
        }

        private void waiting() {
            AbstractContainerMenu m = mc.player.containerMenu;
            if (m != mc.player.inventoryMenu && synced == m.containerId) {
                expecting = false;
                int size = m.slots.size() - 36;
                if (size != (chest ? 54 : 27)) {
                    asked = false;
                    closeMenu();
                    fail("打开的不是要找的那种容器");
                    return;
                }
                box = new Hand(m);
                hand = box;
                ok();
                return;
            }
            if (++wait < 60) return;
            expecting = false;
            asked = false;
            if (m != mc.player.inventoryMenu) closeMenu();
            if (++clicks >= 3) giveUp("点了三次都打不开");
        }

        private void giveUp(String why) {
            expecting = false;
            fail(why);
        }

        /** 目标还在不在、上面有没有压着东西。 */
        private String broken() {
            for (BlockPos p : targets) {
                BlockState s = mc.level.getBlockState(p);
                if (chest) {
                    if (!(s.getBlock() instanceof ChestBlock) || s.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return "大箱子不见了，或者变成了小箱子";
                } else if (!(s.getBlock() instanceof ShulkerBoxBlock || s.getBlock() instanceof EnderChestBlock)) {
                    return "容器不见了";
                }
                if (!(s.getBlock() instanceof ShulkerBoxBlock) && covered(p)) return "上面压着方块，打不开";
            }
            return null;
        }
    }

    private static BlockPos cell() {
        Vec3 p = mc.player.position();
        return new BlockPos((int) Math.floor(p.x), (int) Math.floor(p.y + 0.51), (int) Math.floor(p.z));
    }

    /** 箱子上面压着实心方块，盖子翻不开。 */
    private static boolean covered(BlockPos p) {
        BlockPos up = p.above();
        return mc.level.getBlockState(up).isRedstoneConductor(mc.level, up);
    }

    /** 这个大箱子上面压着方块，打不开。 */
    public static boolean stuck(Chest c) {
        return covered(Space.bp(c.a())) || covered(Space.bp(c.b()));
    }

    @Override
    public Open open(Chest c) {
        return open(c, List.of(), null);
    }

    @Override
    public Open open(Chest c, List<Chest> soon, Pos ender) {
        return new OpenAct(List.of(Space.bp(c.a()), Space.bp(c.b())), true, handy(c.a(), soon, ender));
    }

    @Override
    public Open open(Pos p) {
        return open(p, List.of());
    }

    @Override
    public Open open(Pos p, List<Chest> soon) {
        return new OpenAct(List.of(Space.bp(p)), false, handy(p, soon, null));
    }

    /** 离得不远、值得顺手打开的那些。太远的站在哪都够不着，不用比。 */
    private static List<BlockPos[]> handy(Pos at, List<Chest> soon, Pos ender) {
        List<BlockPos[]> l = new ArrayList<>();
        for (Chest x : soon) if (x.a().dist(at) < 9) l.add(new BlockPos[]{Space.bp(x.a()), Space.bp(x.b())});
        if (ender != null && ender.dist(at) < 9) {
            BlockPos[] e = {Space.bp(ender), Space.bp(ender)};
            l.add(e);
            l.add(e); // 去末影箱要走一去一回，算两份
        }
        return l;
    }

    // ------------------------------------------------------------------ 活板门

    /** 点一块指定的活板门。准星必须正好落在它上面才点，差一格都不点。 */
    private final class DoorAct extends Act {
        private final Chamber c;
        private final BlockPos door;
        private final boolean want;
        /** 站过、但准星对不准的格子。 */
        private final Set<BlockPos> tried = new HashSet<>();
        private final Aim aim = new Aim();
        private Trip trip;
        private Space.Scan scan;
        private int trips;
        private int good;
        private int wait;
        private int clicks;

        DoorAct(Chamber c, Pos door, boolean want) {
            super(20 * 90);
            this.c = c;
            this.door = Space.bp(door);
            this.want = want;
        }

        @Override
        void step() {
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            if (scan != null) {
                search();
                return;
            }
            if (!there(door)) {
                stroll();
                return;
            }
            BlockState s = mc.level.getBlockState(door);
            if (!(s.getBlock() instanceof TrapDoorBlock)) {
                fail("活板门不见了");
                return;
            }
            // 变成要的样子后再看几刻，防止服务器又把它改回来
            if (s.getValue(TrapDoorBlock.OPEN) == want) {
                if (++good >= 6) ok();
                return;
            }
            good = 0;
            if (wait > 0) {
                wait--;
                return;
            }
            if (clicks >= 3) {
                fail("点了三次都没变成" + (want ? "打开" : "关上"));
                return;
            }
            if (!upright()) return;
            Vec3 at = aim.holding() ? null : Body.target(mc.player.getEyePosition(), door);
            if (at == null && !aim.holding()) {
                stroll();
                return;
            }
            int before = aim.misses;
            BlockHitResult h = aim.on(at, List.of(door));
            if (h == null) {
                if (aim.lost() != null) {
                    fail(aim.lost());
                    return;
                }
                if (aim.misses == before || aim.misses % 4 != 0) return;
                if (trips > 0) tried.add(cell());
                stroll();
                return;
            }
            clicks++;
            wait = 24;
            use(h);
        }

        @Override
        public boolean late() {
            return clicks > 0;
        }

        /** 找能点到它的位置，找到了就走过去。 */
        private void search() {
            if (!scan.step()) return;
            List<BlockPos> cells = scan.cells();
            scan = null;
            if (cells.isEmpty()) fail("附近没有能点到活板门的位置，换个地方站，再选一次珍珠点");
            else trip = new Trip(cells);
        }

        /** 够不到时走回选点时站的位置，再不行就在附近找个够得到、又不挨着水柱的地方。 */
        private void stroll() {
            if (missing() != null) {
                fail("站的位置点不到活板门，又" + missing());
                return;
            }
            aim.reset();
            trips++;
            if (trips == 1 && c.botStand != null) trip = new Trip(List.of(Space.bp(c.botStand)));
            else if (trips <= 4 && there(door)) {
                scan = new Space.Scan(List.of(door), tried, c);
                search();
            } else fail(aim.misses > 0 ? "准星对不准活板门，换个地方站，再选一次珍珠点" : "走不到能点到活板门的位置");
        }
    }

    @Override
    public Job setDoor(Chamber c, boolean open) {
        return new DoorAct(c, c.door, open);
    }

    /** 一块一块地掀开或盖上盖子。掀的时候从上往下，盖的时候从下往上。 */
    private final class LidsAct extends Act {
        private final List<DoorAct> left = new ArrayList<>();

        LidsAct(Chamber c, boolean open) {
            super(20 * 180);
            for (Pos p : c.lids)
                if (mc.level.getBlockState(Space.bp(p)).getBlock() instanceof TrapDoorBlock) left.add(open ? left.size() : 0, new DoorAct(c, p, open));
        }

        @Override
        void step() {
            if (left.isEmpty()) {
                ok();
                return;
            }
            DoorAct d = left.get(0);
            switch (d.poll()) {
                case OK -> left.remove(0);
                case FAILED -> fail(d.why());
                default -> {
                }
            }
        }
    }

    @Override
    public Job setLids(Chamber c, boolean open) {
        return new LidsAct(c, open);
    }

    @Override
    public boolean crowding(Chamber c) {
        return mc.player != null && leans(mc.player, c);
    }

    /** 这个人的身体加上珍珠的判定范围，会不会伸进水柱上方。 */
    private static boolean leans(Player p, Chamber c) {
        double dx = Math.abs(p.getX() - c.door.x() - 0.5), dz = Math.abs(p.getZ() - c.door.z() - 0.5);
        return dx < 0.95 && dz < 0.95 && p.getY() < c.door.y() + 4 && p.getY() > c.door.y() - 4;
    }

    // ------------------------------------------------------------------ 从水柱里出来

    @Override
    public boolean inChamber(Chamber c) {
        if (mc.player == null) return false;
        double dx = Math.abs(x() - c.door.x() - 0.5), dz = Math.abs(z() - c.door.z() - 0.5), dy = y() - c.door.y();
        return dx < 0.75 && dz < 0.75 && dy < 0.98 && dy > -40;
    }

    private final class ExitAct extends Act {
        private final Chamber c;
        private List<ThrowPlanner.Side> sides;
        private int good;

        ExitAct(Chamber c) {
            super(20 * 25);
            this.c = c;
        }

        @Override
        void step() {
            if (sides == null) {
                sides = new ArrayList<>(Space.sides(c));
                if (sides.isEmpty()) {
                    fail("水柱旁边没有能站的地方");
                    return;
                }
                // 先走没人站着、再往前也不是坑的那一边，免得冲进隔壁的珍珠点；都一样就走正前方
                sides.sort(Comparator.comparingInt(s -> (crowded(c.door.x() + s.dx(), c.door.z() + s.dz()) ? 4 : 0) + (Space.pitBeyond(c, s) ? 2 : 0) + (Space.front(c, s) ? 0 : 1)));
            }
            if (!inChamber(c) && mc.player.onGround() && !mc.player.isInWater()) {
                body.release();
                if (++good >= 4) ok();
                return;
            }
            good = 0;
            // 一边出不去就换一边，五秒换一次
            ThrowPlanner.Side s = sides.get(all / 100 % sides.size());
            double tx = c.door.x() + 0.5 + s.dx(), tz = c.door.z() + 0.5 + s.dz();
            Body.turn(Body.roundYaw(ThrowPlanner.yaw(x(), z(), tx, tz)), Body.roundPitch(0));
            // 朝那一格的中间走，到了就松开；还没升到地面高度就一直往上游
            body.move(Math.hypot(tx - x(), tz - z()) > 0.3, false, mc.player.isInWater() || y() < s.feet() - 0.05, false);
        }
    }

    /** 这一格有没有别的玩家站着。 */
    private static boolean crowded(int x, int z) {
        for (Player p : mc.level.players())
            if (p != mc.player && Math.abs(p.getX() - x - 0.5) < 0.9 && Math.abs(p.getZ() - z - 0.5) < 0.9 && Math.abs(p.getY() - mc.player.getY()) < 4) return true;
        return false;
    }

    @Override
    public Job leaveChamber(Chamber c) {
        return new ExitAct(c);
    }

    // ------------------------------------------------------------------ 走到指定的地方

    private final class StandAct extends Act {
        private final BlockPos cell;
        private Trip trip;
        private int trips;

        StandAct(BlockPos cell) {
            super(20 * 120);
            this.cell = cell;
        }

        @Override
        void step() {
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            boolean in = cell().equals(cell);
            if (in && (trips > 0 || Math.hypot(x() - cell.getX() - 0.5, z() - cell.getZ() - 0.5) <= MIDDLE)) ok();
            else if (missing() != null) fail(missing());
            else if (++trips > 2) fail("路可能被挡住了");
            else trip = new Trip(List.of(cell));
        }
    }

    @Override
    public Job goTo(Pos cell) {
        return new StandAct(Space.bp(cell));
    }

    private final class NearAct extends Act {
        private final BlockPos door;
        private final double range;
        private final String what;
        private Trip trip;
        private int trips;

        NearAct(BlockPos door, double range, String what) {
            super(20 * 180);
            this.door = door;
            this.range = range;
            this.what = what;
        }

        @Override
        void step() {
            // 够近了就行，不用走到底
            if (Space.pos(door).dist(x(), y(), z()) <= range && mc.player.onGround()) {
                ok();
                return;
            }
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            if (++trips > 3) fail("走不到" + what + "，路可能被挡住了");
            else trip = new Trip(door, (int) range - 2);
        }
    }

    @Override
    public Job approach(Chamber c, double range) {
        return new NearAct(Space.bp(c.door), range, "珍珠点旁边");
    }

    // ------------------------------------------------------------------ 放珍珠

    /**
     * 放一颗滞留珍珠：
     * 四边都在模拟器里试扔 → 挑最稳的一边走过去 → 蹲下挪到边上 → 停稳后按真实位置重新算角度
     * → 再等几刻，确认门开着、里面是空的、没人挡着 → 扔 → 马上退开，免得珍珠浮上来碰到自己。
     */
    private final class ThrowAct extends Act {
        private static final int PLAN = 0, WALK = 1, LINE = 2, HOLD = 3, BACK = 4;

        private final Chamber c;
        private int phase = PLAN;
        private int t;
        /** 后台正在算的：四边各怎么扔；站稳以后的准确角度。 */
        private Future<List<ThrowPlanner.Plan>> sums;
        private Future<ThrowPlanner.Aim> angle;
        private List<ThrowPlanner.Plan> plans = List.of();
        private PearlSim.World world;
        private int pick = -1;
        private Trip trip;
        private int trips;
        private int calm;
        private int taps;
        private int retry;
        private int swaps;
        private double overhang;
        private Vec3 spot = Vec3.ZERO;
        /** 验过的、真正要扔的角度。从站稳到出手，每刻都按它重新摆。 */
        private float yaw, pitch;
        private boolean thrown;
        private String last = "";
        /** 水柱本身的毛病（太浅、没气泡）。四边都扔不了的时候，报的就是它。 */
        private String flaw;

        ThrowAct(Chamber c) {
            super(20 * 120);
            this.c = c;
        }

        private void to(int p) {
            phase = p;
            t = 0;
            calm = 0;
            taps = 0;
            angle = null;
        }

        @Override
        void step() {
            t++;
            if (!thrown) {
                Chamber.View v = look(c);
                String no = !v.loaded() ? "看不到珍珠点" : !v.doorOk() ? "活板门不见了" : v.pearls() > 0 ? "机关里已经有一颗珍珠了" : null;
                if (no != null) {
                    fail(no);
                    return;
                }
                if (v.doorOpen() != c.armedOpen || !v.lidsOpen()) {
                    body.release();
                    if (++calm > 200) fail(v.lidsOpen() ? "活板门一直不在待命状态" : "上面的盖子没掀开");
                    if (phase >= LINE) to(WALK);
                    return;
                }
            }
            switch (phase) {
                case PLAN -> plan();
                case WALK -> walkThere();
                case LINE -> lineUp();
                case HOLD -> hold();
                default -> back();
            }
        }

        /** 先把周围的样子记下来，四边怎么扔交给后台算，算完再挑。 */
        private void plan() {
            if (sums == null) {
                PearlSim.World w = Space.world(c, soft);
                world = w;
                if (w == null) {
                    fail("活板门下面没找到水柱");
                    return;
                }
                List<ThrowPlanner.Side> sides = Space.sides(c);
                flaw = ThrowPlanner.flaw(w, sides);
                // 没有气泡的水柱，谁来扔都一样沉底，不用再算了
                if (flaw != null && !w.bubbles()) {
                    fail(flaw);
                    return;
                }
                // 水柱和四周跟上一趟一模一样的话，直接用上次算好的，不用再等
                if (known == null || !same(known.world, w) || !known.sides.equals(sides)) {
                    sums = Work.run(() -> ThrowPlanner.plans(w, sides));
                    if (!sums.isDone()) return;
                }
            }
            if (sums == null) plans = new ArrayList<>(known.plans);
            else {
                if (!sums.isDone()) return;
                plans = Work.get(sums);
                if (plans == null) {
                    fail("算怎么扔的时候出错了，没敢扔");
                    return;
                }
                known = new Known(world, Space.sides(c), List.copyOf(plans));
            }
            // 越稳越好；差不多稳就优先正前方，背后是隔壁珍珠点的那边放最后
            plans.sort(Comparator.comparingDouble(p -> -p.aim().gap() + (crowded(c.door.x() + p.side().dx(), c.door.z() + p.side().dz()) ? 10 : 0)
                + (Space.pitBeyond(c, p.side()) ? 1 : 0) + (Space.front(c, p.side()) ? 0 : 0.1)));
            next("");
        }

        /** 换下一边。都试过了就报失败。 */
        private void next(String why) {
            if (!why.isEmpty()) last = why;
            if (++pick >= plans.size()) {
                // 一边都算不出来的时候，先看是不是水柱浅造成的，是的话说清楚要挖几格
                String cause = flaw != null ? flaw : plans.isEmpty() ? ThrowPlanner.why(world, Space.sides(c)) : null;
                fail(cause != null ? cause : plans.isEmpty() ? "水柱四边都没有能安全扔珍珠的位置（边上要有平地能站，盖子要掀开，头顶别挡住）" : last);
                return;
            }
            overhang = plans.get(pick).overhang();
            ThrowPlanner.Aim first = plans.get(pick).aim();
            if (first.shallow() && pick == 0) ui.warn(soft && first.floor() < ThrowPlanner.MIN_FLOOR
                ? "算出来珍珠会碰到水底。你开了「水柱浅也照扔」，这次照扔；真碰到的话人会被传送进水柱，到时会停下"
                : "水柱偏浅：珍珠沉到最低时离水底只有 " + String.format(java.util.Locale.ROOT, "%.1f", first.floor()) + " 格。这次能扔，有空把水柱再挖深一格更稳");
            trips = 0;
            retry = 0;
            to(WALK);
        }

        private ThrowPlanner.Side side() {
            return plans.get(pick).side();
        }

        /** 离水柱中心多远（只算朝外的方向）。0.5 是边缘。 */
        private double out() {
            return (x() - world.cx() - 0.5) * side().dx() + (z() - world.cz() - 0.5) * side().dz();
        }

        /** 站在边上那一格里，或者已经探到水柱上方。 */
        private boolean here() {
            double across = Math.abs(side().dx() != 0 ? z() - world.cz() - 0.5 : x() - world.cx() - 0.5);
            return out() > 0.12 && out() < 1.62 && across < 0.62 && Math.abs(y() - side().feet()) < 0.3 && mc.player.onGround();
        }

        private void walkThere() {
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            if (here()) {
                rest();
                to(LINE);
                return;
            }
            if (++trips > 3) {
                next("走不到水柱边上");
                return;
            }
            ThrowPlanner.Side s = side();
            // 走进那一格就行，准确的位置接下来会蹲着慢慢挪
            trip = new Trip(List.of(new BlockPos(c.door.x() + s.dx(), (int) Math.floor(s.feet() + 0.51), c.door.z() + s.dz())), this::here);
        }

        /** 蹲着一点一点挪到要站的点。 */
        private void lineUp() {
            if (t > 260) {
                next("在水柱边上站不稳");
                return;
            }
            if (!here()) {
                body.release();
                if (t > 20) to(WALK);
                return;
            }
            double tx = side().throwX(world, overhang), tz = side().throwZ(world, overhang);
            Vec3 v = mc.player.getDeltaMovement();
            // 按现在的速度滑完会停在哪
            double rx = x() + v.x * 2.2, rz = z() + v.z * 2.2;
            double d = Math.hypot(tx - rx, tz - rz);
            // 蹲着按一刻，松手后一共会往前滑 0.065 格。离目标 0.035 格以内就算到了，多按几次还不行再放宽一点
            double ok = Math.min(0.06, 0.035 + taps / 24 * 0.01);
            if (d <= ok) {
                body.move(false, false, false, true);
                if (Body.still() && mc.player.isShiftKeyDown() && ++calm >= 4) aim();
                return;
            }
            calm = 0;
            angle = null;
            // 还没蹲下去就先别往前走，站着走一步会滑过头
            if (mc.player.getEyeHeight() > 1.5) {
                body.move(false, false, false, true);
                return;
            }
            taps++;
            Body.turn(Body.roundYaw(ThrowPlanner.yaw(rx, rz, tx, tz)), Body.roundPitch(60));
            body.move(true, false, false, true);
        }

        /** 站稳了：用真实位置和眼睛高度重新算角度。在后台算，人蹲着不动等一两刻。 */
        private void aim() {
            double eye = mc.player.getEyeHeight();
            if (angle == null) {
                String no = equip();
                if (no != null) {
                    if (!no.isEmpty()) fail(no);
                    return;
                }
                PearlSim.World w = Space.world(c, soft);
                spot = mc.player.position();
                Vec3 at = spot;
                float yawNow = mc.player.getYRot(), pitchNow = mc.player.getXRot();
                double step = Body.step();
                angle = Work.run(() -> {
                    ThrowPlanner.Aim a = w == null ? null : ThrowPlanner.aim(w, at.x, at.y, at.z, eye);
                    if (a == null) return null;
                    // 转头的角度是一格一格的。取整以后再从出手到浮稳完整验一遍，验的就是真正要扔的那个角度
                    return ThrowPlanner.test(w, at.x, at.y + eye - ThrowPlanner.START_BELOW_EYE, at.z,
                        Body.roundYaw(yawNow, a.yaw(), step), Body.roundPitch(pitchNow, a.pitch(), step));
                });
            }
            if (!angle.isDone()) return;
            ThrowPlanner.Aim a = Work.get(angle);
            angle = null;
            // 等结果的时候被碰了一下，位置不对了，重新算
            if (mc.player.position().distanceToSqr(spot) > 1.6e-5) return;
            if (a != null && a.gap() >= ThrowPlanner.MIN_GAP) {
                yaw = (float) a.yaw();
                pitch = (float) a.pitch();
                Body.turn(yaw, pitch);
                to(HOLD);
                return;
            }
            // 这个站位不够稳，换一个探出去的距离再试；三个都不行就换一边
            if (retry < ThrowPlanner.OVERHANGS.length) {
                overhang = ThrowPlanner.OVERHANGS[retry++];
                to(LINE);
            } else next("站到位以后算出来不够稳，没敢扔");
        }

        /** 把末影珍珠拿到手上。返回 null 表示好了，空字串表示再等一下，其他是失败原因。 */
        private String equip() {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                closeMenu();
                return "";
            }
            if (mc.player.getMainHandItem().getItem() == Items.ENDER_PEARL) return null;
            for (int i = 0; i < 9; i++)
                if (kind(mc.player.getInventory().getItem(i)) == Kind.PEARL) {
                    mc.player.getInventory().setSelectedSlot(i);
                    return "";
                }
            for (int i = 9; i < 36; i++)
                if (kind(mc.player.getInventory().getItem(i)) == Kind.PEARL) {
                    if (++swaps > 60) return "珍珠换不到快捷栏";
                    if (swaps % 10 != 1) return "";
                    click(mc.player.inventoryMenu, i, mc.player.getInventory().getSelectedSlot(), ContainerInput.SWAP);
                    return "";
                }
            return "身上没有末影珍珠";
        }

        private void hold() {
            body.move(false, false, false, true);
            Body.turn(yaw, pitch);
            Vec3 p = mc.player.position();
            ItemStack s = mc.player.getMainHandItem();
            if (Math.hypot(p.x - spot.x, p.z - spot.z) > 0.004 || !mc.player.onGround() || !mc.player.isShiftKeyDown()) {
                to(LINE);
                return;
            }
            if (s.getItem() != Items.ENDER_PEARL) {
                to(LINE);
                return;
            }
            if (nearColumn()) {
                if (t > 100) fail("有人站得离水柱太近，扔出去会碰到他");
                return;
            }
            if (t < 5 || mc.player.getCooldowns().isOnCooldown(s)) return;
            // 服务器还没收到这个角度就不扔
            if (!Body.known(yaw, pitch)) {
                if (t > 100) fail("有别的功能在改发给服务器的视角，没敢扔。把 KillAura、Rotation 这类会转头的功能关掉再继续");
                return;
            }
            InteractionResult r = toss();
            if (spoiled) {
                fail("出手的那一下角度被别的功能改了，已经拦住，珍珠没扔出去。把会转头的功能关掉再继续");
                return;
            }
            thrown = true;
            if (swings(r)) mc.player.swing(InteractionHand.MAIN_HAND, s.getInteractAnimation(), false);
            to(BACK);
        }

        /** 出手。发出去的那个包要是角度不对，会被 {@link #stop} 当场拦住。 */
        private InteractionResult toss() {
            spoiled = false;
            shot = new float[]{yaw, pitch};
            try {
                return mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            } finally {
                shot = null;
            }
        }

        /** 除我以外，有没有人的身体伸进水柱上方。 */
        private boolean nearColumn() {
            for (Player p : mc.level.players()) if (p != mc.player && leans(p, c)) return true;
            return false;
        }

        /** 马上退开。珍珠过一秒左右会浮上来，那时人不能还探在水柱上方。 */
        private void back() {
            ThrowPlanner.Side s = side();
            Body.turn(Body.roundYaw(ThrowPlanner.yaw(s.dx(), s.dz(), 0, 0)), Body.roundPitch(30));
            boolean far = out() >= 0.98;
            body.move(false, !far, false, far);
            if (far && Body.still() || t > 40) ok();
        }
    }

    /** 上一次算好的扔法。只要水柱和四周一点没变就能接着用；真正出手前，还会按实际站的位置重新算、重新验。 */
    private record Known(PearlSim.World world, List<ThrowPlanner.Side> sides, List<ThrowPlanner.Plan> plans) {
    }

    private Known known;

    private static boolean same(PearlSim.World a, PearlSim.World b) {
        return a.cx() == b.cx() && a.cz() == b.cz() && a.base() == b.base() && a.waterTop() == b.waterTop() && a.waterLow() == b.waterLow()
            && a.soft() == b.soft() && Arrays.equals(a.column(), b.column()) && a.boxes().equals(b.boxes());
    }

    @Override
    public Job throwPearl(Chamber c) {
        return new ThrowAct(c);
    }

    // ------------------------------------------------------------------ 突发情况：看

    private double blood = 20;
    private Hurt wound;

    /** 每刻看一眼血少了没有。 */
    private void feel() {
        if (mc.player == null) return;
        double h = health();
        if (h < blood - 0.01) wound = Peril.blame(partner.get());
        blood = h;
    }

    @Override
    public double health() {
        return mc.player == null ? 20 : mc.player.getHealth() + mc.player.getAbsorptionAmount();
    }

    @Override
    public Hurt hurt() {
        Hurt h = wound;
        wound = null;
        return h;
    }

    @Override
    public boolean mate() {
        String n = partner.get();
        return n.isEmpty() || mc.getConnection() == null || mc.getConnection().getPlayerInfoIgnoreCase(n) != null;
    }

    @Override
    public String peril() {
        return Peril.now();
    }

    @Override
    public boolean caged() {
        return Peril.room(cell(), 40) < 40;
    }

    @Override
    public List<Drop> dropped(Pos center, double radius) {
        return Peril.dropped(center, radius);
    }

    @Override
    public Bed bed(Pos at) {
        return there(Space.bp(at)) ? Peril.bed(Space.bp(at)) : null;
    }

    @Override
    public List<Bed> beds(Pos center, int radius) {
        return Peril.beds(center, radius);
    }

    @Override
    public int glow() {
        int n = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getItem(i);
            if (s.getItem() == Items.GLOWSTONE) n += s.getCount();
        }
        return n;
    }

    // ------------------------------------------------------------------ 突发情况：做

    @Override
    public Job near(Pos p, double range) {
        return new NearAct(Space.bp(p), range, "那边");
    }

    /** 走过去把地上那个捡起来。走到跟前它自己会进背包，等它没了就是捡到了。 */
    private final class FetchAct extends Act {
        private final int id;
        private Trip trip;
        private int trips;
        private int wait;

        FetchAct(int id) {
            super(20 * 60);
            this.id = id;
        }

        @Override
        void step() {
            if (!(mc.level.getEntity(id) instanceof ItemEntity e) || e.isRemoved()) {
                ok();
                return;
            }
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            double dx = e.getX() - x(), dy = e.getY() - y(), dz = e.getZ() - z();
            if (Math.max(Math.abs(dx), Math.abs(dz)) < 1.35 && dy > -0.6 && dy < 2.2) {
                if (++wait > 50) fail("捡不起来");
            } else if (missing() != null) fail(missing());
            else if (++trips > 3) fail("走不到它旁边");
            else trip = trips == 1 ? new Trip(e.blockPosition(), 1) : new Trip(List.of(e.blockPosition()));
        }
    }

    @Override
    public Job fetch(int id) {
        return mc.level.getEntity(id) instanceof ItemEntity ? new FetchAct(id) : null;
    }

    /** 走到点得着的地方，瞄准一个方块点右键。点之前要准备什么、点完怎么算数，各做各的。 */
    private abstract class Tap extends Act {
        final BlockPos at;
        /** 不能站的、或者站过不行的格子。 */
        private final Set<BlockPos> tried = new HashSet<>();
        private final Aim aim = new Aim();
        private Trip trip;
        private Space.Scan scan;
        private int trips;

        /** @param reach 横着最多离几格。原版点床要在三格以内，比点别的方块近 */
        Tap(BlockPos at, int reach) {
            super(20 * 60);
            this.at = at;
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -4; dz <= 4; dz++)
                    for (int dy = -5; dy <= 3; dy++)
                        if (Math.max(Math.abs(dx), Math.abs(dz)) > reach || reach < 4 && Math.abs(dy) > 1) tried.add(at.offset(dx, dy, dz));
        }

        /** 现在还不能点（在等回话，或者已经完事了）返回 true。 */
        abstract boolean hold();

        /** 点出去了。 */
        abstract void tapped();

        /** 站在这一格不行，换一格。 */
        final void elsewhere() {
            tried.add(cell());
            aim.reset();
        }

        @Override
        final void step() {
            if (trip != null) {
                if (!trip.done()) return;
                trip = null;
            }
            if (scan != null) {
                search();
                return;
            }
            if (!there(at)) {
                if (++trips > 4) fail("那边的区块一直没加载，走不过去");
                else trip = new Trip(at, 3);
                return;
            }
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                closeMenu();
                return;
            }
            if (hold() || !upright()) return;
            Vec3 p = null;
            if (!aim.holding()) {
                if (!tried.contains(cell()) && Body.slow()) p = Body.target(mc.player.getEyePosition(), at);
                if (p == null) {
                    if (missing() != null) {
                        fail(missing());
                        return;
                    }
                    if (!Body.slow() && all < 40) return;
                    scan = new Space.Scan(List.of(at), tried, null);
                    search();
                    return;
                }
            }
            int before = aim.misses;
            BlockHitResult h = aim.on(p, List.of(at));
            if (h == null) {
                if (aim.lost() != null) fail(aim.lost());
                else if (aim.misses > 12) fail("准星对不准它");
                else if (aim.misses > before && aim.misses % 4 == 0) tried.add(cell());
                return;
            }
            use(h);
            tapped();
        }

        private void search() {
            if (!scan.step()) return;
            List<BlockPos> cells = scan.cells();
            scan = null;
            if (cells.isEmpty()) fail("旁边没有能站的位置，或者被别的方块挡住了");
            else if (++trips > 4) fail("走不过去，路可能被挡住了");
            else trip = new Trip(cells, () -> !tried.contains(cell()) && Body.target(mc.player.getEyePosition(), at) != null);
        }
    }

    /** 点床以后服务器说了什么。没有就是 null。 */
    private String word;

    /** 服务器在聊天栏或者状态栏说了一句和床有关的话。 */
    public void said(String key) {
        word = key;
    }

    /** 点一下床（或者有电的重生锚），把复活点换到这里。晚上点床会躺下去，马上起来。 */
    private final class ClaimAct extends Tap {
        private boolean asked;
        private boolean slept;
        private int wait;
        private int clicks;

        ClaimAct(BlockPos at) {
            super(at, 2);
        }

        @Override
        boolean hold() {
            if (mc.player.isSleeping()) {
                slept = true;
                if (all % 10 == 0) mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player, ServerboundPlayerCommandPacket.Action.STOP_SLEEPING));
                return true;
            }
            if (slept) {
                ok();
                return true;
            }
            // 手里拿着萤石点重生锚是充电，换一格空着的手
            if (mc.player.getMainHandItem().getItem() == Items.GLOWSTONE) {
                mc.player.getInventory().setSelectedSlot((mc.player.getInventory().getSelectedSlot() + 1) % 9);
                return true;
            }
            if (!asked) return false;
            if (word != null) {
                String w = word;
                word = null;
                asked = false;
                if (w.endsWith("too_far_away")) {
                    elsewhere();
                    return true;
                }
                if (w.endsWith("obstructed")) fail("床边被方块挡住了");
                else if (w.endsWith("occupied")) fail("床上有人睡着"); // 这时服务器不会换复活点
                else ok(); // 「已设置重生点」，或者「现在不能睡」：复活点都已经换过来了
                return true;
            }
            if (++wait < 40) return true;
            asked = false;
            if (++clicks < 3) return false;
            // 本来就是这张床的话，白天点它也会说一句；一句话都没有，多半是没点到
            fail("点了三次，服务器都没说复活点设好了");
            return true;
        }

        @Override
        void tapped() {
            word = null;
            asked = true;
            wait = 0;
        }
    }

    @Override
    public Job claim(Pos bed) {
        return new ClaimAct(Space.bp(bed));
    }

    /** 拿着萤石点重生锚，一块一格电，充满或者用完为止。 */
    private final class ChargeAct extends Tap {
        private int had = -1;
        private int wait;
        private int misses;
        private int swaps;

        ChargeAct(BlockPos at) {
            super(at, 4);
        }

        @Override
        boolean hold() {
            BlockState s = mc.level.getBlockState(at);
            if (!(s.getBlock() instanceof RespawnAnchorBlock)) {
                fail("重生锚没了");
                return true;
            }
            int now = s.getValue(RespawnAnchorBlock.CHARGE);
            if (now != had) {
                had = now;
                wait = 0;
                misses = 0;
            }
            if (wait > 0 && --wait > 0) return true;
            if (now >= RespawnAnchorBlock.MAX_CHARGES || glow() == 0) {
                ok();
                return true;
            }
            if (misses >= 3) {
                fail("点了三次都没充上");
                return true;
            }
            return !equip();
        }

        /** 把萤石拿到手上。拿好了返回 true。 */
        private boolean equip() {
            if (mc.player.getMainHandItem().getItem() == Items.GLOWSTONE) return true;
            for (int i = 0; i < 9; i++)
                if (mc.player.getInventory().getItem(i).getItem() == Items.GLOWSTONE) {
                    mc.player.getInventory().setSelectedSlot(i);
                    return false;
                }
            for (int i = 9; i < 36; i++)
                if (mc.player.getInventory().getItem(i).getItem() == Items.GLOWSTONE) {
                    if (++swaps > 60) fail("萤石换不到快捷栏");
                    else if (swaps % 10 == 1) click(mc.player.inventoryMenu, i, mc.player.getInventory().getSelectedSlot(), ContainerInput.SWAP);
                    return false;
                }
            return false;
        }

        @Override
        void tapped() {
            wait = 40;
            misses++;
        }
    }

    @Override
    public Job charge(Pos anchor) {
        return new ChargeAct(Space.bp(anchor));
    }

    // ------------------------------------------------------------------ 看周围

    /** 这一格的区块真的加载出来了没有。客户端自己的 hasChunkAt 永远说有，不能信。 */
    private static boolean there(BlockPos p) {
        return mc.level.isLoaded(p);
    }

    @Override
    public boolean around(Pos center, int radius) {
        if (mc.level == null) return false;
        for (int x = center.x() - radius >> 4; x <= center.x() + radius >> 4; x++)
            for (int z = center.z() - radius >> 4; z <= center.z() + radius >> 4; z++) {
                // 四个角上、圆圈碰不到的区块不用等
                int dx = Math.max(0, Math.max((x << 4) - center.x(), center.x() - (x << 4) - 15));
                int dz = Math.max(0, Math.max((z << 4) - center.z(), center.z() - (z << 4) - 15));
                if (dx * dx + dz * dz <= radius * radius && !there(new BlockPos(x << 4, center.y(), z << 4))) return false;
            }
        return true;
    }

    private static boolean loaded(Chamber c) {
        return mc.player != null && mc.level != null && c.dim.equals(mc.level.dimension().identifier().toString()) && there(Space.bp(c.door));
    }

    /** 水柱里的珍珠。 */
    public static List<ThrownEnderpearl> pearls(Chamber c) {
        List<ThrownEnderpearl> l = new ArrayList<>();
        int[] w = Space.water(c);
        double low = (w == null ? c.door.y() - 20 : w[1]) - 1, top = c.door.y() + 2.5;
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof ThrownEnderpearl p && Math.floor(p.getX()) == c.door.x() && Math.floor(p.getZ()) == c.door.z() && p.getY() > low && p.getY() < top) l.add(p);
        return l;
    }

    /** 牌子上的字，正反面都算。 */
    public static List<String> signText(BlockPos p) {
        List<String> l = new ArrayList<>();
        if (mc.level.getBlockEntity(p) instanceof SignBlockEntity s)
            for (SignTextSlot side : new SignTextSlot[]{SignTextSlot.FRONT, SignTextSlot.BACK})
                s.getText(side).getMessages(false).forEach(m -> l.add(m.getString()));
        return l;
    }

    @Override
    public Chamber.View look(Chamber c) {
        if (!loaded(c) || dist(c.door) > SEE) return Chamber.View.UNLOADED;
        BlockState d = mc.level.getBlockState(Space.bp(c.door));
        boolean door = d.getBlock() instanceof TrapDoorBlock;
        boolean sign = true;
        if (c.sign != null) {
            BlockPos s = Space.bp(c.sign);
            sign = mc.level.getBlockState(s).getBlock() instanceof SignBlock && signText(s).equals(c.signText);
        }
        int all = 0, mine = 0, known = 0;
        String buddy = partner.get();
        for (ThrownEnderpearl p : pearls(c)) {
            all++;
            Entity owner = p.getOwner();
            if (owner == mc.player) mine++;
            // 主人就在旁边时能直接看出是谁扔的；是搬运号扔的就记住它的编号
            else if (owner instanceof Player o && !buddy.isEmpty() && o.getGameProfile().name().equalsIgnoreCase(buddy) && c.trust(p.getUUID().toString())) trustedChanged.run();
            if (c.trusted.contains(p.getUUID().toString())) known++;
        }
        return new Chamber.View(true, sign, door, door && d.getValue(TrapDoorBlock.OPEN), lidsOpen(c), clear(c), all, mine, known);
    }

    private static boolean lidsOpen(Chamber c) {
        for (Pos p : c.lids) {
            BlockState s = mc.level.getBlockState(Space.bp(p));
            // 盖子被拆掉了也算没挡着
            if (s.getBlock() instanceof TrapDoorBlock && !s.getValue(TrapDoorBlock.OPEN)) return false;
        }
        return true;
    }

    /** 水柱里和正上方没有人。 */
    private static boolean clear(Chamber c) {
        for (Player p : mc.level.players())
            if (Math.abs(p.getX() - c.door.x() - 0.5) < 0.82 && Math.abs(p.getZ() - c.door.z() - 0.5) < 0.82 && p.getY() < c.door.y() + 2 && p.getY() > c.door.y() - 30) return false;
        return true;
    }

    @Override
    public String flaw(Chamber c) {
        if (!loaded(c)) return null;
        PearlSim.World w = Space.world(c, soft);
        return w == null ? null : ThrowPlanner.flaw(w, Space.sides(c));
    }

    @Override
    public String pearlAt(Chamber c) {
        List<ThrownEnderpearl> l = pearls(c);
        return l.isEmpty() ? "" : Probe.where(l.get(0).getX(), l.get(0).getY(), l.get(0).getZ());
    }

    @Override
    public String pearlId(Chamber c) {
        if (!loaded(c)) return "";
        List<ThrownEnderpearl> l = pearls(c);
        return l.size() == 1 ? l.get(0).getUUID().toString() : "";
    }

    @Override
    public void trust(Chamber c) {
        boolean fresh = false;
        for (ThrownEnderpearl p : pearls(c)) fresh |= c.trust(p.getUUID().toString());
        if (fresh) trustedChanged.run();
    }

    /** 点到的这一格如果是大箱子的一半，返回整个大箱子，否则 null。 */
    public static Chest chestAt(BlockPos p) {
        BlockState s = mc.level.getBlockState(p);
        if (!(s.getBlock() instanceof ChestBlock) || s.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
        BlockPos q = p.relative(ChestBlock.getConnectedDirection(s));
        BlockState o = mc.level.getBlockState(q);
        return o.getBlock() == s.getBlock() && o.getValue(ChestBlock.TYPE) != ChestType.SINGLE ? Chest.of(Space.pos(p), Space.pos(q)) : null;
    }

    @Override
    public List<Chest> doubleChestsNear(Pos center, int radius) {
        Set<Chest> found = new LinkedHashSet<>();
        for (BlockEntity e : Utils.blockEntities()) {
            if (!(e instanceof ChestBlockEntity) || Space.pos(e.getBlockPos()).dist(center) > radius) continue;
            Chest c = chestAt(e.getBlockPos());
            if (c != null && !stuck(c)) found.add(c);
        }
        List<Chest> l = new ArrayList<>(found);
        l.sort(Comparator.comparingDouble(c -> c.dist(center.x() + 0.5, center.y() + 0.5, center.z() + 0.5)));
        return l;
    }

    @Override
    public List<Pos> shulkersNear(Pos center, int radius) {
        return near(center, radius, ShulkerBoxBlockEntity.class);
    }

    @Override
    public List<Pos> enderChestsNear(Pos center, int radius) {
        return near(center, radius, EnderChestBlockEntity.class);
    }

    private static List<Pos> near(Pos center, int radius, Class<? extends BlockEntity> type) {
        List<Pos> l = new ArrayList<>();
        for (BlockEntity e : Utils.blockEntities()) {
            if (!type.isInstance(e)) continue;
            Pos p = Space.pos(e.getBlockPos());
            if (p.dist(center) <= radius && (type == ShulkerBoxBlockEntity.class || !covered(e.getBlockPos()))) l.add(p);
        }
        l.sort(Comparator.comparingDouble(p -> p.dist(center)));
        return l;
    }
}
