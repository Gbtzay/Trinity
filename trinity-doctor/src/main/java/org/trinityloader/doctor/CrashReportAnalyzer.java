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

        return new DiagnosticResult(false, null, null, "未知底层异常", "请查看完整的 trinity.log 日志以获取更多信息");
    }
}
