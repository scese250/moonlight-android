package com.limelight.profiles;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AppWatcherClientTest {

    @Test
    public void parseActiveApp_normalizesExeAndHandlesInvalidJson() {
        AppWatcherClient.AppInfo info = AppWatcherClient.parseActiveApp(
                "{\"exe\":\"EldenRing.EXE\",\"title\":\"ELDEN RING\"}"
        );
        assertNotNull(info);
        assertEquals("eldenring.exe", info.exe);
        assertEquals("ELDEN RING", info.title);

        assertNull(AppWatcherClient.parseActiveApp("{\"exe\":\"\",\"title\":\"\"}"));
        assertNull(AppWatcherClient.parseActiveApp("not-json"));
        assertNull(AppWatcherClient.parseActiveApp(null));
    }

    @Test
    public void parseRunningApps_extractsVisibleEntries() {
        String json = "{\"apps\":[{\"exe\":\"RetroArch.exe\",\"title\":\"Super Mario\"},{\"exe\":\"notepad.exe\",\"title\":\"Notes\"}]}";
        List<AppWatcherClient.AppInfo> apps = AppWatcherClient.parseRunningApps(json);
        assertEquals(2, apps.size());
        assertEquals("retroarch.exe", apps.get(0).exe);
        assertEquals("Super Mario", apps.get(0).title);
        assertEquals("notepad.exe", apps.get(1).exe);
    }

    @Test
    public void resolveRule_prefersTitleFilterOverGenericExeMatch() {
        AppWatcherRule generic = new AppWatcherRule();
        generic.exeName = "retroarch.exe";
        generic.titleFilter = "";

        AppWatcherRule specific = new AppWatcherRule();
        specific.exeName = "retroarch.exe";
        specific.titleFilter = "mario";

        List<AppWatcherRule> rules = Arrays.asList(generic, specific);

        AppWatcherRule matchedSpecific = AppWatcherClient.resolveRule(rules, "RetroArch.exe", "Super Mario World");
        assertEquals(specific.id, matchedSpecific.id);

        AppWatcherRule matchedGeneric = AppWatcherClient.resolveRule(rules, "retroarch.exe", "Zelda");
        assertEquals(generic.id, matchedGeneric.id);

        assertNull(AppWatcherClient.resolveRule(rules, "explorer.exe", "Desktop"));
    }

    @Test
    public void serializeAndParseRules_roundTripsFields() {
        AppWatcherRule rule = new AppWatcherRule();
        rule.exeName = "doom.exe";
        rule.titleFilter = "eternal";
        rule.showKeyBoardController = true;
        rule.showVirtualController = false;
        rule.mouseMode = 3;
        rule.mouseStickSensitivity = 28.5f;
        rule.mouseStickInvertY = true;
        rule.comboItems = "alt_enter,esc";
        rule.comboPosition = "top";
        rule.comboVisible = false;

        String json = AppWatcherClient.serializeRules(Arrays.asList(rule));
        List<AppWatcherRule> restored = AppWatcherClient.parseRules(json);

        assertEquals(1, restored.size());
        AppWatcherRule r = restored.get(0);
        assertEquals("doom.exe", r.exeName);
        assertEquals("eternal", r.titleFilter);
        assertEquals(3, r.mouseMode);
        assertEquals(28.5f, r.mouseStickSensitivity, 0.01f);
        assertEquals(true, r.mouseStickInvertY);
        assertEquals("alt_enter,esc", r.comboItems);
        assertEquals("top", r.comboPosition);
        assertEquals(false, r.comboVisible);
    }

    @Test
    public void matchesRule_respectsExeAndTitleFilter() {
        AppWatcherRule generic = new AppWatcherRule();
        generic.exeName = "game.exe";
        generic.titleFilter = "";

        AppWatcherRule specific = new AppWatcherRule();
        specific.exeName = "game.exe";
        specific.titleFilter = "battle";

        assertTrue(AppWatcherClient.matchesRule(generic, "GAME.EXE", "Menu"));
        assertFalse(AppWatcherClient.matchesRule(generic, "other.exe", "Menu"));
        assertTrue(AppWatcherClient.matchesRule(specific, "game.exe", "Battle Arena"));
        assertFalse(AppWatcherClient.matchesRule(specific, "game.exe", "Main Menu"));
        assertFalse(AppWatcherClient.matchesRule(specific, "", "Battle Arena"));
    }
}
