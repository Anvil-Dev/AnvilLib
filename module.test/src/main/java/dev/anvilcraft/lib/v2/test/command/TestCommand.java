package dev.anvilcraft.lib.v2.test.command;

import com.mojang.brigadier.context.CommandContext;
import dev.anvilcraft.lib.v2.explosion.ExplosionExecutor;
import dev.anvilcraft.lib.v2.test.AnvilLibTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = AnvilLibTest.MOD_ID)
public class TestCommand {
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(
            Commands.literal("anvillib").then(
                Commands.literal("test").then(
                    Commands.literal("explosion")
                        .then(
                            Commands.argument("radius", IntegerArgument.integer(1, 8192)).then(
                                Commands.argument("breaksPerTick", IntegerArgument.integer(1, 8192)).then(
                                    Commands.argument("probabilityRadius", IntegerArgument.integer(1, 8192)).then(
                                        Commands.argument("meltingRadius", IntegerArgument.integer(1, 8192)).executes(TestCommand::explosionAdvanced)
                                    )
                                )
                            )
                        )
                ).then(
                    Commands.literal("flatten-loop").executes(FlattenLoopTest::run)
                )
            )
        );
    }

    public static int explosionAdvanced(CommandContext<CommandSourceStack> context) {
        int radius = IntegerArgument.getInteger(context, "radius");
        int breaksPerTick = IntegerArgument.getInteger(context, "breaksPerTick");
        int probabilityRadius = IntegerArgument.getInteger(context, "probabilityRadius");
        int meltingRadius = IntegerArgument.getInteger(context, "meltingRadius");
        
        ExplosionExecutor.create()
            .radius(radius)
            .maxBreakPreTick(breaksPerTick)
            .probabilityRadius(probabilityRadius)
            .meltingRadius(meltingRadius)
            .executor(context.getSource().getEntity())
            .execute(context.getSource().getLevel(), BlockPos.containing(context.getSource().getPosition()));
        return 1;
    }
}
