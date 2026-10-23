package org.trinityloader.mixin.service;

import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.logging.LoggerAdapterConsole;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassTracker;
import org.spongepowered.asm.service.IMixinAuditTrail;
import org.spongepowered.asm.service.IMixinInternal;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.ITransformerProvider;
import org.spongepowered.asm.util.Constants;
import org.spongepowered.asm.util.ReEntranceLock;

import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.Objects;

/**
 * Trinity's {@link IMixinService}. Suitable for standalone launches where
 * Trinity owns the whole class loading pipeline; on NeoForge, FML's own mixin
 * service remains authoritative and Trinity only registers additional
 * configurations via {@code Mixins.addConfiguration}.
 *
 * <p>Discovered through {@code META-INF/services/org.spongepowered.asm.service.IMixinService}
 * or forced with {@code -Dmixin.service=org.trinityloader.mixin.service.TrinityMixinService}.</p>
 */
public class TrinityMixinService implements IMixinService {
    private final ReEntranceLock lock = new ReEntranceLock(1);
    private final TrinityClassInfrastructure infrastructure;

    public TrinityMixinService() {
        this(new TrinityClassInfrastructure(TrinityMixinService.class.getClassLoader()));
    }

    public TrinityMixinService(TrinityClassInfrastructure infrastructure) {
        this.infrastructure = Objects.requireNonNull(infrastructure, "infrastructure must not be null");
    }

    public TrinityClassInfrastructure getInfrastructure() {
        return infrastructure;
    }

    @Override
    public String getName() {
        return "TrinityMixinService";
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public void prepare() {}

    @Override
    public MixinEnvironment.Phase getInitialPhase() {
        return MixinEnvironment.Phase.PREINIT;
    }

    @Override
    public void offer(IMixinInternal internal) {}

    @Override
    public void init() {}

    @Override
    public void beginPhase() {}

    @Override
    public void checkEnv(Object bootSource) {}

    @Override
    public ReEntranceLock getReEntranceLock() {
        return lock;
    }

    @Override
    public String getSideName() {
        return Constants.SIDE_CLIENT;
    }

    @Override
    public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_21;
    }

    @Override
    public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() {
        return MixinEnvironment.CompatibilityLevel.JAVA_21;
    }

    @Override
    public ILogger getLogger(String name) {
        return new LoggerAdapterConsole(name);
    }

    @Override
    public IClassProvider getClassProvider() {
        return infrastructure.classProvider();
    }

    @Override
    public IClassBytecodeProvider getBytecodeProvider() {
        return infrastructure.bytecodeProvider();
    }

    @Override
    public ITransformerProvider getTransformerProvider() {
        return infrastructure.transformerProvider();
    }

    @Override
    public IClassTracker getClassTracker() {
        return infrastructure.classTracker();
    }

    @Override
    public IMixinAuditTrail getAuditTrail() {
        return null;
    }

    @Override
    public Collection<String> getPlatformAgents() {
        return Collections.emptyList();
    }

    @Override
    public IContainerHandle getPrimaryContainer() {
        return null;
    }

    @Override
    public Collection<IContainerHandle> getMixinContainers() {
        return Collections.emptyList();
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        return infrastructure.getClassLoader().getResourceAsStream(name);
    }
}
