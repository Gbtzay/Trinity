package net.fabricmc.fabric.api.client.keybinding.v1;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Fabric API {@code KeyBindingHelper} shim that safely registers key bindings
 * even after NeoForge has already initialized {@link Options}.
 */
public final class KeyBindingHelper {
    private static final List<KeyMapping> REGISTERED = new CopyOnWriteArrayList<>();

    private KeyBindingHelper() {}

    public static KeyMapping registerKeyBinding(KeyMapping keyBinding) {
        Objects.requireNonNull(keyBinding, "keyBinding must not be null");
        if (!REGISTERED.contains(keyBinding)) {
            REGISTERED.add(keyBinding);
        }
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null && minecraft.options != null) {
                appendToOptions(minecraft.options, keyBinding);
            }
        } catch (Throwable ignored) {
            // Headless or pre-client-init; retained in REGISTERED
        }
        return keyBinding;
    }

    public static InputConstants.Key getBoundKeyOf(KeyMapping keyBinding) {
        Objects.requireNonNull(keyBinding, "keyBinding must not be null");
        return keyBinding.getKey();
    }

    private static synchronized void appendToOptions(Options options, KeyMapping keyBinding) {
        KeyMapping[] current = options.keyMappings;
        if (current == null) {
            return;
        }
        for (KeyMapping existing : current) {
            if (existing == keyBinding || existing.getName().equals(keyBinding.getName())) {
                return;
            }
        }
        KeyMapping[] updated = Arrays.copyOf(current, current.length + 1);
        updated[current.length] = keyBinding;
        options.keyMappings = updated;
        KeyMapping.resetMapping();
    }
}
