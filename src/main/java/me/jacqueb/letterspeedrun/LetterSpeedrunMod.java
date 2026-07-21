package me.jacqueb.letterspeedrun;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class LetterSpeedrunMod implements ModInitializer {
    public static final String MOD_ID = "letterspeedrun";
    private static final LetterRaceController RACE = new LetterRaceController();

    @Override
    public void onInitialize() {
        LetterSpeedrunItems.STOPLIGHT_EMPTY.toString();
        PayloadTypeRegistry.clientboundPlay().register(StoplightPayload.TYPE, StoplightPayload.CODEC);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(command()));
        ServerTickEvents.END_SERVER_TICK.register(RACE::tick);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> locked(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> locked(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> locked(player) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> locked(player) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> command() {
        return literal("letterspeedrun")
            .then(literal("join").requires(LetterSpeedrunMod::canJoin).executes(context -> join(context, true)))
            .then(literal("leave").requires(LetterSpeedrunMod::canLeave).executes(context -> join(context, false)))
            .then(literal("start").requires(LetterSpeedrunMod::canStart).executes(context -> {
                RACE.start(context.getSource());
                return 1;
            }))
            .then(literal("cancel").requires(LetterSpeedrunMod::canCancel).executes(context -> {
                RACE.cancel(context.getSource());
                return 1;
            }))
            .then(literal("stop").requires(LetterSpeedrunMod::canCancel).executes(context -> {
                RACE.cancel(context.getSource());
                return 1;
            }))
            .then(literal("settings").requires(LetterSpeedrunMod::canManage)
                .executes(context -> settings(context))
                .then(literal("environment")
                    .then(argument("mode", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            builder.suggest("nearby");
                            builder.suggest("unrestricted");
                            return builder.buildFuture();
                        })
                        .executes(context -> {
                            RACE.setEnvironmentMode(context.getSource(), StringArgumentType.getString(context, "mode"));
                            return 1;
                        }))))
            .then(literal("status").executes(context -> {
                context.getSource().sendSuccess(() -> RACE.status(), false);
                return 1;
            }));
    }

    private static int join(CommandContext<CommandSourceStack> context, boolean joining) {
        ServerPlayer player;
        try {
            player = context.getSource().getPlayerOrException();
        } catch (Exception exception) {
            context.getSource().sendFailure(Component.literal("Only a player can join or leave a race."));
            return 0;
        }
        RACE.setParticipating(player, joining);
        return 1;
    }

    private static int settings(CommandContext<CommandSourceStack> context) {
        context.getSource().sendSuccess(() -> RACE.settings(), false);
        return 1;
    }

    private static boolean canManage(CommandSourceStack source) {
        if (source.getEntity() == null) return true;
        return source.getEntity() instanceof ServerPlayer player
            && source.getServer().getPlayerList().isOp(player.nameAndId());
    }

    private static boolean canJoin(CommandSourceStack source) {
        if (RACE.isRoundUnderway()) return false;
        return !(source.getEntity() instanceof ServerPlayer player) || !RACE.isParticipant(player);
    }

    private static boolean canLeave(CommandSourceStack source) {
        if (RACE.isRoundUnderway()) return false;
        return source.getEntity() instanceof ServerPlayer player && RACE.isParticipant(player);
    }

    private static boolean canStart(CommandSourceStack source) {
        return canManage(source) && !RACE.isRoundUnderway();
    }

    private static boolean canCancel(CommandSourceStack source) {
        return canManage(source) && RACE.isRoundUnderway();
    }

    private static boolean locked(net.minecraft.world.entity.player.Player player) {
        return player instanceof ServerPlayer serverPlayer && RACE.isLocked(serverPlayer);
    }
}
