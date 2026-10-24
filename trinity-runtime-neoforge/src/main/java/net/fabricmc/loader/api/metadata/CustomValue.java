package net.fabricmc.loader.api.metadata;

import java.util.List;
import java.util.Map;

/**
 * Trinity shim of Fabric API's {@code CustomValue} tree model.
 */
public interface CustomValue {
    CvType getType();

    static CustomValue CvString(String value) {
        return new CvString(value);
    }

    default String asString() {
        throw new ClassCastException("Not a string");
    }

    default int asInt() {
        throw new ClassCastException("Not an int");
    }

    default boolean asBoolean() {
        throw new ClassCastException("Not a boolean");
    }

    default List<CustomValue> asArray() {
        throw new ClassCastException("Not an array");
    }

    default Map<String, CustomValue> asObject() {
        throw new ClassCastException("Not an object");
    }

    enum CvType {
        STRING, NUMBER, BOOLEAN, ARRAY, OBJECT, NULL
    }

    record CvString(String value) implements CustomValue {
        @Override
        public CvType getType() {
            return CvType.STRING;
        }

        @Override
        public String asString() {
            return value;
        }
    }
}
