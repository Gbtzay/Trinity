package org.trinityloader.doctor;

public class CrashReportAnalyzer {

    public DiagnosticResult analyze(Throwable throwable) {
        if (throwable == null) {
            return new DiagnosticResult(false, null, null, "未知底层异常", "请查看完整的 trinity.log 日志以获取更多信息");
        }

        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains("MixinTransformerError")) {
                String targetClass = "unknown";
                String modHint = "unknown";
                if (message.contains("targeting ")) {
                    targetClass = message.substring(message.indexOf("targeting ") + 10).trim();
                }
                if (message.contains(".mixins.json")) {
                    int end = message.indexOf(".mixins.json");
                    int start = message.lastIndexOf(" ", end);
                    if (start >= 0) {
                        modHint = message.substring(start + 1, end).trim();
                    } else {
                        modHint = message.substring(0, end).trim();
                    }
                }
                return new DiagnosticResult(
                    true,
                    targetClass,
                    modHint,
                    "Mixin 注入冲突：检测到可能存在跨模组对同一方法的冲突注入或覆写",
                    "建议检查是否存在 " + modHint + " 的 NeoForge 原生版本，或向 Trinity 提交仲裁规则"
                );
            }
            current = current.getCause();
        }

        // Fabric shim gaps: a remapped Fabric mod references a Fabric API
        // class Trinity has not shimmed yet. The Methodref corruption check
        // comes first because its message also embeds a fabric-api reference.
        for (current = throwable; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains("must be Methodref constant")) {
                return new DiagnosticResult(true, "remap:Methodref", "重映射管线",
                    "重映射后的模组字节码出现非法方法引用（must be Methodref constant）——"
                        + "通常为垫片签名与真实 Fabric API 不一致（返回类型不同）",
                    "核对垫片类的方法签名与真实 Fabric API 完全一致（含返回类型），"
                        + "并确认重映射管线未破坏常量池");
            }
        }
        for (current = throwable; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && (message.contains("net.fabricmc.fabric.api.")
                    || message.contains("net/fabricmc/fabric/api/"))) {
                var matcher = java.util.regex.Pattern
                    .compile("net[./]fabricmc[./]fabric[./]api[./][a-zA-Z0-9_./]+")
                    .matcher(message);
                String missing = matcher.find() ? matcher.group().replace("/", ".") : "unknown Fabric API class";
                return new DiagnosticResult(true, missing, "Fabric API shim",
                    "Fabric API 垫片覆盖缺口：模组引用了 " + missing + "，Trinity 尚未提供该类",
                    "在 Trinity 的 Fabric API 垫片中实现 " + missing + "（参考真实 Fabric API 签名）");
            }
        }

        return new DiagnosticResult(false, null, null, "未知底层异常", "请查看完整的 trinity.log 日志以获取更多信息");
    }
}
