package dev.seance.core.print;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import dev.seance.core.ast.AstEquality;
import dev.seance.core.ast.Program;
import dev.seance.core.gen.ProgramArbitraries;
import dev.seance.core.parser.FrontEnd;

class CobolPrinterProperties {

    private final CobolPrinter printer = new CobolPrinter();

    @Provide
    Arbitrary<Program> programs() {
        return ProgramArbitraries.arbitraryProgram();
    }

    // Feature: cobol-parser, Property 1: Parse-print round trip
    @Property(tries = 200)
    void parsePrintRoundTrip(@ForAll("programs") Program ast) {
        String text = printer.print(ast);
        Program parsed = new FrontEnd().parse(text);
        assertThat(AstEquality.equal(parsed, ast)).as("round trip of:%n%s", text).isTrue();
    }

    // Feature: cobol-parser, Property 2: Print idempotence
    @Property(tries = 200)
    void printIdempotence(@ForAll("programs") Program ast) {
        String first = printer.print(ast);
        String second = printer.print(new FrontEnd().parse(first));
        assertThat(second).isEqualTo(first);
    }
}
