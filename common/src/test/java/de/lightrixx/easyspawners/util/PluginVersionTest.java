package de.lightrixx.easyspawners.util;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class PluginVersionTest {
    @Test
    void keepsRequestedAlphaVersionWithoutAddingBuildMetadata() {
        var version = PluginVersion.parse("v0.1.0-alpha");
        assertEquals("v0.1.0-alpha", version.voll());
        assertEquals("", version.build());
        assertTrue(version.vorabversion());
    }

    @Test
    void ordersChannelsNumbersAndDates() {
        var ordered =
                List.of(
                        "v0.1.0-alpha",
                        "v0.1.0-alpha.2",
                        "v0.1.0-beta",
                        "v0.1.0-preview",
                        "v0.1.0-rc",
                        "v0.1.0",
                        "v0.1.1-alpha");
        for (int i = 1; i < ordered.size(); i++) {
            assertTrue(
                    PluginVersion.parse(ordered.get(i))
                                    .compareTo(PluginVersion.parse(ordered.get(i - 1)))
                            > 0);
        }
        assertTrue(
                PluginVersion.parse("v0.1.0-alpha+011226-0100")
                                .compareTo(PluginVersion.parse("v0.1.0-alpha+301126-2300"))
                        > 0);
        assertTrue(
                PluginVersion.parse("v0.1.0-alpha")
                                .compareTo(PluginVersion.parse("v0.1.0-alpha+011226-0100"))
                        > 0);
    }

    @Test
    void rejectsInvalidVersionsAndImpossibleBuildDates() {
        for (String value :
                List.of(
                        "",
                        "next",
                        "v1.-1.0",
                        "v1.0.0-nightly",
                        "v1.0.0+311126-1200",
                        "v1.0.0+281126-2500")) {
            assertTrue(PluginVersion.tryParse(value).isEmpty(), value);
        }
        assertTrue(PluginVersion.tryParse(null).isEmpty());
        assertEquals("v1.2.0-rc", PluginVersion.parse("V1.2-RC").voll());
    }

    @Test
    void bannerContainsVersionAndPaperPlatform() {
        String banner = String.join("\n", StartBanner.zeilen("v0.1.0-alpha", "Paper"));
        assertTrue(banner.contains("EasySpawners"));
        assertTrue(banner.contains("v0.1.0-alpha"));
        assertTrue(banner.contains("Paper"));
    }
}
