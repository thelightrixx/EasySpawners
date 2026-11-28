package de.lightrixx.easyspawners.core;

import de.lightrixx.easyspawners.storage.DateiSicherung;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bereitet den gesamten Satz vor; Schreiben erfolgt erst nach fachlicher Prüfung. */
public final class KonfigurationsDateien {
    public record Aenderung(Path datei, String vorher, String nachher) {}

    public record Satz(
            Map<String, String> inhalte, List<Aenderung> aenderungen, Map<Path, String> legacy) {
        public Satz {
            inhalte = Map.copyOf(inhalte);
            aenderungen = List.copyOf(aenderungen);
            legacy = Map.copyOf(legacy);
        }

        public void speichern() throws IOException {
            // Alle Quellen vor dem ersten Schreibvorgang erneut prüfen.
            for (Aenderung aenderung : aenderungen) {
                if (aenderung.vorher() == null
                        ? Files.exists(aenderung.datei())
                        : !Files.readString(aenderung.datei(), StandardCharsets.UTF_8)
                                .equals(aenderung.vorher())) {
                    throw new IOException(
                            "Konfiguration wurde während des Ladens geändert: "
                                    + aenderung.datei().getFileName());
                }
            }
            for (var quelle : legacy.entrySet()) {
                if (!Files.readString(quelle.getKey(), StandardCharsets.UTF_8)
                        .equals(quelle.getValue())) {
                    throw new IOException(
                            "Legacy-Konfiguration wurde während des Ladens geändert: "
                                    + quelle.getKey().getFileName());
                }
            }
            for (Aenderung aenderung : aenderungen) {
                DateiSicherung.schreiben(
                        aenderung.datei(), aenderung.vorher(), aenderung.nachher());
            }
            for (Path datei : legacy.keySet()) {
                Path backup = datei.resolveSibling(datei.getFileName() + ".vor-config-split.bak");
                if (Files.exists(backup)) {
                    backup =
                            datei.resolveSibling(
                                    datei.getFileName()
                                            + ".vor-config-split-"
                                            + System.nanoTime()
                                            + ".bak");
                }
                Files.move(datei, backup);
            }
        }
    }

    private KonfigurationsDateien() {}

    public static Satz vorbereiten(Path datenOrdner, Map<String, String> vorlagen)
            throws IOException {
        var inhalte = new LinkedHashMap<String, String>();
        var aenderungen = new ArrayList<Aenderung>();
        var legacy = new LinkedHashMap<Path, String>();
        for (var eintrag : vorlagen.entrySet()) {
            String name = eintrag.getKey();
            if (!name.matches("[a-z]+\\.yml")) {
                throw new IllegalArgumentException("Ungültiger Konfigurationsname.");
            }
            Path ziel = datenOrdner.resolve("config").resolve(name);
            String vorher = Files.exists(ziel) ? lesen(ziel) : null;
            String aktuell = vorher;
            if (aktuell == null) {
                Path alt = datenOrdner.resolve(name.equals("general.yml") ? "config.yml" : name);
                if (Files.isRegularFile(alt)) {
                    aktuell = lesen(alt);
                    legacy.put(alt, aktuell);
                    if (name.equals("general.yml")) {
                        aktuell = migriereGeneral(aktuell);
                    }
                }
            }
            String neu =
                    aktuell == null ? eintrag.getValue() : ergaenzen(eintrag.getValue(), aktuell);
            pruefen(neu);
            inhalte.put(name, neu);
            if (!neu.equals(vorher)) {
                aenderungen.add(new Aenderung(ziel, vorher, neu));
            }
        }
        return new Satz(inhalte, aenderungen, legacy);
    }

    private static String lesen(Path datei) throws IOException {
        if (Files.size(datei) > 4 * 1024 * 1024) {
            throw new IOException("Konfiguration ist zu groß: " + datei.getFileName());
        }
        return Files.readString(datei, StandardCharsets.UTF_8);
    }

    private static final class MappingPruefer extends SafeConstructor {
        private MappingPruefer(LoaderOptions optionen) {
            super(optionen);
        }

        MappingNode pruefen(Node node) {
            if (!(node instanceof MappingNode mapping) || !Tag.MAP.equals(node.getTag())) {
                throw new IllegalArgumentException(
                        "Die Konfiguration muss ein YAML-Mapping enthalten.");
            }
            constructDocument(node);
            return mapping;
        }
    }

    private record Parser(Yaml yaml, MappingPruefer pruefer) {
        MappingNode laden(String text) {
            return pruefer.pruefen(yaml.compose(new StringReader(text)));
        }

        String schreiben(Node node) {
            var text = new StringWriter();
            yaml.serialize(node, text);
            return text.toString();
        }
    }

