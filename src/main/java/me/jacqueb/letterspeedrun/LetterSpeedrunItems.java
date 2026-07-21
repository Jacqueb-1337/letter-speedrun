package me.jacqueb.letterspeedrun;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

public final class LetterSpeedrunItems {
    public static final Item STOPLIGHT_EMPTY = register("stoplight_empty");
    public static final Item STOPLIGHT_RED = register("stoplight_red");
    public static final Item STOPLIGHT_YELLOW = register("stoplight_yellow");
    public static final Item STOPLIGHT_GREEN = register("stoplight_green");

    private static Item register(String name) {
        Identifier id = Identifier.fromNamespaceAndPath(LetterSpeedrunMod.MOD_ID, name);
        Item item = new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)));
        return Registry.register(BuiltInRegistries.ITEM, id, item);
    }

    private LetterSpeedrunItems() { }
}
