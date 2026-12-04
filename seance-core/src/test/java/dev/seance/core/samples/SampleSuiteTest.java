package dev.seance.core.samples;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;

/** Req 3.14, 22.4: every bundled sample parses and validates. */
class SampleSuiteTest {

    static List<Path> samples() {
        return SampleFiles.cblFiles();
    }

    @Test
    void atLeastSixSamplesExist() {
        assertThat(samples()).hasSizeGreaterThanOrEqualTo(6);
    }

    @ParameterizedTest
    @MethodSource("samples")
    void sampleParsesAndValidates(Path sample) {
        Program parsed = new FrontEnd().parse(SampleFiles.read(sample));
        Program validated = new Validator().validate(parsed);
        assertThat(validated).isSameAs(parsed);
        assertThat(validated.programId()).isEqualTo(SampleFiles.baseName(sample).toUpperCase());
    }
}
