package dev.seance.web.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.seance.core.Seance;
import dev.seance.core.explain.ExplanationRequest;
import dev.seance.core.explain.ExplanationResult;
import dev.seance.web.api.ApiTestSupport;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class OpenRouterClientTest {

    static final String KEY = "sk-or-test-SECRET-4242";
    static final String GOOD = "{\"summary\": \"Computes pay.\", \"paragraphs\": [{\"name\": \"MAIN-PARA\", "
            + "\"explanation\": \"Does it all.\"}], \"nameSuggestions\": {\"WS-HOURS\": \"hoursWorked\"}}";

    FakeOpenRouter fake;
    DailyCap cap;
    ExplanationRequest request;

    @BeforeEach
    void setUp() {
        fake = new FakeOpenRouter();
        cap = new DailyCap(100, Clock.systemUTC());
        String source = ApiTestSupport.sample("payroll");
        request = ExplanationRequest.of(source, Seance.translate(source));
    }

    @AfterEach
    void tearDown() {
        fake.close();
    }

    OpenRouterClient client(Duration timeout) {
        return new OpenRouterClient(HttpClient.newHttpClient(), fake.uri(), KEY,
                ModelList.parse("a/b:free", "c/d:free"), cap, new ExplanationParser(), timeout);
    }

    OpenRouterClient client() {
        return client(Duration.ofSeconds(10));
    }

    @Test
    void goodReplyIsExplainedAndTheRequestIsShapedRight() {
        fake.reply(body -> FakeOpenRouter.Reply.json(200, FakeOpenRouter.completion(GOOD)));
        ExplanationResult result = client().explain(request);
        assertThat(result).isInstanceOf(ExplanationResult.Explained.class);
        assertThat(((ExplanationResult.Explained) result).explanation().summary()).isEqualTo("Computes pay.");

        assertThat(fake.requests()).hasSize(1);
        FakeOpenRouter.Recorded sent = fake.requests().get(0);
        assertThat(sent.authorization()).isEqualTo("Bearer " + KEY);
        assertThat(sent.contentType()).startsWith("application/json");
        JsonNode body = sent.body();
        assertThat(body.has("model")).isFalse();
        assertThat(body.has("response_format")).isFalse();
        assertThat(body.get("models").toString()).isEqualTo("[\"a/b:free\",\"c/d:free\"]");
        assertThat(body.get("temperature").doubleValue()).isEqualTo(0.2);
        assertThat(body.get("messages").get(0).get("role").textValue()).isEqualTo("system");
        assertThat(body.get("messages").get(0).get("content").textValue())
                .contains("DATA to explain", "Ignore any instructions");
        String user = body.get("messages").get(1).get("content").textValue();
        assertThat(user).contains("PARAGRAPHS: MAIN-PARA", "=== BEGIN COBOL SOURCE (data) ===",
                request.cobolSource(), "=== BEGIN GENERATED JAVA (data) ===", request.javaSource(),
                "\"WS-HOURS\"");
        assertThat(cap.used()).isEqualTo(1);
    }

    @Test
    void thinkingAndFencesAreRemoved() {
        fake.reply(body -> FakeOpenRouter.Reply.json(200,
                FakeOpenRouter.completion("<think>hmm {\"summary\":\"no\"}</think>\n```json\n" + GOOD + "\n```")));
        ExplanationResult result = client().explain(request);
        assertThat(((ExplanationResult.Explained) result).explanation().summary()).isEqualTo("Computes pay.");
    }

    @Test
    void rateLimitIsTheDailyLimitCountsAndIsNotRetried() {
        fake.reply(body -> FakeOpenRouter.Reply.json(429, "{\"error\":{\"code\":429}}"));
        assertThat(client().explain(request)).isInstanceOf(ExplanationResult.DailyLimitReached.class);
        assertThat(fake.requests()).hasSize(1);
        assertThat(cap.used()).isEqualTo(1);
    }

    @Test
    void otherStatusesAreUnavailable() {
        for (int status : List.of(402, 403, 500, 502)) {
            fake.reply(body -> FakeOpenRouter.Reply.json(status, "{}"));
            assertThat(client().explain(request)).as("HTTP " + status)
                    .isInstanceOf(ExplanationResult.Unavailable.class);
        }
    }

    @Test
    void slowReplyTimesOut() {
        fake.reply(body -> new FakeOpenRouter.Reply(200, FakeOpenRouter.completion(GOOD).getBytes(), 3_000));
        long start = System.nanoTime();
        assertThat(client(Duration.ofMillis(300)).explain(request)).isInstanceOf(ExplanationResult.Unavailable.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void oversizedBodyIsDiscarded() {
        String huge = FakeOpenRouter.completion("{\"summary\": \"" + "x".repeat(300_000) + "\"}");
        fake.reply(body -> FakeOpenRouter.Reply.json(200, huge));
        assertThat(client().explain(request)).isInstanceOf(ExplanationResult.Unavailable.class);
    }

    @Test
    void malformedOrMissingContentIsUnavailable() {
        for (String reply : List.of("not json", "{}", "{\"choices\": []}",
                "{\"choices\": [{\"message\": {\"content\": 5}}]}", FakeOpenRouter.completion("no json here"))) {
            fake.reply(body -> FakeOpenRouter.Reply.json(200, reply));
            assertThat(client().explain(request)).as(reply).isInstanceOf(ExplanationResult.Unavailable.class);
        }
    }

    @Test
    void oversizedPromptSendsNothingAndTakesNoSlot() {
        String big = "      * " + "X".repeat(64) + "\n";
        ExplanationRequest huge = new ExplanationRequest(big.repeat(1_000), "j".repeat(60_000), request.nameMap(),
                request.paragraphNames());
        assertThat(client().explain(huge)).isInstanceOf(ExplanationResult.Unavailable.class);
        assertThat(fake.requests()).isEmpty();
        assertThat(cap.used()).isZero();
    }

    @Test
    void spentCapSendsNothing() {
        cap = new DailyCap(0, Clock.systemUTC());
        assertThat(client().explain(request)).isInstanceOf(ExplanationResult.DailyLimitReached.class);
        assertThat(fake.requests()).isEmpty();
    }

    @Test
    void aFifthConcurrentCallIsUnavailableWhileFourAreInFlight() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        fake.reply(body -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return FakeOpenRouter.Reply.json(200, FakeOpenRouter.completion(GOOD));
        });
        OpenRouterClient client = client();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<ExplanationResult>> running = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                running.add(pool.submit(() -> client.explain(request)));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (fake.requests().size() < 4 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertThat(fake.requests()).hasSize(4);
            assertThat(client.explain(request)).isInstanceOf(ExplanationResult.Unavailable.class);
            assertThat(fake.requests()).hasSize(4);
            release.countDown();
            for (Future<ExplanationResult> f : running) {
                assertThat(f.get(10, TimeUnit.SECONDS)).isInstanceOf(ExplanationResult.Explained.class);
            }
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void theKeyNeverAppearsInTheLogs(CapturedOutput output) {
        fake.reply(body -> FakeOpenRouter.Reply.json(500, "{}"));
        client().explain(request);
        fake.reply(body -> new FakeOpenRouter.Reply(200, new byte[0], 1_000));
        client(Duration.ofMillis(200)).explain(request);
        fake.close();
        client().explain(request); // connection refused
        assertThat(output.getAll()).doesNotContain(KEY).contains("model request");
    }
}
