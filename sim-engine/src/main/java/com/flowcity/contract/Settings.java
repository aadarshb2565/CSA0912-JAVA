package com.flowcity.contract;

import java.util.Objects;

/**
 * Immutable simulation settings, the input surface exposed to the UI.
 *
 * <p>Changes are applied by submitting a {@link Command} to the engine; this
 * record itself is immutable.
 *
 * <p>Kept invariant: non-null {@code runMode} and {@code signalMode}. Slider
 * ranges (demand 400-8000, theta 0.3-14) and {@code timeScale} are UI/core-stm
 * policy, not DTO invariants; analysis sweeps and tests use other values, so no
 * range checks are asserted here.
 */
public record Settings(RunMode runMode, SignalMode signalMode, boolean paused,
                       double timeScale, double demandVph, double theta) {
    public Settings {
        runMode = Objects.requireNonNull(runMode, "runMode");
        signalMode = Objects.requireNonNull(signalMode, "signalMode");
    }
}
