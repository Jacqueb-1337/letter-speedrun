package me.jacqueb.letterspeedrun.mixin;

import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ScreenEffectRenderer.class)
public interface ScreenEffectRendererAccessor {
    @Accessor("itemActivationItem") void letterspeedrun$setActivationItem(ItemStack stack);
    @Accessor("itemActivationTicks") int letterspeedrun$getActivationTicks();
    @Accessor("itemActivationTicks") void letterspeedrun$setActivationTicks(int ticks);
}
