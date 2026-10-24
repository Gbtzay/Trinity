package net.fabricmc.fabric.api.itemgroup.v1;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

/**
 * Trinity shim of Fabric API's {@code ItemGroupEvents}. Entries are collected
 * per creative tab and dispatched by the runtime bridge from NeoForge's
 * {@code BuildCreativeModeTabContentsEvent}.
 */
public final class ItemGroupEvents {
    private static final Map<ResourceKey<CreativeModeTab>, Event<ModifyEntries>> EVENTS =
        new ConcurrentHashMap<>();

    private ItemGroupEvents() {}

    /** Event for modifying the contents of one creative tab. */
    public static Event<ModifyEntries> modifyEntriesEvent(ResourceKey<CreativeModeTab> tabKey) {
        return EVENTS.computeIfAbsent(tabKey, key -> EventFactory.createArrayBacked(
            ModifyEntries.class,
            listeners -> accept -> {
                for (ModifyEntries listener : listeners) {
                    listener.modifyEntries(accept);
                }
            }));
    }

    /** Event fired for every creative tab. */
    public static Event<ModifyEntriesAll> modifyEntriesAllEvent() {
        return ModifyEntriesAllHolder.EVENT;
    }

    /**
     * Called by the runtime bridge when NeoForge builds the creative tab with
     * the given key.
     */
    public static void dispatch(ResourceKey<CreativeModeTab> tabKey,
        java.util.function.BiConsumer<ItemStack, net.minecraft.world.item.CreativeModeTab.TabVisibility> acceptor) {
        Event<ModifyEntries> event = EVENTS.get(tabKey);
        // NeoForge's accept takes an explicit tab visibility; Fabric's default
        // is parent+search tabs.
        java.util.function.Consumer<ItemStack> fabricAccept = stack -> acceptor.accept(
            stack, net.minecraft.world.item.CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
        if (event != null) {
            event.invoker().modifyEntries(fabricAccept);
        }
        ModifyEntriesAllHolder.EVENT.invoker().modifyEntries(fabricAccept);
    }

    /** Fabric-shaped per-tab callback. */
    @FunctionalInterface
    public interface ModifyEntries {
        void modifyEntries(Consumer<ItemStack> acceptor);
    }

    /** Fabric-shaped all-tabs callback. */
    @FunctionalInterface
    public interface ModifyEntriesAll {
        void modifyEntries(Consumer<ItemStack> acceptor);
    }

    private static final class ModifyEntriesAllHolder {
        static final Event<ModifyEntriesAll> EVENT = EventFactory.createArrayBacked(
            ModifyEntriesAll.class,
            listeners -> accept -> {
                for (ModifyEntriesAll listener : listeners) {
                    listener.modifyEntries(accept);
                }
            });
    }
}
