package de.lightrixx.easyspawners.util;

import java.util.ArrayList;
import java.util.List;

public final class StartBanner {
    private static final String ROT = "\u001B[31m",
            WEISS = "\u001B[97m",
            GRAU = "\u001B[90m",
            RESET = "\u001B[0m";
    private static final String[] LOGO = {
        " _____ ____  ", "| ____/ ___| ", "|  _| \\___ \\ ", "| |___ ___) |", "|_____|____/ "
    };

    private StartBanner() {}

    public static List<String> zeilen(String version, String plattform) {
        String text = PluginVersion.tryParse(version).map(PluginVersion::voll).orElse("unbekannt");
        var zeilen = new ArrayList<String>();
        for (int i = 0; i < LOGO.length; i++) {
            String info =
                    i == 2
                            ? ROT + "EasySpawners " + text + GRAU + " by lightrixx"
                            : i == 3 ? WEISS + "Running on " + plattform : "";
            zeilen.add(ROT + String.format("%-18s", LOGO[i]) + RESET + info + RESET);
        }
        zeilen.add("");
        return List.copyOf(zeilen);
    }
}
