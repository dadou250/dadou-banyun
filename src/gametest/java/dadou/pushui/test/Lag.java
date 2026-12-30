package dadou.pushui.test;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.ClientConnection;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/** 在客户端和服务器中间加延迟：来回的包都压几刻再放行，顺序不变。 */
final class Lag extends ChannelDuplexHandler {
    private record Held(int at, Object msg, ChannelPromise promise) {
    }

    private final ConcurrentLinkedQueue<Held> in = new ConcurrentLinkedQueue<>(), out = new ConcurrentLinkedQueue<>();
    private final int delay;
    private volatile int now;
    private volatile ChannelHandlerContext ctx;

    Lag(int delay) {
        this.delay = delay;
    }

    static Lag install(ClientConnection c, int delay) {
        for (Field f : ClientConnection.class.getDeclaredFields()) {
            if (f.getType() != Channel.class) continue;
            Channel ch;
            try {
                f.setAccessible(true);
                ch = (Channel) f.get(c);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            Lag lag = new Lag(delay);
            for (Map.Entry<String, ChannelHandler> e : ch.pipeline())
                if (e.getValue() == c) {
                    ch.pipeline().addBefore(e.getKey(), "pushui-lag", lag);
                    return lag;
                }
        }
        throw new IllegalStateException("找不到网络连接");
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        in.add(new Held(now + delay, msg, null));
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        out.add(new Held(now + delay, msg, promise));
    }

    void tick() {
        now++;
        ChannelHandlerContext c = ctx;
        if (c != null) c.channel().eventLoop().execute(() -> {
            Held h;
            while ((h = in.peek()) != null && h.at <= now) {
                in.poll();
                c.fireChannelRead(h.msg);
            }
            while ((h = out.peek()) != null && h.at <= now) {
                out.poll();
                c.write(h.msg, h.promise);
            }
            c.flush();
        });
    }
}
