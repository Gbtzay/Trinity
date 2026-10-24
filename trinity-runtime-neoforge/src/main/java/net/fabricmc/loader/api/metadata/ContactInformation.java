package net.fabricmc.loader.api.metadata;

import java.util.Optional;

/**
 * Trinity shim of Fabric API's {@code ContactInformation}.
 */
public interface ContactInformation {
    Optional<String> get(String key);

    static final ContactInformation EMPTY = new ContactInformation() {
        @Override
        public Optional<String> get(String key) {
            return Optional.empty();
        }
    };
}
