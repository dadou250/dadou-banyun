package dadou.pushui.test;

import dadou.pushui.PushuiModule;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** 在真的游戏里搭一个方环，让插件自己铺一圈，再从服务器那边看铺满了没有。坐标是测试用的，和谁的基地都没有关系。 */
public final class RingTest implements FabricClientGameTest {
    private static final int FLOOR = 315, FEET = 316, DEEP = 300;

    private static int opt(String k, int d) {
        return Integer.getInteger("pushui." + k, d);
    }

    private static void rock(ServerWorld w, int x, int z) {
        w.setBlockState(new BlockPos(x, FLOOR, z), Blocks.OBSIDIAN.getDefaultState());
    }

    /** 手动铺水时留下的：里侧垫一块，人走的那一排上立一块挡水。 */
    private static void stray(ServerWorld w, int x) {
        rock(w, x, 2);
        w.setBlockState(new BlockPos(x, FEET, 0), Blocks.OBSIDIAN.getDefaultState());
        water(w, x, 1);
    }

    private static void water(ServerWorld w, int x, int z) {
        w.setBlockState(new BlockPos(x, FEET, z), Blocks.WATER.getDefaultState());
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        int n = opt("size", 41), lag = opt("lag", 2), push = opt("push", 0), mess = opt("mess", 1);
        int done = 12, start = n - 3 - done;
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            game.getServer().runCommand("gamemode survival @a");
            game.getServer().runCommand("difficulty peaceful");
            game.getServer().runCommand("tp @a " + (start + 0.5) + " 317 0.5 90 0");
            game.getServer().runOnServer(server -> {
                ServerWorld w = server.getOverworld();
                for (int i = 0; i < n; i++)
                    for (int k = 0; k < 2; k++) {
                        rock(w, i, k);
                        rock(w, i, n - 1 - k);
                        rock(w, k, i);
                        rock(w, n - 1 - k, i);
                    }
                for (int i = 1; i <= 16; i++) { // 左上角多出来的一截
                    rock(w, -i, 0);
                    rock(w, -i, 1);
                }
                for (int i = 0; i < done; i++) water(w, n - 3 - i, 1); // 已经铺好的一段
                for (int i = 4; i < 12; i++) water(w, n - 2, i);
                w.setBlockState(new BlockPos(n - 1, FEET, 2), Blocks.OBSIDIAN.getDefaultState()); // 小屋
                w.setBlockState(new BlockPos(n - 1, FEET + 1, 2), Blocks.OBSIDIAN.getDefaultState());
            });
            context.waitTicks(120);
            if (mess > 0) {
                game.getServer().runOnServer(server -> {
                    ServerWorld w = server.getOverworld();
                    rock(w, start + 3, 2); // 里侧垫了、外侧没垫，水会流到人走的那一排
                    water(w, start - 2, 0); // 倒错在外侧的一格
                    stray(w, start - 5); // 前面的要挖掉
                    stray(w, start + 8); // 后面的不用管
                    w.setBlockState(new BlockPos(start - 11, FEET, 1), Blocks.OBSIDIAN.getDefaultState()); // 内侧立着一块，要挖掉再倒水
                });
                context.waitTicks(80);
            }
            game.getServer().runOnServer(server -> {
                ServerPlayerEntity p = server.getPlayerManager().getPlayerList().getFirst();
                p.getInventory().clear();
                p.getInventory().setStack(0, new ItemStack(Items.NETHERITE_SWORD));
                p.getInventory().setStack(1, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 48));
                p.getInventory().setStack(2, new ItemStack(Items.BUCKET, 16));
                p.getInventory().setStack(3, new ItemStack(Items.WATER_BUCKET));
                p.getInventory().setStack(6, new ItemStack(Items.OBSIDIAN, 58));
                p.getInventory().setStack(8, new ItemStack(Items.BUCKET));
                p.getInventory().setStack(9, new ItemStack(Items.FIREWORK_ROCKET, 61));
                p.getInventory().setStack(10, new ItemStack(Items.NETHERITE_PICKAXE));
                p.getInventory().setStack(20, new ItemStack(Items.OBSIDIAN, 64));
                p.getInventory().setStack(21, new ItemStack(Items.OBSIDIAN, 64));
                p.getInventory().setStack(22, new ItemStack(Items.OBSIDIAN, 64));
                p.getInventory().setStack(40, new ItemStack(Items.TOTEM_OF_UNDYING));
            });
            context.waitTicks(20);
            if (lag > 0) context.runOnClient(mc -> {
                Lag l = Lag.install(mc.getNetworkHandler().getConnection(), lag);
                ClientTickEvents.END_CLIENT_TICK.register(c -> l.tick());
            });
            context.waitTicks(20);
            context.takeScreenshot("before");

