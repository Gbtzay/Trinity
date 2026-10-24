package net.fabricmc.loader.api.metadata;

import java.util.Optional;

/**
 * Trinity shim of Fabric API's {@code Person}.
 */
public interface Person {
    String getName();

    default Optional<ContactInformation> getContact() {
        return Optional.empty();
    }
}
