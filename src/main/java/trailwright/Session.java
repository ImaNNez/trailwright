package trailwright;

import java.util.*;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import trailwright.Planner.Kind;
import trailwright.Planner.Node;

/** One player's points, settings, preview and undo history. */
final class Session {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final Map<String, BlockState> STATES = new HashMap<>();

    private record Change(BlockPos pos, BlockState old) {}
    private record Undo(ServerLevel level, List<Change> changes) {}

    final Settings settings = new Settings();
    private final List<Node> nodes = new ArrayList<>();
    private final Deque<Undo> history = new ArrayDeque<>();
    /** Fake blocks currently shown to this player only. */
    private Map<BlockPos, BlockState> shown = new HashMap<>();
    private Planner.Plan plan = new Planner.Plan();
    private ServerLevel level;
    private Node dragging;
    private boolean dirty, wasHolding;
    private long lastUse = -100, lastAttack = -100, resendAt = -1;
    private int wandSlot = -1;
    /** Set by the menu, run on the next tick once it is safe to close it. */
    Runnable later;

    void changed() { dirty = true; }

    void forget() {
        shown = new HashMap<>();
        dragging = null;
        wasHolding = false;
        wandSlot = -1;
        later = null;
    }

    private void switchLevel(ServerPlayer p) {
        ServerLevel now = (ServerLevel) p.level();
        if (level == now) return;
        if (level != null) {
            nodes.clear();
            plan = new Planner.Plan();
            shown.clear();
        }
        level = now;
        dirty = true;
    }

    // ---- mouse ----

    void use(ServerPlayer p) {
        switchLevel(p);
        long now = Trailwright.ticks;
        boolean press = now - lastUse > 8; // holding the button repeats every 4 ticks
        lastUse = now;
        if (resendAt < 0) resendAt = now + 2; // the server just overwrote what was clicked
        if (!press) return;
        if (p.isShiftKeyDown()) {
            openMenu(p);
            return;
        }
        Node marker = lookedAt(p);
        if (marker != null) {
            dragging = marker;
            return;
        }
        BlockPos hit = target(p);
        if (hit == null) {
            tell(p, "Aim at the ground, within 100 blocks");
            return;
        }
        Node near = nearest(hit, 1.6);
        if (near != null) {
            dragging = near;
            return;
        }
        Node added = new Node(hit.getX(), hit.getY(), hit.getZ());
        int at = nodes.size();
        for (Planner.Sample s : plan.line)
            if (Math.hypot(hit.getX() + 0.5 - s.x, hit.getZ() + 0.5 - s.z) < 1.3) {
                at = s.segment + 1; // grabbed the line: bend it here
                break;
            }
        at = Math.min(at, nodes.size());
        nodes.add(at, added);
        if (nodes.size() > Planner.MAX_POINTS || Planner.length(nodes) > Planner.MAX_LENGTH) {
            nodes.remove(added);
            tell(p, "That makes the path too long. Build this part first.");
            return;
        }
        dragging = added;
        dirty = true;
    }

    void attack(ServerPlayer p, BlockPos clicked) {
        switchLevel(p);
        long now = Trailwright.ticks;
        if (resendAt < 0) resendAt = now + 2;
        if (now - lastAttack < 6) return;
        lastAttack = now;
        Node node = lookedAt(p);
        if (node == null) node = nearest(clicked, 1.6);
        if (node == null) return;
        nodes.remove(node);
        dragging = null;
        dirty = true;
    }

    private Node nearest(BlockPos pos, double within) {
        Node best = null;
        for (Node n : nodes) {
            double d = Math.hypot(n.x - pos.getX(), n.z - pos.getZ());
            if (d <= within) {
                best = n;
                within = d;
            }
        }
        return best;
    }

    /** The point whose floating marker is under the crosshair. */
    private Node lookedAt(ServerPlayer p) {
        Vec3 eye = p.getEyePosition(1.0F), look = p.getLookAngle();
        Node best = null;
        double closest = 100;
        for (Node n : nodes) {
            double x = n.x + 0.5 - eye.x, y = n.y + 3.5 - eye.y, z = n.z + 0.5 - eye.z;
            double along = x * look.x + y * look.y + z * look.z;
            double off = x * x + y * y + z * z - along * along;
            if (along > 0 && along < closest && off < 0.8) {
                best = n;
                closest = along;
            }
        }
        return best;
    }

