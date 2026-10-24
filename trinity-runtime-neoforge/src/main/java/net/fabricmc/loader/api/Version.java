package net.fabricmc.loader.api;

/**
 * Trinity shim of Fabric API's {@code Version}. Only the friendly-string view
 * real mods commonly need.
 */
public interface Version {
    String getFriendlyString();
}
