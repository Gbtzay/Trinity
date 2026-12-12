package org.trinityloader.doctor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Attributes Trinity's shim-degradation log lines (the {@code [Trinity] degraded:}
 * entries summarized at load complete) to known coexistence boundaries. Where
 * the boundary is understood, the doctor explains it instead of leaving an
 * opaque exception; unknown lines fall through as shim-coverage work items.
 */
public class DegradationLogAnalyzer {

    private static final Map<String, BiFunction<String, String, DiagnosticResult>> RULES =
        new LinkedHashMap<>();

    static {
        rule("cannot inherit from final class net.minecraft.world.item.crafting.Ingredient",
            (where, rest) -> new DiagnosticResult(true,
                "net.minecraft.world.item.crafting.Ingredient", "fabric-recipe-api-v1",
                "已知共存边界：NeoForge 将 Ingredient 声明为 final，fabric-api 的 CustomIngredientImpl "
                    + "无法继承它（IncompatibleClassChangeError）",
                "属于已归档的兼容性边界，不影响其余模组加载；如需配方自定义，安装提供该功能的"
                    + " NeoForge 原生模组，或等待 Trinity 提供 Ingredient 桥接"));
        rule("Implemented via mixin",
            (where, rest) -> new DiagnosticResult(true, where, "fabric-attachment-api-v1",
                "已知共存边界：该 API 的实现依赖注入到早期已加载类的 mixin，"
                    + "Trinity 的 mixin 注册时机（模组构造期）晚于目标类加载",
                "属于已归档的时机限制；根治需要在 ITransformationService 层更早注册 mixin，"
                    + "已在 Trinity 后续路线图中"));
        rule("Unsupported registry: minecraft:menu",
            (where, rest) -> new DiagnosticResult(true, "minecraft:menu", "fabric-screen-handler-api-v1",
                "已知共存边界：菜单（menu）注册表由 NeoForge 原生管理，"
                    + "fabric 的 screenhandler 注册路径不适用",
                "属于预期内的职责让位；GUI 类模组功能请依赖 NeoForge 原生注册路径"));
        rule("org.tomlj.Toml",
            (where, rest) -> new DiagnosticResult(true, "org.tomlj.Toml", "trinity-runtime",
                "已知部署边界：该环境 classpath 无 tomlj（专用服务器 run 脚本不读取 Trinity "
                    + "profile 的库引用），NeoForge 侧模组清单的 TOML 扫描降级",
                "仅影响 NeoForge 侧 mod 的 Trinity 侧识别（FML 已自行加载它们，Fabric 模组"
                    + "使用 fabric.mod.json 不受影响）；如需消除，将该环境的 classpath 加上 "
                    + "org.tomlj:tomlj:1.1.1"));
        rule("net.minecraft.tags.TagKey.getTranslationKey",
            (where, rest) -> new DiagnosticResult(true, "net.minecraft.tags.TagKey",
                "fabric-convention-tags-v2",
                "已知共存边界：为 TagKey 注入 getTranslationKey 的 mixin 无法应用——"
                    + "目标类在 Trinity 注册 mixin 前已加载（标签系统早于模组构造期）",
                "仅影响 fabric 约定标签的未翻译告警日志，不影响游戏逻辑；"
                    + "根治需 ITransformationService 层早期 mixin 注册，已在路线图中"));
        rule("no payload type has been registered with name",
            (where, rest) -> new DiagnosticResult(true, extractChannel(rest), where,
                "配置/游戏阶段 payload 已由 Trinity 垫片捕获但未同步给真实 Fabric 实现，"
                    + "或对应网络阶段垫片尚未覆盖该通道",
                "若模组自身功能受影响，向 Trinity 报告该通道名以补充对应网络阶段垫片"));
        rule("mezz/jei/",
            (where, rest) -> new DiagnosticResult(true, where, "optional-integration",
                "可选集成缺席：目标模组声明了 JEI 集成，但当前实例未安装 JEI",
                "属于预期跳过，无需处理；如需 JEI 联动，安装对应版本 JEI 即可"));
        rule("me.shedaniel.autoconfig.",
            (where, rest) -> new DiagnosticResult(true, where, "optional-integration",
                "可选集成缺席：目标模组引用了 Cloth Config / AutoConfig，但当前实例未安装",
                "属于预期跳过，不影响核心功能；如需图形配置界面，安装 Cloth Config 即可"));
    }

    public List<DiagnosticResult> analyze(List<String> degradationLines) {
        if (degradationLines == null) {
            return List.of();
        }
        return degradationLines.stream()
            .map(this::analyzeLine)
            .toList();
    }

    public DiagnosticResult analyzeLine(String line) {
        if (line == null || line.isBlank()) {
            return unknown(line);
        }
        for (var entry : RULES.entrySet()) {
            if (line.contains(entry.getKey())) {
                return entry.getValue().apply(extractWhere(line), line);
            }
        }
        return unknown(line);
    }

    private static void rule(String needle, BiFunction<String, String, DiagnosticResult> factory) {
        RULES.put(needle, factory);
    }

    private static String extractWhere(String line) {
        // Lines look like: "<where> :: <root cause>".
        int sep = line.indexOf(" :: ");
        return sep > 0 ? line.substring(0, sep).trim() : line.trim();
    }

    private static String extractChannel(String line) {
        var matcher = java.util.regex.Pattern
            .compile("with name \"([a-z0-9_.-]+:[a-z0-9_/.-]+)\"").matcher(line);
        return matcher.find() ? matcher.group(1) : "unknown channel";
    }

    private static DiagnosticResult unknown(String line) {
        return new DiagnosticResult(false, line, "unknown",
            "未归类的垫片降级：Trinity 尚未覆盖该模组引用的 API 面",
            "向 Trinity 提交该降级行以扩展垫片覆盖：" + line);
    }
}
