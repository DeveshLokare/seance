package dev.seance.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import dev.seance.core.ast.Program;
import dev.seance.core.parser.FrontEnd;
import dev.seance.core.semantic.Validator;
import dev.seance.core.translate.JavaEmitter;
import dev.seance.core.translate.JavaNames;
import dev.seance.core.translate.NameMapper;
import dev.seance.core.verify.VerificationReport;
import dev.seance.core.verify.Verifier;
import dev.seance.core.verify.VerifyOptions;

/** The translator facade: COBOL text in, Java source (or a precise error) out. */
public final class Seance {

    private Seance() {
    }

    /**
     * Normalizes, lexes, parses and validates {@code cobolSource}, then names and emits the Java class.
     *
     * @throws ParseException              for malformed source (unchanged from the front end)
     * @throws UnsupportedFeatureException for a construct outside the supported subset (unchanged)
     * @throws TranslationException        for a statement too large to translate or an internal error
     */
    public static TranslationResult translate(String cobolSource) {
        return translate(cobolSource, UnaryOperator.identity());
    }

    /** Test hook: {@code afterValidation} may replace the validated program before it is emitted. */
    static TranslationResult translate(String cobolSource, UnaryOperator<Program> afterValidation) {
        Program program = new FrontEnd().parse(cobolSource);
        new Validator().validate(program);
        JavaEmitter emitter = new JavaEmitter();
        try {
            Program toEmit = afterValidation.apply(program);
            JavaNames names = new NameMapper().map(toEmit);
            JavaEmitter.Result emitted = emitter.emit(toEmit, names);
            List<String> warnings = new ArrayList<>(names.warnings());
            warnings.addAll(emitted.warnings());
            return new TranslationResult(emitted.source(), names.className(), names.nameMap(), warnings);
        } catch (SeanceException e) {
            throw e;
        } catch (RuntimeException | Error e) {
            throw new TranslationException("Internal error while translating the statement at line "
                    + emitter.currentLine() + ": " + e, emitter.currentLine(), emitter.currentColumn(), e);
        }
    }

    /** {@link #verify(String, VerifyOptions)} with the default options (100 runs, random seed). */
    public static VerificationReport verify(String cobolSource) {
        return verify(cobolSource, VerifyOptions.defaults());
    }

    /**
     * Translates {@code cobolSource}, runs the original through GnuCOBOL and the generated Java on the same
     * generated inputs, and compares their output. The runtime comes from {@code SEANCE_RUNTIME_JAR}, read on
     * every call.
     *
     * @throws ParseException              for malformed source or source over 50 KB
     * @throws UnsupportedFeatureException for a construct outside the supported subset
     * @throws TranslationException        when translation fails
     */
    public static VerificationReport verify(String cobolSource, VerifyOptions options) {
        return Verifier.fromEnvironment().verify(cobolSource, options);
    }

    /** As {@link #verify(String, VerifyOptions)} with the runtime classpath entry given directly (tests). */
    public static VerificationReport verify(String cobolSource, VerifyOptions options, Path runtimeEntry) {
        return new Verifier(runtimeEntry, Verifier.defaultCobc()).verify(cobolSource, options);
    }
}