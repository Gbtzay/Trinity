package net.fabricmc.loader.api.metadata;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

import net.fabricmc.loader.api.Version;

/**
 * Trinity shim of Fabric API's {@code ModMetadata} (real 0.16.x surface).
 * Metadata Trinity resolves is name/version-centric; the extended accessors
 * return neutral defaults so entrypoints probing them (e.g. indigo checking
 * a custom value) link and run.
 */
public interface ModMetadata {
    String getType();

    String getId();

    Collection<String> getProvides();

    Version getVersion();

    ModEnvironment getEnvironment();

    Collection<ModDependency> getDependencies();

    default Collection<ModDependency> getDepends() {
        return getDependencies();
    }

    default Collection<ModDependency> getRecommends() {
        return java.util.List.of();
    }

    default Collection<ModDependency> getSuggests() {
        return java.util.List.of();
    }

    default Collection<ModDependency> getConflicts() {
        return java.util.List.of();
    }

    default Collection<ModDependency> getBreaks() {
        return java.util.List.of();
    }

    String getName();

    default String getDescription() {
        return "";
    }

    default Collection<Person> getAuthors() {
        return java.util.List.of();
    }

    default Collection<Person> getContributors() {
        return java.util.List.of();
    }

    default ContactInformation getContact() {
        return ContactInformation.EMPTY;
    }

    default Collection<String> getLicense() {
        return java.util.List.of("Unknown");
    }

    default Optional<String> getIconPath(int size) {
        return Optional.empty();
    }

    boolean containsCustomValue(String key);

    CustomValue getCustomValue(String key);

    Map<String, CustomValue> getCustomValues();

    /** Legacy alias kept by the real API. */
    default boolean containsCustomElement(String key) {
        return containsCustomValue(key);
    }
}
