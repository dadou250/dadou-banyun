package dadou.banyun.core;

import java.nio.charset.StandardCharsets;

/** 二维码。只做短短一行网址，所以只用小号的（1 到 6 号），纠错用中等。 */
public final class Qr {
    /** 每一号：一共多少个字节、每块几个纠错字节、分成几块。 */
    private static final int[][] SHAPE = {{26, 10, 1}, {44, 16, 1}, {70, 26, 1}, {100, 18, 2}, {134, 24, 2}, {172, 16, 4}};

    /** 每边多少格。 */
    public final int size;
    private final boolean[][] dark;
    /** 这一格是定位用的图案，不放内容。 */
    private final boolean[][] fixed;

    /** 太长放不下就返回 null。 */
    public static Qr of(String text) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        for (int v = 1; v <= SHAPE.length; v++) {
            int[] s = SHAPE[v - 1];
            int room = s[0] - s[1] * s[2];
            if (b.length + 2 <= room) return new Qr(v, pack(b, room));
        }
        return null;
    }

    /** 开头四位说明是字节，接着八位是长度，然后是内容，剩下的填满。 */
    private static byte[] pack(byte[] b, int room) {
        byte[] d = new byte[room];
        d[0] = (byte) (0x40 | b.length >> 4);
        d[1] = (byte) (b.length << 4);
        for (int i = 0; i < b.length; i++) {
            d[i + 1] |= (byte) ((b[i] & 0xFF) >> 4);
            d[i + 2] = (byte) (b[i] << 4);
        }
        for (int i = b.length + 2, k = 0; i < room; i++, k++) d[i] = (byte) (k % 2 == 0 ? 0xEC : 0x11);
        return d;
    }

    private Qr(int version, byte[] data) {
        size = version * 4 + 17;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
        frame(version);
        fill(spread(version, data));
        int best = 0, least = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            mask(m);
            format(m);
            int p = ugly();
            if (p < least) {
                least = p;
                best = m;
            }
            mask(m); // 再来一次就变回去
        }
        mask(best);
        format(best);
    }

    public boolean dark(int x, int y) {
        return x >= 0 && y >= 0 && x < size && y < size && dark[y][x];
    }

    private void set(int x, int y, boolean on) {
        dark[y][x] = on;
        fixed[y][x] = true;
    }

    // ------------------------------------------------------------------ 固定的图案

    private void frame(int version) {
        for (int i = 0; i < size; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        eye(3, 3);
        eye(size - 4, 3);
        eye(3, size - 4);
        if (version > 1) {
            int c = size - 7;
            for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) set(c + dx, c + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
        format(0); // 先占住位置
    }

    private void eye(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy, d = Math.max(Math.abs(dx), Math.abs(dy));
                if (x >= 0 && y >= 0 && x < size && y < size) set(x, y, d != 2 && d != 4);
            }
    }

    /** 纠错等级和花纹的编号，写两份。中等纠错的编号正好是 0。 */
    private void format(int mask) {
        int r = mask;
        for (int i = 0; i < 10; i++) r = r << 1 ^ (r >>> 9) * 0x537;
        int bits = (mask << 10 | r) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private static boolean bit(int x, int i) {
        return (x >>> i & 1) != 0;
    }

    // ------------------------------------------------------------------ 内容

    /** 分块，每块算好纠错字节，再交叉排成一长串。 */
    private static byte[] spread(int version, byte[] data) {
        int[] s = SHAPE[version - 1];
        int all = s[0], ecc = s[1], n = s[2], each = data.length / n;
        byte[] root = divisor(ecc), out = new byte[all];
        for (int b = 0; b < n; b++) { // 这几号每块一样长
            byte[] part = java.util.Arrays.copyOfRange(data, b * each, (b + 1) * each), rest = remainder(part, root);
            for (int i = 0; i < each; i++) out[i * n + b] = part[i];
            for (int i = 0; i < ecc; i++) out[data.length + i * n + b] = rest[i];
        }
        return out;
    }

    private static byte[] divisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) times(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = times(root, 2);
        }
        return r;
    }

    private static byte[] remainder(byte[] data, byte[] div) {
        byte[] r = new byte[div.length];
        for (byte b : data) {
            int f = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= (byte) times(div[i] & 0xFF, f);
        }
        return r;
    }

    private static int times(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = z << 1 ^ (z >>> 7) * 0x11D;
            z ^= (y >>> i & 1) * x;
        }
        return z;
    }

    /** 从右下角起，两列两列地上下来回填。 */
    private void fill(byte[] d) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int v = 0; v < size; v++)
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    int y = (right + 1 & 2) == 0 ? size - 1 - v : v;
                    if (fixed[y][x] || i >= d.length * 8) continue;
                    dark[y][x] = bit(d[i >>> 3], 7 - (i & 7));
                    i++;
                }
        }
    }

    // ------------------------------------------------------------------ 花纹

    private void mask(int m) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                boolean b = switch (m) {
                    case 0 -> (x + y) % 2 == 0;
                    case 1 -> y % 2 == 0;
                    case 2 -> x % 3 == 0;
                    case 3 -> (x + y) % 3 == 0;
                    case 4 -> (x / 3 + y / 2) % 2 == 0;
                    case 5 -> x * y % 2 + x * y % 3 == 0;
                    case 6 -> (x * y % 2 + x * y % 3) % 2 == 0;
                    default -> ((x + y) % 2 + x * y % 3) % 2 == 0;
                };
                if (b && !fixed[y][x]) dark[y][x] = !dark[y][x];
            }
    }

    /** 有多难认：长条、大块、黑白不匀都扣分。分最低的花纹最好认。 */
    private int ugly() {
        int p = 0, black = 0;
        for (int a = 0; a < size; a++)
            for (int turn = 0; turn < 2; turn++) {
                int run = 0;
                boolean last = false;
                for (int i = 0; i < size; i++) {
                    boolean d = turn == 0 ? dark[a][i] : dark[i][a];
                    run = i > 0 && d == last ? run + 1 : 1;
                    last = d;
                    if (run == 5) p += 3;
                    else if (run > 5) p++;
                }
            }
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                if (dark[y][x]) black++;
                if (x + 1 < size && y + 1 < size && dark[y][x] == dark[y][x + 1] && dark[y][x] == dark[y + 1][x] && dark[y][x] == dark[y + 1][x + 1]) p += 3;
            }
        return p + Math.abs(black * 20 - size * size * 10) / (size * size) * 10;
    }
}
