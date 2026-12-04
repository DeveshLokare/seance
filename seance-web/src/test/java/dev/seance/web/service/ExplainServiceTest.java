package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.core.SeanceException;
import dev.seance.core.explain.Explanation;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.core.explain.ExplanationService;
import dev.seance.web.api.ApiTestSupport;
import dev.seance.web.api.ExplainResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class ExplainServiceTest {

    static final SampleCatalog SAMPLES = new SampleCatalog();

    /** A non-sample program: payroll with a different PROGRAM-ID. */
    static String program(String id) {
        return ApiTestSupport.sample("payroll").replace("PROGRAM-ID. PAYROLL.", "PROGRAM-ID. " + id + ".");
    }

    /** Counts calls and answers with {@code answer(callNumber)}. */
    static final class CountingService implements ExplanationService {
        final AtomicInteger calls = new AtomicInteger();
        final Function<Integer, ExplanationResult> answer;

        CountingService(Function<Integer, ExplanationResult> answer) {
            this.answer = answer;
        }

        @Override
        public ExplanationResult explain(ExplanationRequest request) {
            return answer.apply(calls.incrementAndGet());
        }
    }

    static ExplanationResult explained(String summary) {
        return new ExplanationResult.Explained(new Explanation(summary, List.of(), new LinkedHashMap<>()));
    }

    @Test
    void aSampleWithCrlfLineEndingsMatchesItsSampleExplanation() {
        CountingService service = new CountingService(n -> explained("model"));
        ExplainService explain = new ExplainService(SAMPLES, service);
        String crlf = ApiTestSupport.sample("payroll").replace("\r\n", "\n").replace("\n", "\r\n");
        ExplainResponse response = explain.explain(crlf);
        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.origin()).isEqualTo("sample");
        assertThat(response.summary()).contains("time and a half");
        assertThat(service.calls).hasValue(0);
    }

    @Test
    void aSecondRequestIsACacheHitWithoutAServiceCall() {
        CountingService service = new CountingService(n -> explained("call " + n));
        ExplainService explain = new ExplainService(SAMPLES, service);
        ExplainResponse first = explain.explain(program("CACHED"));
        ExplainResponse second = explain.explain(program("CACHED"));
        assertThat(first.origin()).isEqualTo("model");
        assertThat(second.origin()).isEqualTo("cache");
        assertThat(second.summary()).isEqualTo("call 1");
        assertThat(service.calls).hasValue(1);
    }

    @Test
    void unavailableAndDailyLimitAreNotCached() {
        CountingService service = new CountingService(n -> n == 1 ? new ExplanationResult.Unavailable()
                : n == 2 ? new ExplanationResult.DailyLimitReached() : explained("third"));
        ExplainService explain = new ExplainService(SAMPLES, service);
        ExplainResponse one = explain.explain(program("RETRY"));
        assertThat(one.status()).isEqualTo("UNAVAILABLE");
        assertThat(one.message()).isEqualTo("Explanation unavailable");
        assertThat(one.origin()).isEqualTo("none");
        ExplainResponse two = explain.explain(program("RETRY"));
        assertThat(two.status()).isEqualTo("DAILY_LIMIT");
        assertThat(two.message()).isEqualTo("Explanation unavailable (daily limit reached)");
        ExplainResponse three = explain.explain(program("RETRY"));
        assertThat(three.origin()).isEqualTo("model");
        assertThat(three.summary()).isEqualTo("third");
        assertThat(service.calls).hasValue(3);
    }

    @Test
    void anUntranslatableSourceThrowsWithoutAServiceCall() {
        CountingService service = new CountingService(n -> explained("x"));
        ExplainService explain = new ExplainService(SAMPLES, service);
        assertThatThrownBy(() -> explain.explain(ApiTestSupport.spliced("payroll", "GO TO MAIN-PARA")))
                .isInstanceOf(SeanceException.class);
        assertThat(service.calls).hasValue(0);
    }

    @Test
    void aThrowingServiceIsUnavailable() {
        ExplainService explain = new ExplainService(SAMPLES, request -> {
            throw new IllegalStateException("boom");
        });
        assertThat(explain.explain(program("THROWS")).status()).isEqualTo("UNAVAILABLE");
    }

    /** Two identical requests at once share one call (single-flight). */
    private static List<ExplainResponse> twoAtOnce(ExplainService explain, String source, CountDownLatch started,
                                                   CountDownLatch release) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<ExplainResponse>> futures = new ArrayList<>();
            futures.add(pool.submit(() -> explain.explain(source)));
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            futures.add(pool.submit(() -> explain.explain(source)));
            Thread.sleep(300); // let the second request reach the in-flight map
            release.countDown();
            List<ExplainResponse> out = new ArrayList<>();
            for (Future<ExplainResponse> f : futures) {
                out.add(f.get(10, TimeUnit.SECONDS));
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentIdenticalRequestsShareOneCallAndAnExplainedResultIsThenCached() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        ExplainService explain = new ExplainService(SAMPLES, request -> {
            calls.incrementAndGet();
            started.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return explained("shared");
        });
        List<ExplainResponse> both = twoAtOnce(explain, program("SHARED"), started, release);
        assertThat(calls).hasValue(1);
        assertThat(both).allSatisfy(r -> {
            assertThat(r.summary()).isEqualTo("shared");
            assertThat(r.origin()).isEqualTo("model");
        });
        ExplainResponse later = explain.explain(program("SHARED"));
        assertThat(later.origin()).isEqualTo("cache");
        assertThat(calls).hasValue(1);
    }

    @Test
    void afterASharedUnavailableResultANewRequestStartsANewCall() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        ExplainService explain = new ExplainService(SAMPLES, request -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                started.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new ExplanationResult.Unavailable();
            }
            return explained("second call");
        });
        List<ExplainResponse> both = twoAtOnce(explain, program("FLAKY"), started, release);
        assertThat(calls).hasValue(1);
        assertThat(both).allSatisfy(r -> assertThat(r.status()).isEqualTo("UNAVAILABLE"));
        ExplainResponse later = explain.explain(program("FLAKY"));
        assertThat(calls).hasValue(2);
        assertThat(later.origin()).isEqualTo("model");
        assertThat(later.summary()).isEqualTo("second call");
    }
}
