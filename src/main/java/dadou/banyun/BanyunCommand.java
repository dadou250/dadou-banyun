package dadou.banyun;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.ui.Panel;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.utils.Utils;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;

/** 聊天栏指令：.搬运 或 .banyun，后面跟中文或英文都行。 */
public final class BanyunCommand extends Command {
    private final BanyunModule module;

    public BanyunCommand(BanyunModule module) {
        super("banyun", "DaDou 大豆的物资搬运助手：.搬运 开始 / 暂停 / 继续 / 停止 / 拉珍珠", "搬运");
        this.module = module;
    }

    @Override
    public void build(LiteralArgumentBuilder<ClientSuggestionProvider> builder) {
        builder.executes(context -> {
            panel();
            return SINGLE_SUCCESS;
        });
        order(builder, Order.START, "开始", "start");
        order(builder, Order.PAUSE, "暂停", "pause");
        order(builder, Order.RESUME, "继续", "resume");
        order(builder, Order.STOP, "停止", "stop");
        order(builder, Order.PULL, "拉珍珠", "pull");
        for (String s : new String[]{"字体", "font"})
            builder.then(literal(s).executes(context -> {
                if (on()) module.safe(module::flipFont);
                return SINGLE_SUCCESS;
            }));
        for (String s : new String[]{"对方", "partner"})
            builder.then(literal(s).then(argument("name", StringArgumentType.word()).executes(context -> {
                partner(StringArgumentType.getString(context, "name"));
                return SINGLE_SUCCESS;
            })));
    }

    private void order(LiteralArgumentBuilder<ClientSuggestionProvider> builder, Order o, String... names) {
        for (String s : names)
            builder.then(literal(s).executes(context -> {
                if (on()) module.safe(() -> module.session().order(o));
                return SINGLE_SUCCESS;
            }));
    }

    private boolean on() {
        if (module.isActive()) return true;
        module.warn("插件还没开。先在 Meteor 菜单的「DaDou 大豆」分类里打开它");
        return false;
    }

    /** 指令执行时聊天栏还没关，交给 Meteor 等它关掉再打开面板。 */
    private void panel() {
        if (on() && mc.player != null) Utils.screenToOpen = Panel.open(module);
    }

    private void partner(String name) {
        if (!on()) return;
        module.account().partner = name;
        module.save();
        module.info("记下了：另一个号是 " + name);
    }
}
