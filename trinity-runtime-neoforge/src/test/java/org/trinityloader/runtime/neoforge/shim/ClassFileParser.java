package org.trinityloader.runtime.neoforge.shim;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal class-file reader: extracts access flags and the name/descriptor of
 * every method, enough to pin shim signatures at bytecode level without
 * loading Minecraft classes (ModDevGradle does not put the game on the test
 * runtime classpath).
 */
final class ClassFileParser {
    final int accessFlags;
    final List<MethodInfo> methods = new ArrayList<>();

    record MethodInfo(int access, String name, String descriptor) {
        boolean isStatic() {
            return (access & 0x0008) != 0;
        }

        boolean isAbstract() {
            return (access & 0x0400) != 0;
        }

        boolean isFinal() {
            return (access & 0x0010) != 0;
        }
    }

    private ClassFileParser(int accessFlags) {
        this.accessFlags = accessFlags;
    }

    static ClassFileParser parse(Class<?> shimClass) throws IOException {
        String relative = shimClass.getName().replace('.', '/') + ".class";
        // Preferred: the classloader resource. Fallback: the module's compiled
        // output directory (Gradle's test workingDir is the project dir), which
        // is reliable regardless of which stale jar shadows the resource.
        byte[] bytes = null;
        try (InputStream in = shimClass.getClassLoader().getResourceAsStream("/" + relative)) {
            if (in != null) {
                bytes = in.readAllBytes();
            }
        }
        if (bytes == null) {
            java.nio.file.Path file = java.nio.file.Path.of("build", "classes", "java", "main")
                .resolve(relative);
            if (java.nio.file.Files.exists(file)) {
                bytes = java.nio.file.Files.readAllBytes(file);
            }
        }
        if (bytes == null) {
            throw new IOException("class file not found for " + shimClass.getName());
        }
        return parse(bytes);
    }

    private static ClassFileParser parse(byte[] bytes) {
        int[] pos = {0};
        if (readInt(bytes, pos) != 0xCAFEBABE) {
            throw new IllegalArgumentException("not a class file");
        }
        pos[0] += 4; // minor + major

        int constantPoolCount = readUnsignedShort(bytes, pos);
        Map<Integer, String> utf8 = new HashMap<>();
        int index = 1;
        while (index < constantPoolCount) {
            int tag = bytes[pos[0]++] & 0xFF;
            switch (tag) {
                case 1 -> { // Utf8
                    int length = readUnsignedShort(bytes, pos);
                    utf8.put(index, new String(bytes, pos[0], length, StandardCharsets.UTF_8));
                    pos[0] += length;
                }
                case 5, 6 -> { // Long, Double: two slots
                    pos[0] += 8;
                    index++;
                }
                case 7, 8, 16, 19, 20 -> pos[0] += 2; // Class, String, MethodType, Module, Package
                case 15 -> pos[0] += 3; // MethodHandle
                default -> pos[0] += 4; // Integer, Float, refs, NameAndType, Dynamic, InvokeDynamic
            }
            index++;
        }

        int accessFlags = readUnsignedShort(bytes, pos);
        ClassFileParser result = new ClassFileParser(accessFlags);
        pos[0] += 2; // this_class
        pos[0] += 2; // super_class

        int interfaceCount = readUnsignedShort(bytes, pos);
        pos[0] += 2 * interfaceCount;

        skipMembers(bytes, pos); // fields
        int methodCount = readUnsignedShort(bytes, pos);
        for (int i = 0; i < methodCount; i++) {
            int methodAccess = readUnsignedShort(bytes, pos);
            String name = utf8.get(readUnsignedShort(bytes, pos));
            String descriptor = utf8.get(readUnsignedShort(bytes, pos));
            result.methods.add(new MethodInfo(methodAccess, name, descriptor));
            skipAttributes(bytes, pos);
        }
        return result;
    }

    private static void skipMembers(byte[] bytes, int[] pos) {
        int count = readUnsignedShort(bytes, pos);
        for (int i = 0; i < count; i++) {
            pos[0] += 6; // access, name_index, descriptor_index
            skipAttributes(bytes, pos);
        }
    }

    private static void skipAttributes(byte[] bytes, int[] pos) {
        int attributeCount = readUnsignedShort(bytes, pos);
        for (int a = 0; a < attributeCount; a++) {
            pos[0] += 2; // attribute_name_index
            int attributeLength = readInt(bytes, pos);
            pos[0] += attributeLength;
        }
    }

    private static int readInt(byte[] bytes, int[] pos) {
        int value = ((bytes[pos[0]] & 0xFF) << 24) | ((bytes[pos[0] + 1] & 0xFF) << 16)
            | ((bytes[pos[0] + 2] & 0xFF) << 8) | (bytes[pos[0] + 3] & 0xFF);
        pos[0] += 4;
        return value;
    }

    private static int readUnsignedShort(byte[] bytes, int[] pos) {
        int value = ((bytes[pos[0]] & 0xFF) << 8) | (bytes[pos[0] + 1] & 0xFF);
        pos[0] += 2;
        return value;
    }
}
