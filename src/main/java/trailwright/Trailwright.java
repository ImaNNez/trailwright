package trailwright;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Server-side only: players joining do not need this mod. */
public class Trailwright implements ModInitializer {
    static final String WAND = "Trail Wand";
    static final Map<UUID, Session> SESSIONS = new HashMap<>();
    static long ticks;

    @Override
    public void onInitialize() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> use(player, level, hand));
        UseItemCallback.EVENT.register((player, level, hand) -> use(player, level, hand));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer p) || !holdsWand(p))
                return InteractionResult.PASS;
            session(p).attack(p, pos);
            return InteractionResult.SUCCESS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ticks++;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                Session s = SESSIONS.get(p.getUUID());
                if (s != null) s.tick(p);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Session s = SESSIONS.get(handler.player.getUUID());
            if (s != null) s.forget();
        });
        // so one singleplayer world's undo never applies to another
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SESSIONS.clear());
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
                Commands.literal("trail")
                        .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .executes(c -> { giveWand(c.getSource().getPlayerOrException()); return 1; })
                        .then(Commands.literal("menu").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); session(p).openMenu(p); return 1; }))
                        .then(Commands.literal("build").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); session(p).build(p); return 1; }))
                        .then(Commands.literal("undo").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); session(p).undo(p); return 1; }))
                        .then(Commands.literal("clear").executes(c -> { ServerPlayer p = c.getSource().getPlayerOrException(); session(p).clearPoints(p); return 1; }))));
    }

    private static InteractionResult use(Player player, Level level, InteractionHand hand) {
        if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer p) || !holdsWand(p))
            return InteractionResult.PASS;
        session(p).use(p);
        return InteractionResult.SUCCESS;
    }

    static Session session(ServerPlayer p) {
        return SESSIONS.computeIfAbsent(p.getUUID(), id -> new Session());
    }

    /** True only for creative players and operators, so a renamed blaze rod is useless to others. */
    static boolean holdsWand(ServerPlayer p) {
        return isWand(p.getMainHandItem())
                && (p.hasInfiniteMaterials() || p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
    }

    static boolean isWand(ItemStack stack) {
        return stack.is(Items.BLAZE_ROD) && stack.getHoverName().getString().equals(WAND);
    }

    private static void giveWand(ServerPlayer p) {
        boolean has = false;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) has |= isWand(p.getInventory().getItem(i));
        if (!has) {
            ItemStack wand = new ItemStack(Items.BLAZE_ROD);
            wand.set(DataComponents.CUSTOM_NAME, Component.literal(WAND));
            p.addItem(wand);
        }
        session(p);
        p.sendSystemMessage(Component.literal("Hold the Trail Wand. Right-click: add or drag points. Sneak + right-click: menu."), false);
    }
}
