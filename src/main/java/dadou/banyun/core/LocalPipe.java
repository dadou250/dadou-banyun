package dadou.banyun.core;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 本机直连。两个客户端在同一台电脑上，用 127.0.0.1 直接传指令，不经过 2b2t。
 * 只监听本机回环地址，局域网和外网都连不进来。
 * 珍珠号当服务端，搬运号当客户端，断了会自动重连。
 */
public final class LocalPipe implements AutoCloseable {
    private static final int READ_TIMEOUT_MS = 12_000;

    private final boolean server;
    private final int port;
    private final ConcurrentLinkedQueue<String> in = new ConcurrentLinkedQueue<>();
    private final LinkedBlockingQueue<String> out = new LinkedBlockingQueue<>(2000);

    private volatile boolean closed;
    private volatile boolean closing;
    private volatile Socket socket;
    private volatile ServerSocket listener;
    private volatile String problem;
    private volatile int epoch;

    public LocalPipe(boolean server, int port) {
        this.server = server;
        this.port = port;
        Thread t = new Thread(this::run, "dadou-banyun-link");
        t.setDaemon(true);
        t.start();
    }

    public boolean connected() {
        Socket s = socket;
        return s != null && !s.isClosed();
    }

    /** 每重新连上一次加一，用来判断要不要重新打招呼。 */
    public int epoch() {
        return epoch;
    }

    public String problem() {
        return problem;
    }

    public void send(String line) {
        if (connected()) out.offer(line);
    }

    public String poll() {
        return in.poll();
    }

    /** 断开当前这条连接，后台会自己重连。 */
    public void kick() {
        shut(socket);
        in.clear();
    }

    /** 关闭。先留半秒把最后几条指令（比如「暂停」）发完。 */
    @Override
    public void close() {
        if (closing) return;
        closing = true;
        Thread t = new Thread(() -> {
            for (int i = 0; i < 10 && connected() && !out.isEmpty(); i++) nap(50);
            nap(50);
            closed = true;
            shut(socket);
            ServerSocket l = listener;
            if (l != null) try {
                l.close();
            } catch (IOException ignored) {
            }
        }, "dadou-banyun-link-close");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        while (!closed) {
            try {
                if (server) serveOnce();
                else serve(dial());
            } catch (IOException e) {
                if (closed) return;
                problem = server ? "端口 " + port + " 打不开（" + e.getMessage() + "）" : null;
            }
            if (!closed) nap(1500);
        }
    }

    private Socket dial() throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000);
        return s;
    }

    private void serveOnce() throws IOException {
        try (ServerSocket l = new ServerSocket()) {
            l.setReuseAddress(true); // 重开游戏后端口能马上再用
            l.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2);
            listener = l;
            problem = null;
            while (!closed) {
                Socket s = l.accept();
                try {
                    serve(s);
                } catch (IOException ignored) {
                    // 对面断开了，继续等下一次连接
                }
            }
        } finally {
            listener = null;
        }
    }

    private void serve(Socket s) throws IOException {
        s.setTcpNoDelay(true);
        s.setSoTimeout(READ_TIMEOUT_MS);
        in.clear();
        out.clear();
        socket = s;
        epoch++;
        Thread w = new Thread(() -> write(s), "dadou-banyun-link-write");
        w.setDaemon(true);
        w.start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (!closed && (line = r.readLine()) != null) {
                if (line.length() < 200_000 && in.size() < 5000) in.add(line);
            }
        } finally {
            shut(s);
            if (socket == s) socket = null;
        }
    }

    private void write(Socket s) {
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8))) {
            while (!closed && !s.isClosed()) {
                String line = out.poll(300, TimeUnit.MILLISECONDS);
                if (line == null) continue;
                w.write(line);
                w.write('\n');
                if (out.isEmpty()) w.flush();
            }
        } catch (IOException e) {
            shut(s);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void shut(Socket s) {
        if (s != null) try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    private static void nap(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
