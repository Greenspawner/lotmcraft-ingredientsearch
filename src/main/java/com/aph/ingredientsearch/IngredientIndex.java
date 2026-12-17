package com.aph.ingredientsearch;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Every LOTMCraft potion ingredient, read fresh from the item registry each time the encyclopedia opens.
 * Uses the same source and the same hint translation keys as the encyclopedia itself, so anything the
 * book lists is searchable without this addon knowing about it in advance.
 */
public final class IngredientIndex {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String INGREDIENT_CLASS = "de.jakob.lotm.item.PotionIngredient";
    private static final String HINT_PREFIX = "ingredient.lotm.hint.";
    private static boolean warned = false;

    public record Entry(Item item, ResourceLocation id, String name, int sequence, List<String> pathways,
                        String hint, String haystack) {
    }

    private IngredientIndex() {
    }

    public static List<Entry> build() {
        List<Entry> out = new ArrayList<>();
        Class<?> ingredientClass = findClass();
        Method getSequence = ingredientClass == null ? null : findMethod(ingredientClass, "getSequence");
        Method getPathways = ingredientClass == null ? null : findMethod(ingredientClass, "getPathways");

        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            String hintKey = HINT_PREFIX + id.getPath();
            boolean isIngredient = ingredientClass != null
                    ? ingredientClass.isInstance(item)
                    // Fallback if LOTMCraft ever renames its ingredient class: anything with an encyclopedia hint.
                    : I18n.exists(hintKey);
            if (!isIngredient) continue;

            int sequence = invokeInt(getSequence, item);
            List<String> pathways = invokePathways(getPathways, item);
            String name = item.getDescription().getString();
            String hint = I18n.exists(hintKey) ? I18n.get(hintKey) : "";

            StringBuilder hay = new StringBuilder();
            hay.append(name).append(' ').append(id.getPath().replace('_', ' ')).append(' ').append(hint);
            for (String p : pathways) hay.append(' ').append(p);
            out.add(new Entry(item, id, name, sequence, pathways, hint, hay.toString().toLowerCase(Locale.ROOT)));
        }

        // Same order as the book: Sequence 9 first, then alphabetical.
        out.sort(Comparator.comparingInt(Entry::sequence).reversed()
                .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /**
     * Every word of the query must match. A bare number (0-9) matches that sequence, so "door 5" finds
     * Door Sequence 5 ingredients. Results whose name matches come first.
     */
    public static List<Entry> search(List<Entry> all, String query) {
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        String q = query.toLowerCase(Locale.ROOT).trim();
        List<Entry> starts = new ArrayList<>();
        List<Entry> names = new ArrayList<>();
        List<Entry> rest = new ArrayList<>();
        for (Entry e : all) {
            if (!matches(e, words)) continue;
            String n = e.name().toLowerCase(Locale.ROOT);
            if (n.startsWith(q)) starts.add(e);
            else if (n.contains(q)) names.add(e);
            else rest.add(e);
        }
        starts.addAll(names);
        starts.addAll(rest);
        return starts;
    }

    private static boolean matches(Entry e, String[] words) {
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (w.length() == 1 && Character.isDigit(w.charAt(0))) {
                if (e.sequence() != w.charAt(0) - '0') return false;
            } else if (!e.haystack().contains(w)) {
                return false;
            }
        }
        return true;
    }

    public static String prettyPathway(String p) {
        String[] parts = p.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    private static @Nullable Class<?> findClass() {
        try {
            return Class.forName(INGREDIENT_CLASS);
        } catch (Throwable t) {
            warnOnce("LOTMCraft's ingredient class wasn't found, searching every item with an encyclopedia hint instead");
            return null;
        }
    }

    private static @Nullable Method findMethod(Class<?> c, String name) {
        try {
            return c.getMethod(name);
        } catch (Throwable t) {
            warnOnce("LOTMCraft ingredients have no " + name + "(), that detail won't be searchable");
            return null;
        }
    }

    private static int invokeInt(@Nullable Method m, Item item) {
        if (m == null) return -1;
        try {
            return ((Number) m.invoke(item)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static List<String> invokePathways(@Nullable Method m, Item item) {
        if (m == null) return List.of();
        try {
            Object r = m.invoke(item);
            if (r instanceof String[] arr) return Arrays.asList(arr);
            if (r instanceof Iterable<?> it) {
                List<String> l = new ArrayList<>();
                it.forEach(o -> l.add(String.valueOf(o)));
                return l;
            }
        } catch (Throwable ignored) {
        }
        return List.of();
    }

    private static void warnOnce(String msg) {
        if (!warned) {
            warned = true;
            LOGGER.warn("[Ingredient Search] {}", msg);
        }
    }
}
