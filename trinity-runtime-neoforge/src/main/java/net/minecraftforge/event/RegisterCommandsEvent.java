package net.minecraftforge.event;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/** Forge RegisterCommandsEvent shim bridged from NeoForge RegisterCommandsEvent. */
public class RegisterCommandsEvent {
    private final CommandDispatcher<CommandSourceStack> dispatcher;
    private final Commands.CommandSelection environment;
    private final CommandBuildContext context;

    public RegisterCommandsEvent(
        CommandDispatcher<CommandSourceStack> dispatcher,
        Commands.CommandSelection environment,
        CommandBuildContext context
    ) {
        this.dispatcher = dispatcher;
        this.environment = environment;
        this.context = context;
    }

    public CommandDispatcher<CommandSourceStack> getDispatcher() {
        return dispatcher;
    }

    public Commands.CommandSelection getCommandSelection() {
        return environment;
    }

    public CommandBuildContext getBuildContext() {
        return context;
    }
}
