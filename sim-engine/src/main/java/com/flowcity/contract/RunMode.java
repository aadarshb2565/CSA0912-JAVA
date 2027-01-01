package com.flowcity.contract;

/**
 * The three run modes of the single engine (SPEC section 3).
 *
 * <ul>
 *   <li>{@code LIVE}: parallel phases + STM, sim 30 Hz x timeScale, render 60 fps interpolated.</li>
 *   <li>{@code FAST}: same as LIVE but uncapped ticks, rendering optional.</li>
 *   <li>{@code REFERENCE}: single thread, seeded RNG, STM bypassed. Deterministic and headless-friendly.</li>
 * </ul>
 */
public enum RunMode {
    LIVE,
    FAST,
    REFERENCE
}
