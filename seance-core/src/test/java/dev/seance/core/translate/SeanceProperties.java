package dev.seance.core.translate;

import static org.assertj.core.api.Assertions.assertThat;

import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.print.CobolPrinter;

import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Feature: java-translator. Properties P8 (the output always compiles) and P9 (translation is deterministic)
 * over programs from {@link ProgramArbitraries#arbitraryTranslatableProgram()}.
 */
class SeanceProperties {

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    private static void assertCompiles(String className, String source) {
        try (CompilationResult result = new JavaCompilation(RunHarness.runtimeEntry()).compile(className, source)) {
            assertThat(result.diagnostics()).as("diagnostics for:\n" + source).isEmpty();
            assertThat(result.success()).isTrue();
        }
    }

    /** Feature: java-translator, Property 8: translator output compiles. */
    @Property(tries = 100)
    void translatedProgramsCompile(@ForAll("programs") Program ast) {
        // Straight from the AST ...
        JavaNames names = new NameMapper().map(ast);
        JavaEmitter.Result emitted = new JavaEmitter().emit(ast, names);
        assertCompiles(names.className(), emitted.source());

        // ... and through the facade, from the printed COBOL text.
        TranslationResult translated = Seance.translate(new CobolPrinter().print(ast));
        assertCompiles(translated.className(), translated.javaSource());
    }

    /** Feature: java-translator, Property 9: the same source gives the same result, every time. */
    @Property(tries = 100)
    void translationIsDeterministic(@ForAll("programs") Program ast) {
        String cobol = new CobolPrinter().print(ast);
        TranslationResult one = Seance.translate(cobol);
        TranslationResult two = Seance.translate(cobol);
        assertThat(two).isEqualTo(one);
        assertThat(two.javaSource()).isEqualTo(one.javaSource());
        assertThat(one.javaSource()).doesNotContain("\r");
    }

    /** Two separately built, structurally equal ASTs emit identical text. */
    @Property(tries = 100)
    void equalAstsEmitIdenticalText(@ForAll long seed) {
        Program a = ProgramArbitraries.program(seed);
        Program b = ProgramArbitraries.program(seed);
        assertThat(a).isNotSameAs(b);
        String one = new JavaEmitter().emit(a, new NameMapper().map(a)).source();
        String two = new JavaEmitter().emit(b, new NameMapper().map(b)).source();
        assertThat(two).isEqualTo(one);
    }
}
