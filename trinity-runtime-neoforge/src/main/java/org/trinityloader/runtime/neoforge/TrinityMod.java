package org.trinityloader.runtime.neoforge;

import java.nio.file.Path;

import net.fabricmc.api.EnvType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLDedicatedServerSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.bridge.fabric.networking.FabricNetworkingBridge;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.BootstrapResult;
import org.trinityloader.core.TrinityBootstrap;
import org.trinityloader.core.TrinityPhase;
import org.trinityloader.runtime.neoforge.bridge.FabricMixinRegistrar;
import org.trinityloader.runtime.neoforge.bridge.MultiplayerSmokeProbe;
import org.trinityloader.runtime.neoforge.bridge.NeoForgeEventBridge;
import org.trinityloader.runtime.neoforge.bridge.TrinityNetworkingRuntime;

/**
 * NeoForge entrypoint for Trinity. FML constructs this class during mod
 * construction; Trinity's own pipeline (discovery, remapping, class loading) is
 * prepared here, while the Fabric lifecycle is driven by FML's mod-bus events:
 *
 * <pre>
 * P0/P1  mod construction       (this constructor -> TrinityBootstrap.prepare)
 * P2     FMLCommonSetupEvent    -> Fabric ModInitializer.onInitialize
 * P3     FMLClient/DedicatedServerSetupEvent -> environment initializers
 * P4     FMLLoadCompleteEvent   -> load complete
 * P5     ServerStartedEvent     -> game ready
 * </pre>
 */
@Mod(TrinityMod.MOD_ID)
public final class TrinityMod {
    public static final String MOD_ID = "trinity";
    private static final Logger LOGGER = LoggerFactory.getLogger("Trinity");

    private final EnvType envType;
    private final TrinityBootstrap bootstrap;
    private volatile boolean fabricCommonInitialized = false;
    private volatile boolean fabricEnvInitialized = false;
    private final FabricNetworkingBridge networkingBridge;
    private final boolean ffapiPresent;
    private BootstrapResult bootstrapResult;

