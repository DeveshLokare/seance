package dev.seance.core.translate;

/** One javac diagnostic on generated source. */
public record CompilerDiagnostic(String kind, long line, long column, String message) {
}
