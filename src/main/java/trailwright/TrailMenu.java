package trailwright;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

/** A chest screen used as the menu, so players need nothing installed. */
final class TrailMenu extends ChestMenu {
    private static final String[] DECORATION = {"None", "Light", "Normal", "Lush"};

    private final SimpleContainer box;
    private final Session session;
    private final ServerLevel level;

    static TrailMenu create(int id, Inventory inventory, Session session) {
        return new TrailMenu(id, inventory, new SimpleContainer(54), session);
    }

    private TrailMenu(int id, Inventory inventory, SimpleContainer box, Session session) {
        super(MenuType.GENERIC_9x6, id, inventory, box, 6);
        this.box = box;
        this.session = session;
        this.level = (ServerLevel) inventory.player.level();
        draw();
    }

    private void button(int slot, String block, String name, boolean selected) {
        ItemStack stack = new ItemStack(Session.state(level, block).getBlock());
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (selected) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        box.setItem(slot, stack);
    }

    private void draw() {
        Settings s = session.settings;
        for (Style style : Style.values())
            button(style.ordinal(), style.icon, style.label + (style == s.style ? " (selected)" : ""), style == s.style);
        button(18, "red_wool", "Narrower (width " + s.width + ")", false);
        button(19, "lime_wool", "Wider (width " + s.width + ")", false);
        button(20, "vine", "Curves: " + s.curve.label, false);
        button(21, "flowering_azalea", "Decoration: " + DECORATION[s.decoration], false);
        button(22, "oak_fence", "Edges and fences: " + (s.edges ? "On" : "Off"), s.edges);
        button(23, "lantern", "Lights: " + (s.lights ? "On" : "Off"), s.lights);
        button(24, "spruce_trapdoor", "Bridge: " + s.bridge.label, false);
        button(25, "oak_log", "Go around trees and cliffs: " + (s.avoid ? "On" : "Off"), s.avoid);
        button(26, "target", "Shuffle", false);
        button(45, "lime_concrete", "Build path", false);
        button(47, "yellow_concrete", "Undo last path", false);
        button(49, "red_concrete", "Clear points", false);
        button(53, "barrier", "Close", false);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        // never call super: nothing in this screen may be picked up
        if (!(player instanceof ServerPlayer p) || slot < 0 || slot >= 54) return;
        Settings s = session.settings;
        if (slot < Style.values().length) s.style = Style.values()[slot];
        else switch (slot) {
            case 18 -> s.width = Math.max(1, s.width - 1);
            case 19 -> s.width = Math.min(9, s.width + 1);
            case 20 -> s.curve = Settings.Curve.values()[(s.curve.ordinal() + 1) % Settings.Curve.values().length];
            case 21 -> s.decoration = (s.decoration + 1) % DECORATION.length;
            case 22 -> s.edges = !s.edges;
            case 23 -> s.lights = !s.lights;
            case 24 -> s.bridge = Settings.Bridge.values()[(s.bridge.ordinal() + 1) % Settings.Bridge.values().length];
            case 25 -> s.avoid = !s.avoid;
            case 26 -> s.seed++;
            case 45 -> session.later = () -> { p.closeContainer(); session.build(p); };
            case 47 -> session.undo(p);
            case 49 -> session.clearPoints(p);
            case 53 -> session.later = p::closeContainer;
            default -> { return; }
        }
        session.changed();
        draw();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
