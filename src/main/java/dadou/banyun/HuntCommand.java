package dadou.banyun;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dadou.banyun.ui.Panel;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.utils.Utils;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

/** 聊天栏指令：.狩猎 打开面板，.狩猎 开始 / 停止，.狩猎 自救 是 navigator 卡住了马上帮它，.狩猎 路线 是阶段飞行。 */
public final class HuntCommand extends Command {
    private final HuntModule hunt;
    private final BanyunModule haul;

    public HuntCommand(HuntModule hunt, BanyunModule haul) {
        super("dadou-hunt", "DaDou 大豆的狩猎助手：.狩猎 开始 / 停止 / 自救", "狩猎");
        this.hunt = hunt;
        this.haul = haul;
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        // 指令执行时聊天栏还没关，交给 Meteor 等它关掉再打开面板
        builder.executes(context -> {
            if (mc.player != null) Utils.screenToOpen = Panel.hunt(haul);
            return SINGLE_SUCCESS;
        });
        for (String s : new String[]{"开始", "start"}) builder.then(literal(s).executes(context -> {
            if (!hunt.isActive()) hunt.toggle();
            return SINGLE_SUCCESS;
        }));
        for (String s : new String[]{"自救", "rescue"}) builder.then(literal(s).executes(context -> {
            if (!hunt.rescueNow()) hunt.warn("现在没有要救的：navigator 没在地狱里飞，或者已经在救了");
            return SINGLE_SUCCESS;
        }));
        for (String s : new String[]{"停止", "stop"}) builder.then(literal(s).executes(context -> {
            if (hunt.isActive()) hunt.toggle();
            return SINGLE_SUCCESS;
        }));
        // 阶段飞行：.狩猎 路线 加 1200 -3400 / 开始 / 停 / 下一个 / 删 2 / 清空
        for (String s : new String[]{"路线", "route"}) {
            LiteralArgumentBuilder<ClientSuggestionProvider> r = literal(s).executes(context -> run(hunt::routeSay));
            for (String a : new String[]{"开始", "继续", "start"}) r.then(literal(a).executes(context -> run(() -> warn(hunt.stages().start(false)))));
            for (String a : new String[]{"从头", "restart"}) r.then(literal(a).executes(context -> run(() -> warn(hunt.stages().start(true)))));
            for (String a : new String[]{"停", "停下", "stop"}) r.then(literal(a).executes(context -> run(() -> hunt.stages().stop())));
            for (String a : new String[]{"下一个", "下一段", "next"}) r.then(literal(a).executes(context -> run(() -> warn(hunt.stages().skip()))));
            for (String a : new String[]{"清空", "clear"}) r.then(literal(a).executes(context -> run(() -> {
                hunt.stages().clear();
                hunt.info("路线清空了");
            })));
            for (String a : new String[]{"加", "add"}) r.then(literal(a).then(argument("x z", StringArgumentType.greedyString()).executes(context -> run(() -> {
                String no = hunt.stages().add(StringArgumentType.getString(context, "x z"));
                if (no.isEmpty()) hunt.info("加上了，现在一共 " + hunt.stages().route().data().stops.size() + " 个点");
                else hunt.warn("没加上：" + no);
            }))));
            for (String a : new String[]{"删", "remove"}) r.then(literal(a).then(argument("第几个", IntegerArgumentType.integer(1)).executes(context -> run(() -> {
                hunt.stages().remove(IntegerArgumentType.getInteger(context, "第几个") - 1);
                hunt.routeSay();
            }))));
            builder.then(r);
        }
    }

    private int run(Runnable r) {
        haul.safe(r);
        return SINGLE_SUCCESS;
    }

    private void warn(String s) {
        if (!s.isEmpty()) hunt.warn(s);
    }
}
