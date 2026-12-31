package dadou.banyun;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dadou.banyun.core.Chamber;
import dadou.banyun.core.Work;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** 读写每个账号的设置文件：meteor-client/dadou-banyun/账号名.json */
public final class Store {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson LINE = new GsonBuilder().disableHtmlEscaping().create();

    private final Path dir;

    /** 这个插件自己的文件夹。 */
    public Path dir() {
        return dir;
    }
    /** 等着写的，同一个账号只留最新的一份。 */
    private final Map<String, String> waiting = new LinkedHashMap<>();
    private final Object writing = new Object();
    private volatile String problem;

    public Store(Path dir) {
        this.dir = dir;
        // 关游戏时把没写完的写完
        Runtime.getRuntime().addShutdownHook(new Thread(this::flush, "dadou-banyun-save"));
    }

    private Path file(String name) {
        return dir.resolve(name.replaceAll("[^A-Za-z0-9_]", "_") + ".json");
    }

    /** 读不到或文件坏了就返回全新的默认设置。坏文件会改名留着，不会直接覆盖。 */
    public Account load(String name) {
        flush();
        Path f = file(name);
        if (!Files.exists(f)) return new Account().fix();
        try {
            Account a = read(f);
            if (a != null) return a;
        } catch (IOException | JsonParseException e) {
            try {
                Files.move(f, f.resolveSibling(f.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // 改名失败就算了
            }
        }
        return new Account().fix();
    }

    private volatile Set<String> names = Set.of();
    private long looked;

    /** 这台电脑上用过这个插件的账号，都是小写。一分钟在后台看一次。 */
    public Set<String> names() {
        long now = System.nanoTime();
        if (looked == 0 || now - looked > 60_000_000_000L) {
            looked = now;
            Work.run(() -> {
                Set<String> l = new HashSet<>();
                try (Stream<Path> s = Files.list(dir)) {
                    // hunt.json 和 phone.json 是两个号共用的设置，不是账号。名字里有别的符号的也不是账号
                    s.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".json")).map(f -> f.substring(0, f.length() - 5).toLowerCase(Locale.ROOT))
                        .filter(f -> f.matches("[a-z0-9_]{2,16}") && !f.equals("hunt") && !f.equals("phone")).forEach(l::add);
                    names = Set.copyOf(l);
                } catch (IOException e) {
                    // 文件夹还没有，下次再看
                }
                return null;
            });
        }
        return names;
    }

    /** 偷看另一个号存的设置（同一个文件夹才有）。没有返回 null。 */
    public Account peek(String name) {
        if (name.isEmpty()) return null;
        try {
            Path f = file(name);
            return Files.exists(f) ? read(f) : null;
        } catch (IOException | JsonParseException e) {
            return null;
        }
    }

    private static Account read(Path f) throws IOException {
        Account a = GSON.fromJson(Files.readString(f), Account.class);
        return a == null ? null : a.fix();
    }

    /** 存设置。写文件在后台做，画面不用等硬盘。 */
    public void save(String name, Account a) {
        String text = GSON.toJson(a);
        synchronized (waiting) {
            waiting.put(name, text);
        }
        Work.run(() -> {
            flush();
            return null;
        });
    }

    /** 上一次没存上的原因，问过一次就清掉。都存上了返回 null。 */
    public String problem() {
        String s = problem;
        problem = null;
        return s;
    }

    /** 把等着写的马上写完。 */
    public void flush() {
        synchronized (writing) {
            Map<String, String> now;
            synchronized (waiting) {
                now = new LinkedHashMap<>(waiting);
                waiting.clear();
            }
            now.forEach(this::write);
        }
    }

    /** 先写临时文件再替换，写到一半断电也不会丢设置。 */
    private void write(String name, String text) {
        try {
            Files.createDirectories(dir);
            Path f = file(name), t = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(t, text);
            Files.move(t, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            problem = String.valueOf(e.getMessage());
        }
    }

    // ---- 珍珠点在两个号之间传的时候写成一行

    public static String line(Chamber c) {
        return LINE.toJson(c);
    }

    public static Chamber chamber(String line) {
        try {
            return Account.good(LINE.fromJson(line, Chamber.class));
        } catch (JsonParseException e) {
            return null;
        }
    }
}
