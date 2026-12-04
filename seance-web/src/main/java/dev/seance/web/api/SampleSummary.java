package dev.seance.web.api;

/** One entry of {@code GET /api/samples}. */
public record SampleSummary(String id, String title, String description) {
}
