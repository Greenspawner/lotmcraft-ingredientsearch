package com.aph.ingredientsearch;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/**
 * Puts a search box above the Ingredient Encyclopedia and a results list under it. Everything is done
 * through NeoForge screen events, so the encyclopedia's own code is untouched. Jumping to a page uses
 * reflection; if a LOTMCraft update changes that, search still works and the hint shows on hover.
 */
public final class EncyclopediaSearchHandler {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SCREEN_CLASS = "de.jakob.lotm.gui.custom.encyclopedia.IngredientEncyclopediaScreen";
    private static final int BOOK_H = 212;
    private static final int BOX_W = 160;
    private static final int BOX_H = 14;
    private static final int LIST_W = 210;
    private static final int ROW_H = 20;
    private static final int MAX_ROWS = 8;
    private static final int[] SEQ_COLORS = {-15000794, -13812082, -10605170, -7459494, -5227986, -3907027,
            -3110354, -5203410, -7364294, -9532611};

    private static @Nullable State state;

    private EncyclopediaSearchHandler() {
    }

    /** Per-open-book state. Kept across window resizes (which re-run init) so the query isn't lost. */
    private static final class State {
        final Screen screen;
        final List<IngredientIndex.Entry> all;
        final @Nullable Map<Item, Integer> itemPage;
        final @Nullable Method goToPage;
        final boolean halfIndex; // true when the jump method takes a spread (two pages) instead of a page
        EditBox box;
        List<IngredientIndex.Entry> results = List.of();
        int scroll = 0;
        String query = "";

        State(Screen screen) {
            this.screen = screen;
            this.all = IngredientIndex.build();
            Map<Item, Integer> pages = null;
            Method jump = null;
            boolean half = false;
            try {
                pages = findItemPageMap(screen);
                jump = findDeclared(screen.getClass(), "goToPage");
                if (jump == null) {
                    jump = findDeclared(screen.getClass(), "setSpread");
                    half = jump != null;
                }
            } catch (Throwable t) {
                LOGGER.warn("[Ingredient Search] Can't jump to pages in this LOTMCraft version, search results will show hints only", t);
            }
            if (pages == null || jump == null) {
                LOGGER.warn("[Ingredient Search] Couldn't find the encyclopedia's page index, search results will show hints only");
                pages = null;
                jump = null;
            }
            this.itemPage = pages;
            this.goToPage = jump;
            this.halfIndex = half;
        }

        boolean canJump() {
            return itemPage != null && goToPage != null;
        }

        void refilter() {
            query = box.getValue();
            results = query.isBlank() ? List.of() : IngredientIndex.search(all, query);
            scroll = 0;
        }

        boolean listVisible() {
            return box != null && box.isFocused() && !query.isBlank();
        }
    }

    private static boolean isEncyclopedia(@Nullable Screen screen) {
        return screen != null && screen.getClass().getName().equals(SCREEN_CLASS);
    }

    private static @Nullable State stateFor(Screen screen) {
        return state != null && state.screen == screen ? state : null;
    }

