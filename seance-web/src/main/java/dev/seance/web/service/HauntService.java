package dev.seance.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.Seance;
import dev.seance.core.TranslationResult;
import dev.seance.core.verify.JavaMutator;
import dev.seance.core.verify.Verdict;
import dev.seance.core.verify.VerificationReport;
import dev.seance.core.verify.Verifier;
import dev.seance.core.verify.VerifyOptions;
import dev.seance.web.api.BusyException;
import dev.seance.web.api.NothingToHauntException;
import dev.seance.web.api.RequestReader;
import dev.seance.web.api.VerifyResponse;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * "Haunt the Java": verifies one single-site mutant of the server's own translation, so a visitor can watch
 * the checker catch a wrong translation. The request carries COBOL only; Java never comes from the client.
 */
@Service
public class HauntService {

    static final SequencedSet<String> ALLOWED_FIELDS = new LinkedHashSet<>(List.of("source", "runs", "seed"));

    private static final Logger LOG = LoggerFactory.getLogger(HauntService.class);

    private final Verifier verifier;
    private final ReportMapper mapper;

    public HauntService(Verifier verifier, ReportMapper mapper) {
        this.verifier = verifier;
        this.mapper = mapper;
    }

    public VerifyResponse haunt(JsonNode body) {
        RequestReader.rejectUnknownFields(body, ALLOWED_FIELDS, "/api/haunt");
        String source = RequestReader.source(body);
        SourceGuard.check(source);
        int runs = RequestReader.runs(body);
        long seed = RequestReader.seed(body).orElseGet(() -> ThreadLocalRandom.current().nextLong());
        TranslationResult translation = Seance.translate(source);
        JavaMutator.Mutant mutant = select(translation.javaSource(), seed);
        LOG.info("haunt {} runs={} mutant={} line {}", SourceLog.describe(source), runs, mutant.operator(),
                mutant.line());
        VerificationReport report = verifier.verifyMutant(source,
                VerifyOptions.defaults().withRuns(runs).withSeed(seed), mutant);
        if (report.verdict() == Verdict.BUSY) {
            throw new BusyException();
        }
        return mapper.map(report).withMutation(mutation(translation.javaSource(), mutant));
    }

    /** The mutant for this seed: the same translation and seed always give the same mutant. */
    static JavaMutator.Mutant select(String javaSource, long seed) {
        List<JavaMutator.Mutant> mutants = JavaMutator.all(javaSource);
        if (mutants.isEmpty()) {
            throw new NothingToHauntException();
        }
        return mutants.get(new SplittableRandom(seed).nextInt(mutants.size()));
    }

    static VerifyResponse.Mutation mutation(String javaSource, JavaMutator.Mutant mutant) {
        String[] original = javaSource.split("\n", -1);
        String[] mutated = mutant.source().split("\n", -1);
        int index = mutant.line() - 1;
        return new VerifyResponse.Mutation(mutant.operator().name(), mutant.line(), original[index], mutated[index]);
    }
}
