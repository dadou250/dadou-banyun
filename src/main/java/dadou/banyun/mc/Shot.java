package dadou.banyun.mc;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import dadou.banyun.core.Work;
import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 给找到的地方拍照，存在 pictures 文件夹里；面板要看的时候再读出来。 */
public final class Shot {
    /** 存多大。面板里最大也就画这么大，一张两三百 KB。 */
    private static final int WIDE = 640, HIGH = 360;
    /** 同时最多放几张在显存里。 */
    private static final int HOLD = 16;

    /** 一张能画的照片。 */
    public record Picture(Identifier id, int wide, int high) {
    }

    private final Path dir;
    private final Map<String, Picture> ready = new LinkedHashMap<>(16, 0.75f, true);
    private final Set<String> loading = new HashSet<>(), missing = new HashSet<>();
    private final ConcurrentLinkedQueue<Runnable> later = new ConcurrentLinkedQueue<>();
    /** 等着拍的：下一次画完世界、还没画手和界面的时候拍，照片上就只有风景。 */
    private String want;
    private Consumer<String> then;

    public Shot(Path dir) {
        this.dir = dir;
    }

    public boolean busy() {
        return want != null;
    }

    /** 拍一张。存好以后在游戏线程里告诉 done 文件名。 */
    public void take(String name, Consumer<String> done) {
        want = name;
        then = done;
    }

    /** 世界刚画完的时候叫。 */
    public void frame() {
        if (want == null) return;
        String name = want;
        Consumer<String> done = then;
        want = null;
        RenderTarget t = mc.gameRenderer.mainRenderTarget();
        try {
            Screenshot.takeScreenshot(t, image -> Work.run(() -> {
                save(image, name, done);
                return null;
            }));
        } catch (RuntimeException e) {
            MeteorClient.LOG.warn("大豆狩猎：照片没拍成", e);
        }
    }

    private void save(NativeImage image, String name, Consumer<String> done) {
        try (image; NativeImage small = new NativeImage(WIDE, HIGH, false)) {
            // 屏幕不是 16 比 9 的话，只要中间那一块
            int w = image.getWidth(), h = image.getHeight(), cw = Math.min(w, h * WIDE / HIGH), ch = Math.min(h, w * HIGH / WIDE);
            image.resizeSubRectTo((w - cw) / 2, (h - ch) / 2, cw, ch, small);
            Files.createDirectories(dir);
            small.writeToFile(dir.resolve(name));
            later.add(() -> {
                drop(name);
                missing.remove(name);
                done.accept(name);
            });
        } catch (IOException | RuntimeException e) {
            MeteorClient.LOG.warn("大豆狩猎：照片没存上", e);
        }
    }

    public void tick() {
        for (Runnable r; (r = later.poll()) != null; ) r.run();
    }

    /** 要画的照片。还没读好返回 null，读好以后再叫就有了。 */
    public Picture get(String name) {
        if (name.isEmpty() || missing.contains(name)) return null;
        Picture p = ready.get(name);
        if (p != null || !loading.add(name)) return p;
        Work.run(() -> {
            NativeImage i;
            try (InputStream in = Files.newInputStream(dir.resolve(name))) {
                i = NativeImage.read(in);
            } catch (IOException | RuntimeException e) {
                later.add(() -> {
                    loading.remove(name);
                    missing.add(name);
                });
                return null;
            }
            later.add(() -> put(name, i));
            return null;
        });
        return null;
    }

    private void put(String name, NativeImage i) {
        loading.remove(name);
        Identifier id = Identifier.fromNamespaceAndPath("dadou-banyun", "picture/" + name.replaceAll("[^a-z0-9._-]", "_"));
        int w = i.getWidth(), h = i.getHeight();
        mc.getTextureManager().register(id, new DynamicTexture(() -> "dadou " + name, i));
        ready.put(name, new Picture(id, w, h));
        while (ready.size() > HOLD) drop(ready.keySet().iterator().next());
    }

    private void drop(String name) {
        Picture p = ready.remove(name);
        if (p != null) mc.getTextureManager().release(p.id);
    }

    /** 关掉面板以后都放掉，不占显存。 */
    public void clear() {
        for (String s : ready.keySet().toArray(String[]::new)) drop(s);
        missing.clear();
    }

    /** 这条不要了，照片也删掉。 */
    public void delete(String name) {
        if (name.isEmpty() || !name.matches("[a-z0-9-]+\\.png")) return;
        drop(name);
        Work.run(() -> {
            Files.deleteIfExists(dir.resolve(name));
            return null;
        });
    }
}
