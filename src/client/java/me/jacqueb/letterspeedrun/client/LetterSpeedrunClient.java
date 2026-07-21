package me.jacqueb.letterspeedrun.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import me.jacqueb.letterspeedrun.LetterSpeedrunItems;
import me.jacqueb.letterspeedrun.StoplightPayload;
import me.jacqueb.letterspeedrun.mixin.GameRendererAccessor;
import me.jacqueb.letterspeedrun.mixin.ScreenEffectRendererAccessor;

public final class LetterSpeedrunClient implements ClientModInitializer {
    private static boolean holding;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(StoplightPayload.TYPE, (payload, context) -> apply(payload.state()));
    }

    /** Used by the renderer mixin to stop vanilla's timer at its natural midpoint. */
    public static boolean shouldHoldStoplight() {
        return holding;
    }

    private static void apply(String state) {
        Minecraft client = Minecraft.getInstance();
        if (client.gameRenderer == null) return;
        if (state.equals("dismiss")) {
            holding = false;
            return;
        }
        Item item = switch (state) {
            case "red" -> LetterSpeedrunItems.STOPLIGHT_RED;
            case "yellow" -> LetterSpeedrunItems.STOPLIGHT_YELLOW;
            case "green" -> LetterSpeedrunItems.STOPLIGHT_GREEN;
            default -> LetterSpeedrunItems.STOPLIGHT_EMPTY;
        };
        ScreenEffectRendererAccessor effect = (ScreenEffectRendererAccessor) ((GameRendererAccessor) client.gameRenderer).letterspeedrun$getScreenEffectRenderer();
        if (!holding) {
            client.gameRenderer.displayItemActivation(new ItemStack(item));
            holding = true;
        } else effect.letterspeedrun$setActivationItem(new ItemStack(item));
        if (state.equals("green")) {
            holding = false;
        }
    }
}
