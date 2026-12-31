package dadou.banyun.ui;

import dadou.banyun.mc.Shot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.item.Item;

import java.util.List;

/**
 * 画笔。坐标一律是屏幕上真正的像素，不是游戏界面的格子，这样字和线才清楚。
 * 用完要叫一下 done。
 */
public final class Brush {
    /** 小图案，一个 # 是一格。 */
    static final String[]
        TICK = {".......#", "......##", "#....##.", "##..##..", ".####...", "..##...."},
        CROSS = {"##..##", ".####.", "..##..", ".####.", "##..##"},
        DOT = {".##.", "####", "####", ".##."},
        LEFT = {"...#", "..##", ".###", "####", ".###", "..##", "...#"},
        RIGHT = {"#...", "##..", "###.", "####", "###.", "##..", "#..."},
        DOWN = {"#######", ".#####.", "..###..", "...#..."},
        MINUS = {"######", "######"},
        PLUS = {"..##..", "..##..", "######", "######", "..##..", "..##.."},
        BACK = {"..#", ".##", "###", ".##", "..#"},
        STAR = {"...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", ".#...#."};

    /** 一个箭头朝八个方向：正南开始，顺着往西转。 */
    static final String[][] ARROW = {
        {"...#...", "...#...", "#..#..#", "##.#.##", ".#####.", "..###..", "...#..."},
        {"......#", ".....#.", "#...#..", "#..#...", "#.#....", "##.....", "######."},
        {"...#...", "..##...", ".##....", "#######", ".##....", "..##...", "...#..."},
        {"######.", "##.....", "#.#....", "#..#...", "#...#..", ".....#.", "......#"},
        {"...#...", "..###..", ".#####.", "##.#.##", "#..#..#", "...#...", "...#..."},
        {".######", ".....##", "....#.#", "...#..#", "..#...#", ".#.....", "#......"},
        {"...#...", "...##..", "....##.", "#######", "....##.", "...##..", "...#..."},
        {"#......", ".#.....", "..#...#", "...#..#", "....#.#", ".....##", ".######"}};

    final GuiGraphicsExtractor g;
    final Size z;
    final Look k;
    /** 鼠标在哪个像素。不在能点的地方时是负数。 */
    int mx, my;

    Brush(GuiGraphicsExtractor g, Look look, int guiX, int guiY) {
        this.g = g;
        this.z = Size.now();
        this.k = look;
        this.mx = guiX * z.grid;
        this.my = guiY * z.grid;
        Ink.begin();
        push();
    }

    private void push() {
        g.pose().pushMatrix();
        g.pose().scale(1f / z.grid, 1f / z.grid);
    }

    void done() {
        g.pose().popMatrix();
    }

    boolean over(int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    void fill(int x, int y, int w, int h, int c) {
        if (w > 0 && h > 0) g.fill(x, y, x + w, y + h, c);
    }

    /** 四个角各缺一小块的方块，和游戏自己的提示框一个样子。 */
    void box(int x, int y, int w, int h, int cut, int c) {
        fill(x + cut, y, w - cut * 2, cut, c);
        fill(x, y + cut, w, h - cut * 2, c);
        fill(x + cut, y + h - cut, w - cut * 2, cut, c);
    }

    /** 带一圈细边的方块。 */
    void plate(int x, int y, int w, int h, int cut, int edge, int c) {
        box(x, y, w, h, cut, edge);
        box(x + z.hair, y + z.hair, w - z.hair * 2, h - z.hair * 2, cut, c);
    }

    void text(Ink.Face f, String s, int x, int y, int c) {
        Ink.text(g, f, s, x, y, c);
    }

    void text(Ink.Line l, int x, int y, int c) {
        Ink.text(g, l, x, y, c);
    }

    /** 放在一个高 h 的格子中间。 */
    void mid(Ink.Face f, String s, int x, int y, int h, int c) {
        Ink.text(g, f, s, x, y + (h - f.px) / 2, c);
    }

    /** 上下左右都在中间。 */
    void center(Ink.Face f, String s, int x, int y, int w, int h, int c) {
        mid(f, s, x + (w - Ink.width(f, s)) / 2, y, h, c);
    }

    /** 好几行，每行高 step。 */
    void lines(List<Ink.Line> l, int x, int y, int step, int c) {
        for (int i = 0; i < l.size(); i++) Ink.text(g, l.get(i), x, y + i * step + (step - l.get(i).face.px) / 2, c);
    }

    /** 小图案占几个像素宽、高。 */
    static int wide(String[] p, int cell) {
        return p[0].length() * cell;
    }

    static int high(String[] p, int cell) {
        return p.length * cell;
    }

    /** 画一个小图案，cell 是一格几个像素。 */
    void icon(String[] p, int x, int y, int cell, int c) {
        for (int r = 0; r < p.length; r++)
            for (int a = 0, b; a < p[r].length(); a = b) {
                b = a + 1;
                if (p[r].charAt(a) != '#') continue;
                while (b < p[r].length() && p[r].charAt(b) == '#') b++;
                fill(x + a * cell, y + r * cell, (b - a) * cell, cell, c);
            }
    }

    /** 小图案放在格子正中间。 */
    void icon(String[] p, int x, int y, int w, int h, int cell, int c) {
        icon(p, x + (w - wide(p, cell)) / 2, y + (h - high(p, cell)) / 2, cell, c);
    }

    /** 画一个游戏里的物品，左上角在 x、y，占 size 个像素。要进了世界才能用，主菜单里物品还没准备好。 */
    void item(Item i, int x, int y, int size) {
        float q = size / 16f;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(q, q);
        g.item(i.getDefaultInstance(), 0, 0);
        g.pose().popMatrix();
    }

    /** 画一张照片，拉到这么大。 */
    void picture(Shot.Picture p, int x, int y, int w, int h) {
        g.blit(RenderPipelines.GUI_TEXTURED, p.id(), x, y, 0, 0, w, h, p.wide(), p.high(), p.wide(), p.high());
    }

    /** 只在这一块里画。坐标要先用 Size.snap 对齐过。 */
    void clip(int x, int y, int w, int h) {
        done();
        g.enableScissor(x / z.grid, y / z.grid, (x + w) / z.grid, (y + h) / z.grid);
        push();
    }

    void unclip() {
        g.disableScissor();
    }
}
