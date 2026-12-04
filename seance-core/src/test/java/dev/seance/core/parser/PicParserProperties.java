package dev.seance.core.parser;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import dev.seance.core.ast.AlphanumericPic;
import dev.seance.core.ast.NumericPic;
import dev.seance.core.ast.TypedPic;
import dev.seance.core.gen.PicArbitraries;
import dev.seance.core.gen.PicArbitraries.GeneratedPic;

class PicParserProperties {

    @Provide
    Arbitrary<GeneratedPic> pics() {
        return PicArbitraries.arbitraryPic();
    }

    // Feature: cobol-parser, Property 6: PIC parsing fidelity
    @Property(tries = 200)
    void picParsingFidelity(@ForAll("pics") GeneratedPic pic) {
        TypedPic parsed = new PicParser().parse(pic.text(), 1, 1);
        if (pic.numeric()) {
            assertThat(parsed).as(pic.text()).isEqualTo(new NumericPic(pic.intDigits(), pic.decDigits(), pic.signed()));
        } else {
            assertThat(parsed).as(pic.text()).isEqualTo(new AlphanumericPic(pic.length()));
        }
    }
}
