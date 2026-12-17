package com.aph.ingredientsearch;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Adds a search box to LOTMCraft's Ingredient Encyclopedia. Client-side only.
 *
 * Nothing here is compiled against LOTMCraft: the encyclopedia screen is recognised by class name and
 * the ingredient list is read from the item registry when the book opens, so new ingredients show up
 * in search automatically and a LOTMCraft update can't crash the game through this addon.
 */
@Mod(value = IngredientSearch.MOD_ID, dist = Dist.CLIENT)
public class IngredientSearch {
    public static final String MOD_ID = "ingredientsearch";

    public IngredientSearch() {
        NeoForge.EVENT_BUS.register(EncyclopediaSearchHandler.class);
    }
}
