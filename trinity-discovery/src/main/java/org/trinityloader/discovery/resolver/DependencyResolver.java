package org.trinityloader.discovery.resolver;

import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.common.version.VersionRange;

import java.util.*;

public class DependencyResolver {
    private final Map<String, String> virtualProviders = new HashMap<>();

    public DependencyResolver(String trinityVersion, String mcVersion) {
        virtualProviders.put("trinity", trinityVersion);
        virtualProviders.put("minecraft", mcVersion);
        virtualProviders.put("fabricloader", "0.16.5");
        virtualProviders.put("fabric-api", "0.102.0+1.21.1");
        virtualProviders.put("neoforge", "21.1.65");
        virtualProviders.put("forge", "51.0.33");
        // Most real mods declare a "java" dependency (e.g. ">=21"); provide
        // the running JVM's feature version so they are not pruned.
        virtualProviders.put("java", String.valueOf(Runtime.version().feature()));
    }

    public Map<String, String> getVirtualProviders() {
        return Collections.unmodifiableMap(virtualProviders);
    }

    public void addVirtualProvider(String modId, String version) {
        virtualProviders.put(modId, version);
    }

    public List<ModMetadata> resolve(List<ModMetadata> rawMods) {
        // 去重：同名 modId 优先保留 NeoForge
        Map<String, ModMetadata> byId = new LinkedHashMap<>();
        for (ModMetadata mod : rawMods) {
            if (!byId.containsKey(mod.id())) {
                byId.put(mod.id(), mod);
            } else {
                ModMetadata existing = byId.get(mod.id());
                if (existing.type() == ModType.FABRIC && mod.type() == ModType.NEOFORGE) {
                    byId.put(mod.id(), mod);
                }
            }
        }

        // 校验依赖并过滤（迭代修剪无法满足传递依赖的模组）
        boolean changed = true;
        while (changed) {
            changed = false;
            Iterator<Map.Entry<String, ModMetadata>> it = byId.entrySet().iterator();
            while (it.hasNext()) {
                ModMetadata mod = it.next().getValue();
                boolean satisfied = true;
                for (Map.Entry<String, String> dep : mod.dependencies().entrySet()) {
                    String depId = dep.getKey();
                    VersionRange range = VersionRange.parse(dep.getValue());
                    String version = virtualProviders.get(depId);
                    if (version == null && byId.containsKey(depId)) {
                        version = byId.get(depId).version();
                    }
                    if (version == null || !range.matches(version)) {
                        satisfied = false;
                        break;
                    }
                }
                if (!satisfied) {
                    it.remove();
                    changed = true;
                }
            }
        }

        // 拓扑排序 (Post-order DFS 生成依赖在前、被依赖在后的拓扑顺序)
        List<ModMetadata> result = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Set<String> visiting = new HashSet<>();

        for (ModMetadata mod : byId.values()) {
            if (!visited.contains(mod.id())) {
                topologicalDfs(mod, byId, visited, visiting, result);
            }
        }
        return result;
    }

    private void topologicalDfs(
        ModMetadata mod,
        Map<String, ModMetadata> byId,
        Set<String> visited,
        Set<String> visiting,
        List<ModMetadata> result
    ) {
        visiting.add(mod.id());
        for (String depId : mod.dependencies().keySet()) {
            if (byId.containsKey(depId)) {
                if (!visited.contains(depId)) {
                    if (!visiting.contains(depId)) {
                        topologicalDfs(byId.get(depId), byId, visited, visiting, result);
                    }
                }
            }
        }
        visiting.remove(mod.id());
        visited.add(mod.id());
        result.add(mod);
    }
}
