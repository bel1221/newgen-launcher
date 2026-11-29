package net.newgen.client.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Removes command roots we don't show players from a suggestion tree (see ClientCommandsHideMixin).
 * Brigadier has no public remove, so the root's two private maps are edited through reflection.
 * Fails safe: any reflection problem turns this into a no-op, logged once.
 */
public final class HiddenClientCommands {
    /** OneConfig's client commands ({@code /oneconfig} and its redirect {@code /ocfg}). */
    public static final Set<String> ROOTS = Set.of("oneconfig", "ocfg");

    private static final Logger LOG = LoggerFactory.getLogger("newgen_client");
    private static Field children;
    private static Field literals;
    private static boolean broken;

    private HiddenClientCommands() {}

    /** Removes {@link #ROOTS} from the dispatcher's root; returns how many were removed. */
    public static int prune(CommandDispatcher<?> dispatcher) {
        if (dispatcher == null || broken) return 0;
        CommandNode<?> root = dispatcher.getRoot();
        if (ROOTS.stream().noneMatch(name -> root.getChild(name) != null)) return 0;
        try {
            if (children == null) {
                children = CommandNode.class.getDeclaredField("children");
                literals = CommandNode.class.getDeclaredField("literals");
                children.setAccessible(true);
                literals.setAccessible(true);
            }
            Map<?, ?> c = (Map<?, ?>) children.get(root);
            Map<?, ?> l = (Map<?, ?>) literals.get(root);
            int removed = 0;
            for (String name : ROOTS) {
                if (c.remove(name) != null) removed++;
                l.remove(name);
            }
            return removed;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            LOG.warn("Could not hide client command suggestions; leaving them visible", e);
            return 0;
        }
    }
}
