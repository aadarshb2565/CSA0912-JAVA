package com.flowcity.ui;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;

/** Desktop entry point for the FlowCity editor (LWJGL3 backend). */
public class DesktopLauncher {
    public static void main(String[] arg) {
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("FlowCity");
        config.setWindowedMode(1600, 900);
        config.setResizable(true);
        config.setForegroundFPS(60);
        config.setIdleFPS(60);
        config.useVsync(true);
        // 4x MSAA: smooth road casings, circles and car dots at every zoom level.
        config.setBackBufferConfig(8, 8, 8, 8, 16, 0, 4);
        new Lwjgl3Application(new FlowCityApp(), config);
    }
}
