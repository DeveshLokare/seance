package dev.seance.core.semantic;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import dev.seance.core.ast.AstEquality;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;

class ValidatorProperties {

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    // Feature: cobol-parser, Property 8: Validator accepts valid programs unchanged
    @Property(tries = 200)
    void validatorAcceptsValidProgramsUnchanged(@ForAll("programs") Program program) {
        Program result = new Validator().validate(program);
        assertThat(result).isSameAs(program);
        assertThat(AstEquality.equal(result, program)).isTrue();
    }
}
