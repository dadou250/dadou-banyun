package dadou.banyun.core;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

/** 后台线程。只拿来做纯计算和读写文件，绝不碰游戏里的东西，这样画面不用等它。 */
public final class Work {
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dadou-banyun-work");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    /** 离线测试用：不开线程，当场做完。 */
    public static boolean inline;

    private Work() {
    }

    public static <T> Future<T> run(Callable<T> c) {
        if (!inline) return POOL.submit(c);
        FutureTask<T> f = new FutureTask<>(c);
        f.run();
        return f;
    }

    /** 拿结果。做的时候出错了返回 null。 */
    public static <T> T get(Future<T> f) {
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }
}