            context.runOnClient(mc -> Modules.get().get(PushuiModule.class).toggle());
            long t0 = System.currentTimeMillis();
            int ticks = 0, falls = 0, pushed = 0;
            double low = 999;
            boolean below = false;
            while (context.computeOnClient(mc -> Modules.get().get(PushuiModule.class).isActive()) && ticks < n * 160) {
                context.waitTick();
                ticks++;
                double y = context.computeOnClient(mc -> mc.player.getY());
                low = Math.min(low, y);
                if (y < FEET - 0.3 && !below) falls++;
                below = y < FEET - 0.3;
                if (push > 0 && ticks % push == push / 2) {
                    String[] side = {"~ ~ ~0.5", "~ ~ ~-0.5", "~0.5 ~ ~", "~-0.5 ~ ~", "~0.4 ~ ~0.4", "~-0.4 ~ ~0.4"};
                    game.getServer().runCommand("execute as @a at @s run damage @s 1 minecraft:mob_attack at " + side[pushed++ % side.length]);
                }
                if (ticks % 200 == 0) {
                    String s = context.computeOnClient(mc -> String.format("(%.2f %.2f %.2f) 血 %.0f+%.0f %s", mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getHealth(), mc.player.getAbsorptionAmount(), Modules.get().get(PushuiModule.class).getInfoString()));
                    System.out.println("[测试] " + ticks + " 刻 " + s);
                }
                if (ticks == 900) context.takeScreenshot("working");
            }
            System.out.printf("[测试] 停下了：%d 刻（按 20 刻一秒是 %.1f 分钟），实际 %.1f 分钟，掉下去 %d 次，被撞 %d 次，最低 %.2f%n", ticks, ticks / 1200.0, (System.currentTimeMillis() - t0) / 60000.0, falls, pushed, low);
            context.waitTicks(150);
            context.takeScreenshot("after");
            String report = game.getServer().computeOnServer(server -> check(server.getOverworld(), server.getPlayerManager().getPlayerList().getFirst(), n));
            System.out.println("[测试] " + (report.isEmpty() ? "过了" : "没过：" + report));
            if (!report.isEmpty()) throw new AssertionError(report);
        }
    }

    private static boolean wet(ServerWorld w, int x, int y, int z) {
        return w.getFluidState(new BlockPos(x, y, z)).getFluid().matchesType(Fluids.WATER);
    }

    private static int gap(ServerWorld w, int x, int z, int dx, int dz) {
        boolean rock = false;
        for (int y = FLOOR; y > DEEP; y--) rock |= w.getBlockState(new BlockPos(x, y, z)).isOf(Blocks.OBSIDIAN);
        if (wet(w, x, DEEP, z) || rock && wet(w, x + dx, DEEP, z + dz)) return 0;
        BlockState s = w.getBlockState(new BlockPos(x - dx, FEET, z - dz));
        System.out.println("[测试] 断口 " + x + "," + z + (rock ? " 垫了" : "") + " 上面是 " + s);
        return 1;
    }

    private static String check(ServerWorld w, ServerPlayerEntity p, int n) {
        int gaps = 0, wetLane = 0, hung = 0;
        for (int i = 2; i <= n - 3; i++) gaps += gap(w, i, 2, 0, 1) + gap(w, i, n - 3, 0, -1) + gap(w, 2, i, 1, 0) + gap(w, n - 3, i, -1, 0);
        for (int i = 0; i < n; i++)
            for (int[] c : new int[][]{{i, 0}, {i, n - 1}, {0, i}, {n - 1, i}}) if (wet(w, c[0], FEET, c[1])) wetLane++;
        for (int i = 0; i < n; i++) for (int[] c : new int[][]{{i, -1}, {i, n}, {-1, i}, {n, i}}) if (w.getBlockState(new BlockPos(c[0], FLOOR, c[1])).isOf(Blocks.OBSIDIAN)) hung++;
        int buckets = p.getInventory().count(Items.BUCKET) + p.getInventory().count(Items.WATER_BUCKET);
        System.out.println("[测试] 水点 " + hung + " 个，桶还剩 " + buckets + " 个，黑曜石 " + p.getInventory().count(Items.OBSIDIAN) + " 块，金苹果 " + p.getInventory().count(Items.ENCHANTED_GOLDEN_APPLE)
            + " 个，图腾 " + p.getInventory().count(Items.TOTEM_OF_UNDYING) + " 个，血 " + p.getHealth());
        StringBuilder b = new StringBuilder();
        if (gaps > 0) b.append("断口 ").append(gaps).append(" 处；");
        if (wetLane > 0) b.append("外侧还湿着 ").append(wetLane).append(" 格；");
        if (p.isDead() || p.getY() < FEET - 1.5) b.append("人掉下去了；");
        if (buckets != 18) b.append("桶少了，剩 ").append(buckets).append(" 个；");
        if (p.getInventory().count(Items.TOTEM_OF_UNDYING) != 1) b.append("图腾没了；");
        return b.toString();
    }
}