    // ---------------------------------------------------------------- setup

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!isEncyclopedia(screen)) return;
        try {
            State s = stateFor(screen);
            if (s == null) {
                s = new State(screen);
                state = s;
            }
            Font font = Minecraft.getInstance().font;
            int by = (screen.height - BOOK_H) / 2;
            int x = screen.width / 2 - BOX_W / 2;
            int y = Math.max(2, by - BOX_H - 4);
            EditBox box = new EditBox(font, x, y, BOX_W, BOX_H, Component.translatable("ingredientsearch.hint"));
            box.setHint(Component.translatable("ingredientsearch.hint").withStyle(ChatFormatting.GRAY));
            box.setMaxLength(60);
            box.setValue(s.query);
            State st = s;
            box.setResponder(v -> st.refilter());
            s.box = box;
            event.addListener(box);
        } catch (Throwable t) {
            LOGGER.error("[Ingredient Search] Couldn't add the search box", t);
            state = null;
        }
    }

    @SubscribeEvent
    public static void onClose(ScreenEvent.Closing event) {
        if (stateFor(event.getScreen()) != null) state = null;
    }

    // ---------------------------------------------------------------- drawing

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        State s = stateFor(event.getScreen());
        if (s == null || s.box == null) return;
        GuiGraphics g = event.getGuiGraphics();
        int mx = event.getMouseX();
        int my = event.getMouseY();

        // The book is drawn over normal widgets, so draw the box again on top of it.
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        s.box.render(g, mx, my, event.getPartialTick());
        g.pose().popPose();

        if (!s.listVisible()) return;
        Font font = Minecraft.getInstance().font;
        int x = listX(s);
        int y = listY(s);
        int rows = visibleRows(s);

        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        if (s.results.isEmpty()) {
            g.fill(x, y, x + LIST_W, y + ROW_H, 0xF0201810);
            g.renderOutline(x, y, LIST_W, ROW_H, 0xFF8C6A3A);
            g.drawString(font, Component.translatable("ingredientsearch.no_results"), x + 6, y + 6, 0xFFB0A090, false);
            g.pose().popPose();
            return;
        }

        int h = rows * ROW_H;
        g.fill(x, y, x + LIST_W, y + h, 0xF0201810);
        IngredientIndex.Entry hovered = null;
        for (int i = 0; i < rows; i++) {
            int idx = s.scroll + i;
            if (idx >= s.results.size()) break;
            IngredientIndex.Entry e = s.results.get(idx);
            int ry = y + i * ROW_H;
            boolean hov = inside(x, ry, LIST_W, ROW_H, mx, my);
            if (hov) {
                g.fill(x + 1, ry, x + LIST_W - 1, ry + ROW_H, 0x40FFD890);
                hovered = e;
            }
            g.renderItem(new ItemStack(e.item()), x + 3, ry + 2);
            String seq = e.sequence() >= 0 ? Component.translatable("ingredientsearch.seq", e.sequence()).getString() : "";
            int seqW = font.width(seq);
            int nameW = LIST_W - 26 - seqW - 8;
            String name = font.plainSubstrByWidth(e.name(), nameW);
            if (!name.equals(e.name())) name = font.plainSubstrByWidth(e.name(), nameW - font.width("...")) + "...";
            g.drawString(font, name, x + 24, ry + 6, 0xFFF0E0C0, false);
            if (!seq.isEmpty()) {
                g.drawString(font, seq, x + LIST_W - seqW - 5, ry + 6, seqColor(e.sequence()) | 0xFF000000, false);
            }
        }
        g.renderOutline(x, y, LIST_W, h, 0xFF8C6A3A);

        // Scrollbar when there are more results than rows.
        if (s.results.size() > rows) {
            int track = h - 2;
            int thumb = Math.max(8, track * rows / s.results.size());
            int maxScroll = s.results.size() - rows;
            int ty = y + 1 + (track - thumb) * s.scroll / Math.max(1, maxScroll);
            g.fill(x + LIST_W - 3, ty, x + LIST_W - 1, ty + thumb, 0xFF8C6A3A);
        }
        g.pose().popPose();

        if (hovered != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 500);
            g.renderTooltip(font, tooltip(s, hovered, font), mx, my);
            g.pose().popPose();
        }
    }

    private static List<FormattedCharSequence> tooltip(State s, IngredientIndex.Entry e, Font font) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        lines.add(Component.literal(e.name()).withStyle(ChatFormatting.BOLD, ChatFormatting.GOLD).getVisualOrderText());
        StringBuilder meta = new StringBuilder();
        if (e.sequence() >= 0) meta.append(Component.translatable("ingredientsearch.seq", e.sequence()).getString());
        for (String p : e.pathways()) {
            meta.append(meta.isEmpty() ? "" : " · ").append(IngredientIndex.prettyPathway(p));
        }
        if (!meta.isEmpty()) lines.add(Component.literal(meta.toString()).withStyle(ChatFormatting.GRAY).getVisualOrderText());
        if (!e.hint().isEmpty()) lines.addAll(font.split(FormattedText.of(e.hint()), 220));
        if (s.canJump()) {
            lines.add(Component.translatable("ingredientsearch.click_to_jump").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC).getVisualOrderText());
        }
        return lines;
    }

    // ---------------------------------------------------------------- input

    @SubscribeEvent
    public static void onMouseClick(ScreenEvent.MouseButtonPressed.Pre event) {
        State s = stateFor(event.getScreen());
        if (s == null || s.box == null) return;
        double mx = event.getMouseX();
        double my = event.getMouseY();

        // Clicking the box: handle it here, before the book's own click areas can take it.
        if (inside(s.box.getX(), s.box.getY(), s.box.getWidth(), s.box.getHeight(), mx, my)) {
            s.screen.setFocused(s.box);
            s.box.mouseClicked(mx, my, event.getButton());
            event.setCanceled(true);
            return;
        }

        if (s.listVisible()) {
            int x = listX(s);
            int y = listY(s);
            int rows = s.results.isEmpty() ? 1 : visibleRows(s);
            if (inside(x, y, LIST_W, rows * ROW_H, mx, my)) {
                int idx = s.scroll + (int) ((my - y) / ROW_H);
                if (event.getButton() == 0 && idx < s.results.size() && s.canJump()) {
                    jump(s, s.results.get(idx));
                }
                event.setCanceled(true);
                return;
            }
        }
        // Clicked somewhere else: close the results list and let the book handle the click.
        if (s.box.isFocused()) s.screen.setFocused(null);
    }

    @SubscribeEvent
    public static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        State s = stateFor(event.getScreen());
        if (s == null || !s.listVisible() || s.results.isEmpty()) return;
        int rows = visibleRows(s);
        if (!inside(listX(s), listY(s), LIST_W, rows * ROW_H, event.getMouseX(), event.getMouseY())) return;
        int max = Math.max(0, s.results.size() - rows);
        s.scroll = Mth.clamp(s.scroll - (int) Math.signum(event.getScrollDeltaY()), 0, max);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKey(ScreenEvent.KeyPressed.Pre event) {
        State s = stateFor(event.getScreen());
        if (s == null || s.box == null) return;
        int key = event.getKeyCode();

        if (!s.box.isFocused()) {
            // Ctrl+F (or /) opens the search box.
            boolean ctrl = (event.getModifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
            if ((ctrl && key == GLFW.GLFW_KEY_F) || key == GLFW.GLFW_KEY_SLASH) {
                s.screen.setFocused(s.box);
                event.setCanceled(true);
            }
            return;
        }

        // While typing, keys go to the box, not to the book (A/D and the arrows would turn pages).
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            s.screen.setFocused(null);
        } else if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !s.results.isEmpty()) {
            if (s.canJump()) jump(s, s.results.get(0));
        } else {
            s.box.keyPressed(key, event.getScanCode(), event.getModifiers());
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onChar(ScreenEvent.CharacterTyped.Pre event) {
        // The "/" that opened the box shouldn't also be typed into it.
        State s = stateFor(event.getScreen());
        if (s != null && s.box != null && s.box.isFocused() && s.box.getValue().isEmpty() && event.getCodePoint() == '/') {
            event.setCanceled(true);
        }
    }

    // ---------------------------------------------------------------- jumping

    private static void jump(State s, IngredientIndex.Entry e) {
        try {
            Integer page = s.itemPage.get(e.item());
            if (page == null) return;
            s.goToPage.invoke(s.screen, s.halfIndex ? page / 2 : page);
            s.screen.setFocused(null);
        } catch (Throwable t) {
            LOGGER.warn("[Ingredient Search] Couldn't turn to the page for {}", e.id(), t);
        }
    }

    @SuppressWarnings("unchecked")
    private static @Nullable Map<Item, Integer> findItemPageMap(Screen screen) throws IllegalAccessException {
        Class<?> c = screen.getClass();
        Field byName = null;
        try {
            byName = c.getDeclaredField("itemPage");
        } catch (NoSuchFieldException ignored) {
        }
        if (byName != null && Map.class.isAssignableFrom(byName.getType())) {
            byName.setAccessible(true);
            return (Map<Item, Integer>) byName.get(screen);
        }
        // Renamed? Look for the only Map<Item, Integer> field.
        for (Field f : c.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(f.getType())) continue;
            Type t = f.getGenericType();
            if (t instanceof ParameterizedType pt && pt.getActualTypeArguments().length == 2
                    && pt.getActualTypeArguments()[0] == Item.class
                    && pt.getActualTypeArguments()[1] == Integer.class) {
                f.setAccessible(true);
                return (Map<Item, Integer>) f.get(screen);
            }
        }
        return null;
    }

    private static @Nullable Method findDeclared(Class<?> c, String name) {
        try {
            Method m = c.getDeclaredMethod(name, int.class);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- layout

    private static int listX(State s) {
        return s.screen.width / 2 - LIST_W / 2;
    }

    private static int listY(State s) {
        return s.box.getY() + s.box.getHeight() + 2;
    }

    private static int visibleRows(State s) {
        int fit = (s.screen.height - listY(s) - 4) / ROW_H;
        return Math.max(1, Math.min(Math.min(MAX_ROWS, fit), s.results.size()));
    }

    private static int seqColor(int seq) {
        return SEQ_COLORS[Mth.clamp(seq, 0, 9)];
    }

    private static boolean inside(int x, int y, int w, int h, double mx, double my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
