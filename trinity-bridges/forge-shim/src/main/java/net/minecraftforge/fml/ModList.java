package net.minecraftforge.fml;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Minimal Forge ModList shim tracking loaded mod IDs. */
public final class ModList {
    private static final ModList INSTANCE = new ModList();
    private final Set<String> loadedModIds = Collections.synchronizedSet(new LinkedHashSet<>());

    private ModList() {}

    public static ModList get() {
        return INSTANCE;
    }

    public void registerLoadedMod(String modId) {
        if (modId != null && !modId.isEmpty()) {
            loadedModIds.add(modId);
        }
    }

    public boolean isLoaded(String modId) {
        return modId != null && loadedModIds.contains(modId);
    }

    public int size() {
        return loadedModIds.size();
    }
}
