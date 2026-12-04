package dev.seance.web.guard;

import net.jqwik.api.lifecycle.LifecycleContext;
import net.jqwik.api.lifecycle.SkipExecutionHook;

/** Skips a jqwik container on Windows, where the Cobc_Stand_In (a POSIX script) cannot run. */
public class SkipOnWindowsHook implements SkipExecutionHook {

    static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    @Override
    public SkipResult shouldBeSkipped(LifecycleContext context) {
        return windows()
                ? SkipResult.skip("the Cobc_Stand_In is a POSIX shell script; skipped on Windows")
                : SkipResult.doNotSkip();
    }
}