    /** The real ground under the crosshair, ignoring the preview. */
    private BlockPos target(ServerPlayer p) {
        Vec3 eye = p.getEyePosition(1.0F);
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(100)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, p));
        if (hit.getType() == HitResult.Type.MISS) return null;
        BlockPos pos = hit.getBlockPos();
        for (int i = 0; i < 40; i++) {
            Kind k = kind(level, pos);
            if (k != Kind.PLANT && k != Kind.AIR && k != Kind.LEAVES && k != Kind.LOG) break;
            pos = pos.below();
        }
        return pos;
    }

    // ---- every tick ----

    void tick(ServerPlayer p) {
        switchLevel(p);
        long now = Trailwright.ticks;
        if (later != null) {
            Runnable run = later;
            later = null;
            run.run();
        }
        scroll(p);
        boolean holding = Trailwright.holdsWand(p);
        wandSlot = holding ? p.getInventory().getSelectedSlot() : -1;
        if (!holding) {
            dragging = null;
            wasHolding = false;
            if (!shown.isEmpty()) show(p, new HashMap<>());
            return;
        }
        if (!wasHolding) dirty = true; // the land may have changed meanwhile
        wasHolding = true;

        if (dragging != null) {
            if (now - lastUse > 8) {
                dragging = null;
                dirty = true;
            } else if (now % 3 == 0) drag(p);
        }
        if (dirty && (dragging == null || now % 3 == 0)) {
            refresh(p);
            dirty = false;
        }
        if (resendAt >= 0 && now >= resendAt || now % 100 == 0) {
            shown.forEach((pos, state) -> p.connection.send(new ClientboundBlockUpdatePacket(pos, state)));
            resendAt = -1;
        }
        if (now % 20 == 0) {
            String hint = nodes.size() < 2 ? "Right-click the ground to add points"
                    : "Hold right-click: drag  |  Left-click: remove  |  Sneak + right-click: menu";
            if (!plan.blocked.isEmpty()) hint = "Red = something is in the way. Drag the line a little.";
            tell(p, hint);
        }
    }

    private void drag(ServerPlayer p) {
        BlockPos hit = target(p);
        if (hit == null || hit.getX() == dragging.x && hit.getY() == dragging.y && hit.getZ() == dragging.z) return;
        int x = dragging.x, y = dragging.y, z = dragging.z;
        dragging.x = hit.getX();
        dragging.y = hit.getY();
        dragging.z = hit.getZ();
        if (Planner.length(nodes) > Planner.MAX_LENGTH) {
            dragging.x = x;
            dragging.y = y;
            dragging.z = z;
        } else dirty = true;
    }

    /** Scrolling while aiming at a marker changes how round that bend is. */
    private void scroll(ServerPlayer p) {
        int slot = p.getInventory().getSelectedSlot();
        if (wandSlot < 0 || slot == wandSlot || !Trailwright.isWand(p.getInventory().getItem(wandSlot))) return;
        int step = (slot - wandSlot + 9) % 9;
        Node node = lookedAt(p);
        if (node == null || step != 1 && step != 8) return;
        node.bend = Math.max(0, Math.min(1.4, node.bend + (step == 1 ? 0.2 : -0.2)));
        p.getInventory().setSelectedSlot(wandSlot);
        p.connection.send(new ClientboundSetHeldSlotPacket(wandSlot));
        tell(p, "Bend: " + Math.round(node.bend * 10));
        dirty = true;
    }

    // ---- preview ----

    private void refresh(ServerPlayer p) {
        plan = Planner.plan(nodes, settings, terrain(level));
        Map<BlockPos, BlockState> next = new HashMap<>();
        plan.blocks.forEach((pos, spec) -> {
            BlockState state = state(level, spec);
            if (state != null) next.put(new BlockPos(pos.x(), pos.y(), pos.z()), state);
        });
        for (Planner.Pos pos : plan.blocked)
            next.put(new BlockPos(pos.x(), pos.y(), pos.z()), state(level, "red_stained_glass"));
        for (Node n : nodes)
            next.put(new BlockPos(n.x, n.y + 3, n.z), state(level, n == dragging ? "lime_stained_glass" : "yellow_stained_glass"));
        show(p, next);
    }

    private void show(ServerPlayer p, Map<BlockPos, BlockState> next) {
        for (BlockPos pos : shown.keySet())
            if (!next.containsKey(pos)) p.connection.send(new ClientboundBlockUpdatePacket(level, pos));
        next.forEach((pos, state) -> {
            if (shown.get(pos) != state) p.connection.send(new ClientboundBlockUpdatePacket(pos, state));
        });
        shown = next;
    }

    // ---- actions ----

    void openMenu(ServerPlayer p) {
        switchLevel(p);
        dragging = null;
        p.openMenu(new SimpleMenuProvider((id, inventory, player) -> TrailMenu.create(id, inventory, this),
                Component.literal("Trailwright")));
    }

    void build(ServerPlayer p) {
        switchLevel(p);
        if (nodes.size() < 2) {
            tell(p, "Add at least 2 points first");
            return;
        }
        Planner.Plan fresh = Planner.plan(nodes, settings, terrain(level));
        List<Map.Entry<Planner.Pos, String>> order = new ArrayList<>(fresh.blocks.entrySet());
        order.sort(Comparator.comparingInt(e -> e.getKey().y())); // supports before what stands on them
        List<Change> changes = new ArrayList<>();
        for (var e : order) {
            BlockPos pos = new BlockPos(e.getKey().x(), e.getKey().y(), e.getKey().z());
            BlockState state = state(level, e.getValue());
            if (state == null || !level.hasChunkAt(pos)) continue;
            changes.add(new Change(pos, level.getBlockState(pos)));
            level.setBlock(pos, state, FLAGS);
        }
        history.push(new Undo(level, changes));
        if (history.size() > 10) history.removeLast();
        nodes.clear();
        plan = new Planner.Plan();
        dragging = null;
        show(p, new HashMap<>());
        p.sendSystemMessage(Component.literal("Path built. Don't like it? Type /trail undo"), false);
    }

    void undo(ServerPlayer p) {
        Undo last = history.poll();
        if (last == null) {
            tell(p, "Nothing to undo");
            return;
        }
        for (int i = last.changes.size() - 1; i >= 0; i--)
            last.level.setBlock(last.changes.get(i).pos, last.changes.get(i).old, FLAGS);
        dirty = true;
        p.sendSystemMessage(Component.literal("Last path removed."), false);
    }

    void clearPoints(ServerPlayer p) {
        nodes.clear();
        dragging = null;
        dirty = true;
        tell(p, "Points cleared");
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text), true);
    }

    // ---- world ----

    static BlockState state(ServerLevel level, String spec) {
        return STATES.computeIfAbsent(spec, s -> {
            try {
                return BlockStateParser.parseForBlock(level.registryAccess().lookupOrThrow(Registries.BLOCK), new StringReader(s), false).blockState();
            } catch (CommandSyntaxException e) {
                System.err.println("[Trailwright] Unknown block: " + s);
                return null;
            }
        });
    }

    private static Kind kind(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return Kind.OTHER; // never force chunks to load
        BlockState state = level.getBlockState(pos);
        boolean persistent = state.hasProperty(BlockStateProperties.PERSISTENT) && state.getValue(BlockStateProperties.PERSISTENT);
        return Planner.classify(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                !state.getCollisionShape(level, pos).isEmpty(), !state.getFluidState().isEmpty(), state.hasBlockEntity(), persistent);
    }

    private static Planner.Terrain terrain(ServerLevel level) {
        Map<BlockPos, Kind> cache = new HashMap<>();
        return (x, y, z) -> cache.computeIfAbsent(new BlockPos(x, y, z), pos -> kind(level, pos));
    }
}
