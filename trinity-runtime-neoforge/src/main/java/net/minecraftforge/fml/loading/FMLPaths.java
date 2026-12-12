package net.minecraftforge.fml.loading;

import java.nio.file.Path;

/** Forge FMLPaths shim delegating to NeoForge's FMLPaths. */
public enum FMLPaths {
    GAMEDIR(net.neoforged.fml.loading.FMLPaths.GAMEDIR),
    MODSDIR(net.neoforged.fml.loading.FMLPaths.MODSDIR),
    CONFIGDIR(net.neoforged.fml.loading.FMLPaths.CONFIGDIR);

    private final net.neoforged.fml.loading.FMLPaths delegate;

    FMLPaths(net.neoforged.fml.loading.FMLPaths delegate) {
        this.delegate = delegate;
    }

    public Path get() {
        return delegate.get();
    }
}
