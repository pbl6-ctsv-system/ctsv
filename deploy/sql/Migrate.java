import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.CoreErrorCode;

/** Run in a dedicated process, using the matching repository's Maven classpath. */
public final class Migrate {
    public static void main(String[] args) {
        // Library output may contain JDBC URLs, credentials or failed SQL.
        PrintStream report = System.out;
        try (var silent = new PrintStream(OutputStream.nullOutputStream())) {
            System.setOut(silent);
            System.setErr(silent);
            if (args.length != 3) throw new IllegalArgumentException("arguments");
            report.println(run(args[0], Path.of(args[1]), args[2]));
        } catch (Exception ex) {
            report.print("D2 FAILED " + ex.getClass().getSimpleName());
            for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                for (var frame : cause.getStackTrace()) {
                    if (frame.getClassName().contains(".sqlserver.") && frame.getClassName().startsWith("org.flywaydb")) {
                        report.print(" " + frame.getMethodName() + ":" + frame.getLineNumber());
                    }
                }
                if (cause instanceof SQLException sql) {
                    report.print(" SQL=" + sql.getErrorCode());
                    if (sql instanceof com.microsoft.sqlserver.jdbc.SQLServerException driver && driver.getSQLServerError() != null)
                        report.print(" line=" + driver.getSQLServerError().getLineNumber());
                    break;
                }
            }
            report.println();
            System.exit(1);
        }
    }

    private static String run(String db, Path dir, String action) throws Exception {
        if (!List.of("ctsv_demo", "sis_demo").contains(db)
                || !List.of("manifest", "migrate", "validate", "negative").contains(action) || !dir.isAbsolute()) {
            throw new IllegalArgumentException("action or path");
        }
        boolean sis = db.equals("sis_demo");
        int expected = sis ? 10 : 145;
        var scripts = checkScripts(dir, expected, sis);
        if ("manifest".equals(action)) return db + " manifest versions=" + expected;
        DataSource source = D2Target.dataSource(db);
        if ("migrate".equals(action) && !System.getenv("D2_USER").endsWith("_migrate")) {
            throw new IllegalArgumentException("migration login required");
        }
        var flyway = configure(source, dir);
        int executed = "migrate".equals(action) ? flyway.migrate().migrationsExecuted : 0;
        flyway.validate();
        int applied = flyway.info().applied().length;
        if (applied != expected) throw new IllegalStateException("incomplete history");
        if ("negative".equals(action)) rejectWrongChecksum(source, scripts);
        return db + " " + action + " executed=" + executed + " validated=" + applied
                + ("negative".equals(action) ? " rejected=CHECKSUM_MISMATCH" : "");
    }

    private static Flyway configure(DataSource source, Path dir) {
        return Flyway.configure().dataSource(source).defaultSchema("dbo")
                .locations("filesystem:" + dir).failOnMissingLocations(true)
                .cleanDisabled(true).baselineOnMigrate(false).validateOnMigrate(true)
                .ignoreMigrationPatterns(new String[0]).outOfOrder(false).load();
    }

    // Fail before the first write if the other repository's scripts were mounted.
    private static List<Path> checkScripts(Path dir, int expected, boolean sis) throws Exception {
        String sidecar = "V2__slice_a_database_options.sql.conf";
        String last = sis ? "V10__nganh_khoa_ql_and_lophocphan.sql" : "V145__hoc_bong_signer_identity.sql";
        List<Path> files;
        try (var stream = Files.list(dir)) { files = stream.toList(); }
        var versions = new HashSet<Integer>();
        for (Path file : files) {
            if (Files.isSymbolicLink(file) || !Files.isRegularFile(file)) throw new IllegalArgumentException("file");
            String name = file.getFileName().toString();
            if (sis && name.equals(sidecar)) continue;
            if (!name.matches("V[1-9][0-9]*__.+[.]sql")) throw new IllegalArgumentException("script");
            int version = Integer.parseInt(name.substring(1, name.indexOf("__")));
            if (version > expected || !versions.add(version)) throw new IllegalArgumentException("version");
        }
        if (versions.size() != expected || !files.contains(dir.resolve(last))
                || (sis && !files.contains(dir.resolve(sidecar)))) throw new IllegalArgumentException("manifest");
        return files;
    }

    private static void rejectWrongChecksum(DataSource source, List<Path> scripts) throws Exception {
        Path temp = Files.createTempDirectory("d2-checksum-");
        try {
            for (Path file : scripts) {
                Path copy = temp.resolve(file.getFileName());
                if (file.getFileName().toString().equals("V1__baseline.sql")) {
                    Files.writeString(copy, Files.readString(file) + "\n-- D2 validation only\n");
                } else {
                    Files.copy(file, copy);
                }
            }
            var result = configure(source, temp).validateWithResult();
            if (result.validationSuccessful || result.invalidMigrations.size() != 1
                    || !"1".equals(result.invalidMigrations.getFirst().version)
                    || result.invalidMigrations.getFirst().errorDetails.errorCode != CoreErrorCode.CHECKSUM_MISMATCH) {
                throw new IllegalStateException("expected V1 checksum mismatch");
            }
        } finally {
            for (Path file : scripts) Files.deleteIfExists(temp.resolve(file.getFileName()));
            Files.delete(temp);
        }
    }
}
