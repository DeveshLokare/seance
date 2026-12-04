package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ModelListTest {

    @Test
    void defaults() {
        assertThat(ModelList.parse(null, null).ids())
                .containsExactly("nvidia/nemotron-3-ultra-550b-a55b:free", "google/gemma-4-31b-it:free");
        assertThat(ModelList.parse("  ", null).ids()).first().isEqualTo(ModelList.DEFAULT_MODEL);
    }

    @Test
    void blankFallbacksMeanNone() {
        assertThat(ModelList.parse("a/b:free", "").ids()).containsExactly("a/b:free");
        assertThat(ModelList.parse("a/b:free", " , ,").ids()).containsExactly("a/b:free");
    }

    @Test
    void entriesAreTrimmedAndDuplicatesDropped() {
        assertThat(ModelList.parse(" a/b:free ", "c/d:free, a/b:free ,c/d:free,,e.f-g_1/h~i:free").ids())
                .containsExactly("a/b:free", "c/d:free", "e.f-g_1/h~i:free");
    }

    @ParameterizedTest
    @ValueSource(strings = {"openai/gpt-4o", "a/b:free:extra", "a/b:FREE", "a b:free", "a/b:free\u0000",
            "a/b\t:free", ":free", "-a/b:free", "a/b:free,c/d:free"})
    void paidOrMalformedModelIdsAreRejectedNamingTheVariable(String id) {
        assertThatThrownBy(() -> ModelList.parse(id, ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("SEANCE_LLM_MODEL: model '")
                .hasMessageEndingWith("' is not a free model (IDs must end with :free)")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("\u0000", "\t"));
    }

    @Test
    void badFallbacksNameTheFallbackVariable() {
        assertThatThrownBy(() -> ModelList.parse("a/b:free", "c/d:free, anthropic/claude-3-opus"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("SEANCE_LLM_FALLBACK_MODELS: model 'anthropic/claude-3-opus' is not a free model "
                        + "(IDs must end with :free)");
        assertThatThrownBy(() -> ModelList.parse("a/b:free", "c/\u0001d:free"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void controlCharactersAreEscapedInTheMessage() {
        assertThat(ModelList.escape("a\u0007b")).isEqualTo("a\\u0007b");
    }

    @Test
    void theRecordRefusesPaidIds() {
        assertThatThrownBy(() -> new ModelList(List.of("x/y"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ModelList(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
