package dev.seance.core.verify;

import java.time.Duration;

/** A prepared program (compiled once) that can run many Test_Inputs. */
public interface RunSession extends AutoCloseable {

    /**
     * Runs one Test_Input within {@code timeout}.
     *
     * @throws HarnessUnavailableException when the program cannot be started at all
     */
    RunOutcome run(TestInput input, Duration timeout);

    /** Releases the session's processes. Never throws. */
    @Override
    void close();
}