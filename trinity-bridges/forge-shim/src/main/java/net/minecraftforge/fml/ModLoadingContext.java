package net.minecraftforge.fml;

/** Minimal Forge ModLoadingContext shim. */
public final class ModLoadingContext {
    private static final ModLoadingContext INSTANCE = new ModLoadingContext();
    private String activeNamespace = "minecraft";

    private ModLoadingContext() {}

    public static ModLoadingContext get() {
        return INSTANCE;
    }

    public String getActiveNamespace() {
        return activeNamespace;
    }

    public void setActiveNamespace(String namespace) {
        this.activeNamespace = namespace != null ? namespace : "minecraft";
    }
}