    public TrinityMod(IEventBus modEventBus, ModContainer modContainer) {
        this.envType = FMLEnvironment.dist.isClient() ? EnvType.CLIENT : EnvType.SERVER;
        var modList = net.neoforged.fml.ModList.get();
        this.ffapiPresent = modList != null
            && (modList.isLoaded("fabric_api") || modList.isLoaded("forgified_fabric_api"));

        LOGGER.info("==================================================");
        LOGGER.info("  Trinity Unified Mod Loader (NeoForge runtime)   ");
        LOGGER.info("  Environment: {}", envType);
        LOGGER.info("==================================================");
        if (ffapiPresent) {
            LOGGER.info("[Trinity] Forgified Fabric API detected (Option B mode); deferring Fabric API shims to FFAPI");
        }

        modEventBus.addListener(this::onRegisterEvent);
        // Functional acceptance: NeoForge GameTest registration.
        modEventBus.addListener(
            (net.neoforged.neoforge.event.RegisterGameTestsEvent event) ->
                org.trinityloader.runtime.neoforge.gametest.TrinityGameTests
                    .onRegisterGameTests(event));
        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::onDedicatedServerSetup);
        modEventBus.addListener(
            (net.neoforged.neoforge.event.AddPackFindersEvent event) ->
                org.trinityloader.runtime.neoforge.bridge.FabricResourcePackBridge
                    .onAddPackFinders(event, bootstrapResult));
        if (ffapiPresent && FMLEnvironment.dist.isClient()) {
            modEventBus.addListener(
                net.neoforged.bus.api.EventPriority.HIGH,
                (net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) -> {
                    if (!fabricEnvInitialized) {
                        fabricEnvInitialized = true;
                        LOGGER.info("[Trinity] P3_ENV_SETUP (client, pre-RegisterKeyMappingsEvent for FFAPI)");
                        runEnvironmentInit();
                    }
                });
        }
        modEventBus.addListener(this::onLoadComplete);
        if (!ffapiPresent) {
            modEventBus.addListener(this::onBuildCreativeTabContents);
        }
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);

        // M3: expose Fabric payload channels on NeoForge's native registrar.
        this.networkingBridge = new FabricNetworkingBridge((channel, direction, payload) -> {
            // Outbound Fabric sends are routed by the runtime networking layer (M3 follow-up).
        });
        if (!ffapiPresent) {
            modEventBus.addListener((RegisterPayloadHandlersEvent event) ->
                TrinityNetworkingRuntime.registerPayloadHandlers(event, networkingBridge));
        }

        // Both in-world probes use the same Fabric play receiver and bridge.
        var multiplayerSmoke = envType == EnvType.SERVER && Boolean.getBoolean(MultiplayerSmokeProbe.ENABLE_PROPERTY)
            ? new MultiplayerSmokeProbe() : null;
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playC2S()
            .register(org.trinityloader.runtime.neoforge.bridge.TrinitySmokePayload.TYPE,
                org.trinityloader.runtime.neoforge.bridge.TrinitySmokePayload.CODEC);
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
            org.trinityloader.runtime.neoforge.bridge.TrinitySmokePayload.TYPE,
            (payload, context) -> {
                LOGGER.info("[Trinity] Bridge smoke payload received (magic=0x{}) - C2S round trip OK",
                    Integer.toHexString(payload.magic()));
                if (multiplayerSmoke != null) {
                    multiplayerSmoke.onServerPayload(payload, context);
                }
            });

        // M3: forward NeoForge game events into the Fabric callback shims.
        if (!ffapiPresent) {
            NeoForgeEventBridge.registerAll();
        }

        // Observability: data maps gate several world-gen hooks.
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.registries.datamaps.DataMapsUpdatedEvent event) ->
                LOGGER.info("[Trinity] DataMapsUpdated: cause={}", event.getCause()));
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.event.AddReloadListenerEvent event) ->
                LOGGER.info("[Trinity] AddReloadListener fired (server resources reload)"));
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.event.TagsUpdatedEvent event) ->
                LOGGER.info("[Trinity] TagsUpdated: shouldUpdateStaticData={}", event.shouldUpdateStaticData()));
        NeoForge.EVENT_BUS.addListener(
            (net.neoforged.neoforge.event.server.ServerAboutToStartEvent event) ->
                LOGGER.info("[Trinity] ServerAboutToStart fired (game bus alive)"));

        this.bootstrap = new TrinityBootstrap(
            FMLPaths.GAMEDIR.get(),
            envType,
            TrinityBootstrap.DEFAULT_TRINITY_VERSION,
            TrinityBootstrap.DEFAULT_MINECRAFT_VERSION);
        // NeoForge/FML already owns non-Fabric mod jars; never reload them here.
        this.bootstrap.setClasspathFilter(mod -> mod.type() == ModType.FABRIC);
        // Fabric mods reference Minecraft classes: parent Trinity's class
        // loader on the TRANSFORMER loader this mod runs in, not the bootstrap
        // layer that hosts the Trinity libraries.
        this.bootstrap.setParentClassLoader(TrinityMod.class.getClassLoader());
        // The remapper needs the game jar materialized to apply member
        // mappings (class-name-only references are not enough). In dev the
        // explicit sysprop jars are prebuilt; in production the located
        // Mojmap game jar is remapped to intermediary on first launch.
        this.bootstrap.setRemapClasspathJars(
            org.trinityloader.runtime.neoforge.bridge.IntermediaryClasspathProvider.provide(
                net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(".trinity").resolve("cache")));
        // Mixin audits check targets of remapped mixin classes, which end up
        // in TWO namespaces in one jar: Type-form targets are already Mojmap
        // (TinyRemapper remapped them), string-form targets refmap to
        // intermediary - so the audit consults both sources.
        var intermediaryJars = org.trinityloader.runtime.neoforge.bridge.IntermediaryClasspathProvider.provide(
            net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(".trinity").resolve("cache"));
        var auditJars = new java.util.ArrayList<>(intermediaryJars);
        auditJars.addAll(org.trinityloader.runtime.neoforge.bridge.GameJarLocator.locateRuntimeGameJars());
        this.bootstrap.setRuntimeGameJars(auditJars);

        try {
            this.bootstrapResult = bootstrap.prepare();
        } catch (Exception e) {
            LOGGER.error("[Trinity] Bootstrap failed: {}", e.getMessage(), e);
            throw new IllegalStateException("Trinity bootstrap failed", e);
        }

        // Install the FabricLoader shim: real mods call FabricLoader.getInstance()
        // from entrypoints, so the resolved metadata must be in place first.
        try {
            var mapping = org.trinityloader.remapper.engine.BuiltinMappingResolver
                .getOrExtractMapping(TrinityBootstrap.DEFAULT_MINECRAFT_VERSION);
            var mappingIndex = org.trinityloader.remapper.mixin.TinyMappingIndex.load(mapping);
            var entries = new java.util.ArrayList<org.trinityloader.runtime.neoforge.loader.TrinityLoaderImpl.ModEntry>();
            // modId -> entrypoint key -> declarations, for FabricLoader
            // .getEntrypoints("jade"/"modmenu"/...) lookups mods perform for
            // their own plugin systems.
            var entrypointsByMod = new java.util.LinkedHashMap<String, java.util.Map<String, java.util.List<String>>>();
            // Trinity itself is a mod from the mods' point of view (loaded by
            // FML, not by Trinity's own discovery), but FabricLoader.isModLoaded
            // must report it.
            entries.add(new org.trinityloader.runtime.neoforge.loader.TrinityLoaderImpl.ModEntry(
                TrinityMod.MOD_ID, "Trinity Unified Mod Loader", TrinityBootstrap.DEFAULT_TRINITY_VERSION,
                net.neoforged.fml.loading.FMLPaths.MODSDIR.get()));
            bootstrapResult.mods().forEach(mod -> {
                entries.add(new org.trinityloader.runtime.neoforge.loader.TrinityLoaderImpl.ModEntry(
                    mod.id(),
                    mod.name(),
                    mod.version(),
                    mod.sourceFile() == null ? null : mod.sourceFile().getParent()));
                entrypointsByMod.put(mod.id(), mod.lifecycleEntrypoints());
            });
            if (!ffapiPresent) {
                net.fabricmc.loader.api.FabricLoader.setInstance(
                    new org.trinityloader.runtime.neoforge.loader.TrinityLoaderImpl(
                        envType, gameDirForLoader(), entries, mappingIndex,
                        java.util.Map.copyOf(entrypointsByMod), bootstrapResult.classLoader()));
                LOGGER.info("[Trinity] FabricLoader shim installed ({} mod containers)", entries.size());
            } else {
                LOGGER.info("[Trinity] Using Forgified Fabric Loader instance (Option B mode)");
            }
        } catch (Exception e) {
            LOGGER.error("[Trinity] FabricLoader shim installation failed: {}", e.getMessage(), e);
        }

        // M4: register remapped Fabric mixin configs before MC classes transform.
        FabricMixinRegistrar.register(bootstrapResult);
    }

    /**
     * Content-registry bridge: the RegisterEvent dispatch window is the only
     * phase where NeoForge registries are writable (spike-verified: item, block
     * and sound_event all accept direct writes there, even cross-registry).
     * Fabric mods call Registry.register directly from onInitialize, so Fabric
     * common init must run inside this window - moving it here from common
     * setup makes Fabric content mods work without any bytecode interception.
     */
    private Path gameDirForLoader() {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
    }

    private void onRegisterEvent(RegisterEvent event) {
        if (fabricCommonInitialized) {
            return;
        }
        fabricCommonInitialized = true;
        LOGGER.info("[Trinity] P2_COMMON_INIT in registry phase (RegisterEvent: {})",
            event.getRegistryKey().location());
        runCommonInit();
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("[Trinity] FMLCommonSetupEvent reached (Fabric init already done in registry phase)");
        event.enqueueWork(() ->
            org.trinityloader.runtime.neoforge.bridge.ForgeModBridge.dispatchForgeMods(
                bootstrapResult, FMLEnvironment.dist.isClient()));
    }

    private void runCommonInit() {
        try {
            bootstrap.runCommonInit(bootstrapResult);
        } catch (Exception e) {
            LOGGER.error("[Trinity] Common initialization failed: {}", e.getMessage(), e);
        }
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        if (!fabricEnvInitialized) {
            fabricEnvInitialized = true;
            LOGGER.info("[Trinity] P3_ENV_SETUP (client)");
            event.enqueueWork(this::runEnvironmentInit);
        }
    }

    private void onDedicatedServerSetup(FMLDedicatedServerSetupEvent event) {
        LOGGER.info("[Trinity] P3_ENV_SETUP (dedicated server)");
        event.enqueueWork(this::runEnvironmentInit);
    }

    private void runEnvironmentInit() {
        try {
            bootstrap.runEnvironmentInit(bootstrapResult);
        } catch (Exception e) {
            LOGGER.error("[Trinity] Environment initialization failed: {}", e.getMessage(), e);
        }
    }

    private void onBuildCreativeTabContents(
        net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        // Fabric-style creative tab modification bridge.
        net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents.dispatch(
            event.getTabKey(), event::accept);
    }

    private void onLoadComplete(FMLLoadCompleteEvent event) {
        bootstrapResult.lifecycle().fire(TrinityPhase.P4_LOAD_COMPLETE, bootstrapResult.context());
        LOGGER.info("[Trinity] P4_LOAD_COMPLETE ("
            + bootstrapResult.mods().size() + " discovered mods, "
            + bootstrapResult.classpathJars().size() + " jars on Trinity classpath)");
        logDegradationSummary();
        if (!FMLEnvironment.dist.isClient()) {
            return;
        }
        if (Boolean.getBoolean(MultiplayerSmokeProbe.ENABLE_PROPERTY)) {
            org.trinityloader.runtime.neoforge.bridge.ClientSmokeHook.awaitQuickPlayMultiplayer();
        } else if (Boolean.getBoolean("trinity.clientSmoke")) {
            // Loaded only in the client branch so the dedicated server never
            // touches Minecraft client classes. In-world joining is opt-in:
            // the dev environment's integrated-server data maps do not bind
            // (reproduced with zero Trinity-loaded mods), making world joins
            // crash-prone or stall-prone here.
            if (Boolean.getBoolean("trinity.clientSmokeWorld")) {
                org.trinityloader.runtime.neoforge.bridge.ClientSmokeHook.joinWorldAndExercise();
            } else {
                org.trinityloader.runtime.neoforge.bridge.ClientSmokeHook.exitAfterLoad();
            }
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        bootstrapResult.lifecycle().fire(TrinityPhase.P5_GAME_READY, bootstrapResult.context());
        LOGGER.info("[Trinity] P5_GAME_READY");
        if (Boolean.getBoolean("neoforge.gameTestServer")) {
            try {
                var id = net.minecraft.resources.ResourceLocation.parse(
                    "trinity:trinityrealmodtests.empty3x3");
                var opt = event.getServer().getStructureManager().get(id);
                LOGGER.info("[Trinity] Probe structure lookup {} -> present={}", id, opt.isPresent());
                for (String probeId : new String[] {
                        "trinitygametests.empty3x3", "trinityrealmodtests.empty3x3"}) {
                    var plain = net.minecraft.resources.ResourceLocation.parse(
                        "trinity:" + probeId);
                    LOGGER.info("[Trinity] Probe {} -> present={}", plain,
                        event.getServer().getStructureManager().get(plain).isPresent());
                }
            } catch (Throwable t) {
                LOGGER.warn("[Trinity] Probe structure lookup failed: {}", t.toString());
            }
        }
        // Late listener-failure degradations are summarized by the event
        // bridge after the final fabric dispatch.
    }

    /**
     * Acceptance artifact: fault-isolated shim degradations (entrypoints and
     * listeners that hit {@code LinkageError} because the shim surface does
     * not yet provide what they reference), summarized instead of silently
     * skipped.
     */
    private void logDegradationSummary() {
        int count = org.trinityloader.core.TrinityDegradations.count();
        int optionalCount = org.trinityloader.core.TrinityDegradations.optionalCount();
        if (count == 0) {
            LOGGER.info("[Trinity] Fabric shim degradations: 0");
        } else {
            LOGGER.warn("[Trinity] Fabric shim degradations: {} (isolated; launch continued)", count);
            for (String detail : org.trinityloader.core.TrinityDegradations.details()) {
                LOGGER.warn("[Trinity] degraded: {}", detail);
            }
        }
        if (optionalCount > 0) {
            LOGGER.info("[Trinity] Optional integrations skipped (mod absent): {}", optionalCount);
            for (String detail : org.trinityloader.core.TrinityDegradations.optionalDetails()) {
                LOGGER.info("[Trinity] optional-skipped: {}", detail);
            }
        }
        // Late degradations (SERVER_STARTED listeners) are printed as an
        // incremental tail by the event bridge.
        if (!ffapiPresent) {
            org.trinityloader.runtime.neoforge.bridge.NeoForgeEventBridge.syncDegradationCursor();
        }
    }
}
