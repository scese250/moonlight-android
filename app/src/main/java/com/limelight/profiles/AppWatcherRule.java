package com.limelight.profiles;

import java.util.UUID;

/**
 * Per-application control profile triggered automatically when a matching Windows .exe
 * is detected in the foreground by artemis_watcher.exe.
 */
public class AppWatcherRule {
    public String id;
    public String exeName;
    public String titleFilter;
    public boolean showVirtualController;
    public boolean showKeyBoardController;
    public int mouseMode; // -1 = unchanged, 0..4 = Artemis mouse mode index
    public boolean showEdgeQuickMenu;
    public String comboItems;
    public String comboPosition;
    public boolean comboVisible;
    public float mouseStickSensitivity;
    public boolean mouseStickInvertY;

    public AppWatcherRule() {
        this.id = UUID.randomUUID().toString();
        this.exeName = "";
        this.titleFilter = "";
        this.showVirtualController = false;
        this.showKeyBoardController = true;
        this.mouseMode = -1;
        this.showEdgeQuickMenu = true;
        this.comboItems = "";
        this.comboPosition = "";
        this.comboVisible = true;
        this.mouseStickSensitivity = 18f;
        this.mouseStickInvertY = false;
    }

    public String getLayoutPrefName() {
        return "osc_kb_" + id;
    }

    public String getDisplayName() {
        if (titleFilter != null && !titleFilter.trim().isEmpty()) {
            return exeName + " [" + titleFilter.trim() + "]";
        }
        return exeName;
    }
}
