package org.trinityloader.mixin.service;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassTracker;
import org.spongepowered.asm.service.ITransformer;
import org.spongepowered.asm.service.ITransformerProvider;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Classloading infrastructure backing {@link TrinityMixinService}. All
 * providers delegate to a single configurable class loader so Mixin sees
 * exactly the classes Trinity's game class loader would define.
 */
public final class TrinityClassInfrastructure {

    private volatile ClassLoader classLoader;
    private final List<ITransformer> transformers = new CopyOnWriteArrayList<>();
    private final Set<String> transformerExclusions = ConcurrentHashMap.newKeySet();
    private final Set<String> invalidClasses = ConcurrentHashMap.newKeySet();

    public TrinityClassInfrastructure(ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader must not be null");
    }

    public void setClassLoader(ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader must not be null");
    }

    public ClassLoader getClassLoader() {
        return classLoader;
    }

    public IClassProvider classProvider() {
        return new IClassProvider() {
            @Override
            public URL[] getClassPath() {
                return classLoader instanceof URLClassLoader urlLoader
                    ? urlLoader.getURLs()
                    : new URL[0];
            }

            @Override
            public Class<?> findClass(String name) throws ClassNotFoundException {
                return Class.forName(name, false, classLoader);
            }

            @Override
            public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
                return Class.forName(name, initialize, classLoader);
            }

            @Override
            public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException {
                return Class.forName(name, initialize, ClassLoader.getSystemClassLoader());
            }
        };
    }

    public IClassBytecodeProvider bytecodeProvider() {
        return new IClassBytecodeProvider() {
            @Override
            public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
                return readClassNode(name, 0);
            }

            @Override
            public ClassNode getClassNode(String name, boolean runTransformers)
                throws ClassNotFoundException, IOException {
                return readClassNode(name, 0);
            }

            @Override
            public ClassNode getClassNode(String name, boolean runTransformers, int parsingOptions)
                throws ClassNotFoundException, IOException {
                return readClassNode(name, parsingOptions);
            }
        };
    }

    private ClassNode readClassNode(String name, int parsingOptions) throws ClassNotFoundException, IOException {
        String resource = name.replace('.', '/') + ".class";
        try (InputStream in = classLoader.getResourceAsStream(resource)) {
            if (in == null) {
                throw new ClassNotFoundException(name);
            }
            ClassNode node = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(node, parsingOptions);
            return node;
        }
    }

    public ITransformerProvider transformerProvider() {
        return new ITransformerProvider() {
            @Override
            public Collection<ITransformer> getTransformers() {
                return Collections.unmodifiableList(transformers);
            }

            @Override
            public Collection<ITransformer> getDelegatedTransformers() {
                return Collections.emptyList();
            }

            @Override
            public void addTransformerExclusion(String name) {
                if (name != null) {
                    transformerExclusions.add(name);
                }
            }
        };
    }

    public void registerTransformer(ITransformer transformer) {
        transformers.add(Objects.requireNonNull(transformer, "transformer must not be null"));
    }

    public IClassTracker classTracker() {
        return new IClassTracker() {
            @Override
            public void registerInvalidClass(String className) {
                if (className != null) {
                    invalidClasses.add(className);
                }
            }

            @Override
            public boolean isClassLoaded(String className) {
                if (invalidClasses.contains(className)) {
                    return false;
                }
                try {
                    classLoader.loadClass(className);
                    return true;
                } catch (ClassNotFoundException | LinkageError e) {
                    return false;
                }
            }

            @Override
            public String getClassRestrictions(String className) {
                return null;
            }
        };
    }

    public Set<String> getInvalidClasses() {
        return Set.copyOf(invalidClasses);
    }

    public Set<String> getTransformerExclusions() {
        return Set.copyOf(transformerExclusions);
    }
}
