package dadou.pushui;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import net.minecraft.command.CommandSource;

/** 聊天栏指令：.pushui 开关，.pushui 20 只铺 20 格，.pushui scan 只看不动手。 */
public final class PushuiCommand extends Command {
    private final PushuiModule module;

    public PushuiCommand(PushuiModule module) {
        super("pushui", "铺水：不带参数是开关，后面写数字就是铺几格，scan 是只看不动手。");
        this.module = module;
    }

    @Override
    public void build(LiteralArgumentBuilder<CommandSource> builder) {
        builder.executes(c -> {
            module.toggle();
            return SINGLE_SUCCESS;
        });
        builder.then(literal("scan").executes(c -> {
            module.scan();
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("stop").executes(c -> {
            if (module.isActive()) module.toggle();
            return SINGLE_SUCCESS;
        }));
        builder.then(argument("n", IntegerArgumentType.integer(1)).executes(c -> {
            if (module.isActive()) module.toggle();
            module.once = c.getArgument("n", Integer.class);
            module.toggle();
            return SINGLE_SUCCESS;
        }));
    }
}
