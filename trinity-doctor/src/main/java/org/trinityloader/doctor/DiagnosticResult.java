package org.trinityloader.doctor;

public record DiagnosticResult(
    boolean isIdentified,
    String targetClass,
    String responsibleModHint,
    String rootCause,
    String suggestedFix
) {}