    private static Parser parser() {
        var laden = new LoaderOptions();
        laden.setAllowDuplicateKeys(false);
        laden.setProcessComments(true);
        laden.setMaxAliasesForCollections(50);
        laden.setCodePointLimit(4 * 1024 * 1024);
        var ausgabe = new DumperOptions();
        ausgabe.setIndent(2);
        ausgabe.setProcessComments(true);
        ausgabe.setSplitLines(false);
        var pruefer = new MappingPruefer(laden);
        return new Parser(new Yaml(pruefer, new Representer(ausgabe), ausgabe, laden), pruefer);
    }

    public static void pruefen(String text) {
        parser().laden(text);
    }

    public static String ergaenzen(String vorlage, String aktuell) {
        Parser parser = parser();
        MappingNode standard = parser.laden(vorlage);
        MappingNode vorhanden = parser.laden(aktuell);
        return parser.schreiben(merge(standard, vorhanden));
    }

    private static Node merge(Node standard, Node aktuell) {
        kommentare(standard, aktuell);
        if (standard instanceof MappingNode template && aktuell instanceof MappingNode current) {
            var rest = new LinkedHashMap<Schluessel, NodeTuple>();
            for (NodeTuple eintrag : current.getValue()) {
                if (!(eintrag.getKeyNode() instanceof ScalarNode key)) {
                    throw new IllegalArgumentException(
                            "Konfigurationsschlüssel müssen Skalare sein.");
                }
                rest.put(new Schluessel(key.getTag(), key.getValue()), eintrag);
            }
            var zusammen = new ArrayList<NodeTuple>();
            for (NodeTuple eintrag : template.getValue()) {
                ScalarNode keyNode = (ScalarNode) eintrag.getKeyNode();
                Schluessel key = new Schluessel(keyNode.getTag(), keyNode.getValue());
                NodeTuple alt = rest.remove(key);
                if (alt == null) {
                    zusammen.add(eintrag);
                } else {
                    kommentare(eintrag.getKeyNode(), alt.getKeyNode());
                    zusammen.add(
                            new NodeTuple(
                                    alt.getKeyNode(),
                                    merge(eintrag.getValueNode(), alt.getValueNode())));
                }
            }
            zusammen.addAll(rest.values());
            current.setValue(zusammen);
            current.setFlowStyle(template.getFlowStyle());
        }
        return aktuell;
    }

    private record Schluessel(Tag tag, String wert) {}

    private static void kommentare(Node standard, Node aktuell) {
        if (standard.getBlockComments() != null)
            aktuell.setBlockComments(standard.getBlockComments());
        if (standard.getInLineComments() != null)
            aktuell.setInLineComments(standard.getInLineComments());
        if (standard.getEndComments() != null) aktuell.setEndComments(standard.getEndComments());
    }

    private static String migriereGeneral(String text) {
        Parser parser = parser();
        MappingNode root = parser.laden(text);
        NodeTuple mysql =
                root.getValue().stream()
                        .filter(t -> ((ScalarNode) t.getKeyNode()).getValue().equals("mysql"))
                        .findFirst()
                        .orElse(null);
        boolean hatSpeicher =
                root.getValue().stream()
                        .anyMatch(t -> ((ScalarNode) t.getKeyNode()).getValue().equals("speicher"));
        if (mysql != null && !hatSpeicher && mysql.getValueNode() instanceof MappingNode db) {
            var namen =
                    Map.of(
                            "database",
                            "datenbank",
                            "username",
                            "benutzer",
                            "password",
                            "passwort",
                            "pool-size",
                            "pool-max");
            var dbEintraege = new ArrayList<NodeTuple>();
            for (NodeTuple eintrag : db.getValue()) {
                ScalarNode key = (ScalarNode) eintrag.getKeyNode();
                String name = namen.getOrDefault(key.getValue(), key.getValue());
                ScalarNode neu = new ScalarNode(Tag.STR, name, null, null, key.getScalarStyle());
                kommentare(key, neu);
                dbEintraege.add(new NodeTuple(neu, eintrag.getValueNode()));
            }
            db.setValue(dbEintraege);
            MappingNode speicher = parser.laden("typ: mysql\n");
            speicher.getValue()
                    .add(
                            new NodeTuple(
                                    new ScalarNode(
                                            Tag.STR,
                                            "mysql",
                                            null,
                                            null,
                                            DumperOptions.ScalarStyle.PLAIN),
                                    db));
            root.getValue().remove(mysql);
            root.getValue()
                    .add(
                            new NodeTuple(
                                    new ScalarNode(
                                            Tag.STR,
                                            "speicher",
                                            null,
                                            null,
                                            DumperOptions.ScalarStyle.PLAIN),
                                    speicher));
        }
        return parser.schreiben(root);
    }
}
