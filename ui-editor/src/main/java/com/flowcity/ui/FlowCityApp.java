package com.flowcity.ui;

import com.badlogic.gdx.Game;

/** Main FlowCity application. Holds the single screen and manages lifecycle. */
public class FlowCityApp extends Game {

    private FlowCityScreen screen;

    @Override
    public void create() {
        screen = new FlowCityScreen();
        setScreen(screen);
    }

    @Override
    public void dispose() {
        if (screen != null) {
            screen.dispose();
        }
        super.dispose();
    }

    /** Returns the active screen, or null if not yet created. */
    public FlowCityScreen getFlowCityScreen() {
        return screen;
    }
}
