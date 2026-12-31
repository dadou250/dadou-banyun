package dadou.banyun.hunt;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 认公路。
 *
 * 2b2t 的地狱里到处是别人用黑曜石铺的路，有的几十万格长。光数黑曜石的话，沿着路飞过去每一段都像有人盖过东西。
 * 路有个特点：把铺地的那一层顺着路挪一格，还是对得上，而且两头都伸到区块外面去。房子、平台、金库就对不上。
 */
final class Road {
    /** 往哪边走，和 STEP 一一对上。 */
    static final String[] WAY = {"东西方向", "南北方向", "西北到东南方向", "东北到西南方向"};
    private static final int[][] STEP = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
    /** 直的、斜的最多多宽。再宽就是广场、是地板。 */
    private static final int WIDE = 13, SLANT = 20;

    private Road() {
    }

    /**
     * 这个区块里的黑曜石是不是一条路。
     *
     * @param c     能看到旁边的区块
     * @param stone 这个区块里的黑曜石，世界坐标
     * @return 往哪边走、一共几块。不是路就返回 null
     */
    static int[] find(Frames.Cells c, List<int[]> stone, int cx, int cz) {
        if (stone.size() < 16) return null;
        // 铺地的是黑曜石最多的那一层，两边的护栏在上面一层，垫脚的在下面一层
        Map<Integer, Integer> n = new HashMap<>();
        for (int[] p : stone) n.merge(p[1], 1, Integer::sum);
        int y = 0, most = 0;
        for (var e : n.entrySet()) if (e.getValue() > most || e.getValue() == most && e.getKey() < y) {
            y = e.getKey();
            most = e.getValue();
        }
        int all = most + n.getOrDefault(y + 1, 0) + n.getOrDefault(y - 1, 0);
        if (most < 16 || all < stone.size() * 0.8) return null;
        int x0 = cx * 16, z0 = cz * 16;
        boolean[][] at = new boolean[16][16];
        for (int[] p : stone) if (p[1] == y) at[p[0] - x0][p[2] - z0] = true;
        for (int i = 0; i < STEP.length; i++) if (along(c, at, x0, y, z0, i)) return new int[]{i, all};
        return null;
    }

    /**
     * 顺着这个方向看是不是路：一条一条都从区块这头铺到那头，中间破几个洞不要紧，外面至少有一头还接着铺。
     * 平台的一个角伸进来的话，斜着看只有最边上短短几条是满的，凑不够数。
     */
    private static boolean along(Frames.Cells c, boolean[][] at, int x0, int y, int z0, int way) {
        int dx = STEP[way][0], dz = STEP[way][1], all = 0, ahead = 0, more = 0, behind = 0, back = 0;
        int[] line = new int[31];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            if (!at[x][z]) continue;
            all++;
            line[line(way, x, z)]++;
            if (!inside(x + dx, z + dz)) {
                ahead++;
                if (c.at(x0 + x + dx, y, z0 + z + dz) == Frames.OBSIDIAN) more++;
            }
            if (!inside(x - dx, z - dz)) {
                behind++;
                if (c.at(x0 + x - dx, y, z0 + z - dz) == Frames.OBSIDIAN) back++;
            }
        }
        if (ahead == 0 || behind == 0 || more < ahead * 0.6 && back < behind * 0.6) return false;
        int good = 0, wide = 0;
        for (int i = 0; i < line.length; i++) {
            int full = way < 2 ? 16 : 16 - Math.abs(i - 15);
            if (line[i] == 0 || line[i] < full * 0.7) continue;
            good += line[i];
            wide++;
        }
        return good >= all * 0.85 && wide <= (way < 2 ? WIDE : SLANT);
    }

    /** 顺着路排成一条一条，这一格在第几条里。 */
    private static int line(int way, int x, int z) {
        return switch (way) {
            case 0 -> z;
            case 1 -> x;
            case 2 -> x - z + 15;
            default -> x + z;
        };
    }

    private static boolean inside(int x, int z) {
        return x >= 0 && x < 16 && z >= 0 && z < 16;
    }
}
