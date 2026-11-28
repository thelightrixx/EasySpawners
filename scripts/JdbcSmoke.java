/** Lädt nur den gepackten JDBC-Treiber; baut keine Datenbankverbindung auf. */
public final class JdbcSmoke {
    public static void main(String[] args) throws Exception {
        var driver =
                (java.sql.Driver)
                        Class.forName("de.lightrixx.easyspawners.lib.mysql.cj.jdbc.Driver")
                                .getDeclaredConstructor()
                                .newInstance();
        if (!driver.acceptsURL("jdbc:mysql://127.0.0.1/easyspawners")
                || driver.getMajorVersion() < 9) {
            throw new IllegalStateException(
                    "Der isolierte MySQL-Treiber ist nicht funktionsfähig.");
        }
    }
}
