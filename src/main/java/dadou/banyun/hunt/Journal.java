package dadou.banyun.hunt;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 基地本子的文件，一行一件事，只在后面接着写。2b2t 的叫 book.jsonl，别的服务器各有各的，不会混在一起。
 *
 * 两个窗口用同一个文件。每次先读别人新写的，再把自己的接上去，中间用另一个小文件当锁，不会写乱。
 * 这里一直留着一份照文件里的顺序做出来的本子；别人写了新的，就把它抄一份交回去换上。
 * 写到一半断电，最多坏最后一行，前面的都还在。除了 news，全部在后台线程里做。
 */
public final class Journal {
    private static final String HEAD = "#大豆的狩猎本子 ";
    /** 旧行多到这个数，又比留下来的多好几倍，就整个重写一遍。 */
    private static final int MANY = 1000, TIMES = 3;
    /** 手机响过的只记最近这么多条。 */
    private static final int RANG = 500;

    /** 同一个地方已经往手机上发过了。两个窗口都看这个，只响一次。 */
    static final class Rang {
        String dim = "";
        int x, z, level;
        long at;
    }

    private static final class RangLine {
        Rang rang;
    }

    public final String name;
    private final Path file, lock;
    private String head = "";
    private volatile long read;
    /** 照文件里的顺序做出来的那一份。 */
    private Book base = new Book(() -> "");
    /** 文件里有几行；别人写了新的，还没抄给游戏那边。 */
    private int lines;
    private volatile boolean stale;
    private final List<Rang> rang = new ArrayList<>();

    public Journal(Path dir, String name) {
        this.name = name;
        this.file = dir.resolve(name + ".jsonl");
        this.lock = dir.resolve(name + ".lock");
    }

    private interface Job<T> {
        T run() throws IOException;
    }

    private synchronized <T> T locked(Job<T> job) throws IOException {
        Files.createDirectories(file.getParent());
        try (FileChannel c = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock l = c.lock()) {
            return job.run();
        }
    }

    /** 打开本子：读完全部。旧行太多就顺手整理一下。 */
    public Book open() throws IOException {
        return locked(() -> {
            fresh();
            if (lines > MANY && lines > base.size() * TIMES) tidy();
            stale = false;
            return base.copy();
        });
    }

    /**
     * 把自己做的事写上去。
     *
     * @return 另一个窗口也写了新的，就返回重新做出来的一份；没有就是 null，自己手上那份已经是对的
     */
    public Book sync(List<Book.Event> mine) throws IOException {
        return locked(() -> {
            fresh();
            List<String> l = new ArrayList<>();
            for (Book.Event e : mine) l.add(Book.line(e));
            append(l);
            for (Book.Event e : mine) base.apply(e);
            if (!stale) return null;
            stale = false;
            return base.copy();
        });
    }

    /** 有没有别人写了新的。不用上锁，只看一眼大小。问能不能响的时候已经顺手读进来了的，也算。 */
    public boolean news() {
        if (stale) return true;
        try {
            return Files.exists(file) && Files.size(file) != read;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 想往手机上发一条。同一个地方、同样要紧的已经发过，就不发了。
     *
     * @return 轮到我发
     */
    public boolean claim(String dim, int x, int z, int level, long now) throws IOException {
        return locked(() -> {
            fresh();
            for (Rang r : rang) if (r.level >= level && r.dim.equals(dim) && Math.abs(r.x - x) <= 200 && Math.abs(r.z - z) <= 200) return false;
            Rang r = new Rang();
            r.dim = dim;
            r.x = x;
            r.z = z;
            r.level = level;
            r.at = now;
            append(List.of(line(r)));
            rang.add(r);
            return true;
        });
    }

    private static String line(Rang r) {
        RangLine q = new RangLine();
        q.rang = r;
        return Book.GSON.toJson(q);
    }

    /** 把文件里新来的都做一遍。 */
    private void fresh() throws IOException {
        for (String s : lines()) {
            lines++;
            if (s.startsWith("{\"rang\"")) {
                try {
                    RangLine q = Book.GSON.fromJson(s, RangLine.class);
                    if (q != null && q.rang != null && q.rang.dim != null) rang.add(q.rang);
                } catch (RuntimeException e) {
                    // 坏掉的一行，跳过
                }
                continue;
            }
            Book.Event e = Book.read(s);
            if (e == null) continue;
            base.apply(e);
            stale = true;
        }
    }

    /** 从上次读到的地方往后，新来的每一行。文件被整理过的话，从头再读、从头再做。 */
    private List<String> lines() throws IOException {
        if (!Files.exists(file)) return List.of();
        List<String> l = new ArrayList<>();
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            String h = first(f);
            if (!h.equals(head) || f.length() < read) {
                head = h;
                read = 0;
                lines = 0;
                base = new Book(() -> "");
                rang.clear();
                stale = true;
            }
            long n = f.length() - read;
            if (n <= 0) return l;
            byte[] b = new byte[(int) Math.min(n, Integer.MAX_VALUE - 8)];
            f.seek(read);
            f.readFully(b);
            read += b.length;
            for (String s : new String(b, StandardCharsets.UTF_8).split("\n")) if (!s.isBlank() && !s.startsWith("#")) l.add(s.strip());
        }
        return l;
    }

    private static String first(RandomAccessFile f) throws IOException {
        byte[] b = new byte[(int) Math.min(200, f.length())];
        f.seek(0);
        f.readFully(b);
        int n = 0;
        while (n < b.length && b[n] != '\n') n++;
        return new String(b, 0, n, StandardCharsets.UTF_8);
    }

    /** 整个重新写一遍，把改来改去的旧行去掉。 */
    private void tidy() throws IOException {
        List<Book.Event> whole = base.whole();
        List<Rang> late = new ArrayList<>(rang.subList(Math.max(0, rang.size() - RANG), rang.size()));
        String h = HEAD + UUID.randomUUID();
        StringBuilder b = new StringBuilder(h).append('\n');
        for (Book.Event e : whole) b.append(Book.line(e)).append('\n');
        for (Rang r : late) b.append(line(r)).append('\n');
        Path t = file.resolveSibling(name + ".jsonl.tmp");
        Files.writeString(t, b);
        Files.move(t, file, StandardCopyOption.REPLACE_EXISTING);
        // 自己也照新文件从头做一遍，和别人读到的一样
        head = "";
        fresh();
    }

    private void append(List<String> l) throws IOException {
        if (l.isEmpty()) return;
        StringBuilder b = new StringBuilder();
        String h = null;
        if (!Files.exists(file) || Files.size(file) == 0) {
            b.append(h = HEAD + UUID.randomUUID()).append('\n');
            // 开着游戏的时候文件被删了：手上还有一份，整个补回去
            if (base.size() > 0) for (Book.Event e : base.whole()) b.append(Book.line(e)).append('\n');
        }
        else if (broken()) b.append('\n');
        for (String s : l) b.append(s).append('\n');
        Files.writeString(file, b, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (h != null) head = h;
        lines += l.size();
        read = Files.size(file);
    }

    /** 上次写到一半就断了，最后一行没有换行。 */
    private boolean broken() throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            f.seek(f.length() - 1);
            return f.read() != '\n';
        }
    }
}
