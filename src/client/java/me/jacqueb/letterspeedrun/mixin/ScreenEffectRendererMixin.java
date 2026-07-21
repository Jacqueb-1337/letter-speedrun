package me.jacqueb.letterspeedrun.mixin;

import me.jacqueb.letterspeedrun.client.LetterSpeedrunClient;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets the vanilla activation animation reach its midpoint, then pauses its own
 * timer. Unlike repeatedly restoring the counter after every tick, this causes
 * no backwards step in the rendered animation.
 */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void letterspeedrun$holdStoplightAtMidpoint(CallbackInfo ci) {
        ScreenEffectRendererAccessor effect = (ScreenEffectRendererAccessor) this;
        if (LetterSpeedrunClient.shouldHoldStoplight() && effect.letterspeedrun$getActivationTicks() <= 20) {
            ci.cancel();
        }
    }

    /**
     * Vanilla adds the render frame's partial tick to the paused integer timer.
     * Without this, a held effect advances slightly during every frame and snaps
     * back at the next game tick, which is the visible jitter.
     */
    @ModifyVariable(method = "renderItemActivationAnimation", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float letterspeedrun$removeHeldPartialTick(float partialTick) {
        return LetterSpeedrunClient.shouldHoldStoplight() ? 0.0F : partialTick;
    }
}
