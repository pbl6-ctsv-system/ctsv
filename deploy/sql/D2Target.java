import com.microsoft.sqlserver.jdbc.SQLServerDataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/** Only for the isolated SQL Linux demo network. No fallback to host settings. */
final class D2Target {
    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name);
        return value;
    }

    static DataSource dataSource(String db) {
        return dataSource(db, false);
    }

    static DataSource dataSource(String db, boolean wrongName) {
        String prefix = switch (db) {
            case "ctsv_demo" -> "ctsv";
            case "sis_demo" -> "sis";
            default -> throw new IllegalArgumentException("database");
        };
        String user = required("D2_USER");
        if (!user.equals(prefix + "_migrate") && !user.equals(prefix + "_runtime")) {
            throw new IllegalArgumentException("login");
        }
        String url = required("D2_URL");
        String start = "jdbc:sqlserver://sqlserver:1433;databaseName=" + db
            + ";encrypt=true;trustServerCertificate=false;trustStore=";
        String end = ";trustStoreType=PKCS12";
        if (url.endsWith(";")) url = url.substring(0, url.length() - 1);
        if (!url.startsWith(start) || !url.endsWith(end)) throw new IllegalArgumentException("URL");
        String trust = url.substring(start.length(), url.length() - end.length());
        if (!Path.of(trust).isAbsolute() || trust.contains(";")) throw new IllegalArgumentException("truststore");

        var sql = new SQLServerDataSource();
        sql.setURL(url);
        if (wrongName) sql.setHostNameInCertificate("invalid.d2.invalid");
        sql.setUser(user);
        sql.setPassword(required("D2_PASSWORD"));
        sql.setTrustStorePassword(required("D2_TRUST_PASSWORD"));
        sql.setLoginTimeout(10);
        sql.setSocketTimeout(120_000);
        return new DelegatingDataSource(sql) {
            @Override public Connection getConnection() throws SQLException {
                var connection = super.getConnection();
                try (var statement = connection.createStatement();
                     var result = statement.executeQuery("""
                        SELECT DB_NAME(), ORIGINAL_LOGIN(), CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')),
                               CONVERT(int,SERVERPROPERTY('ProductMajorVersion')),
                               CONVERT(nvarchar(128),SERVERPROPERTY('Edition')), @@VERSION
                        WHERE EXISTS (SELECT 1 FROM sys.extended_properties
                            WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
                        """)) {
                    if (!result.next() || !db.equals(result.getString(1)) || !user.equals(result.getString(2))
                            || !"sqlserver".equalsIgnoreCase(result.getString(3)) || result.getInt(4) != 16
                            || !result.getString(5).startsWith("Developer") || !result.getString(6).contains("Linux")) {
                        throw new SQLException("Unexpected demo target");
                    }
                    return connection;
                } catch (SQLException | RuntimeException ex) {
                    connection.close();
                    throw ex;
                }
            }

            @Override public Connection getConnection(String username, String password) throws SQLException {
                throw new SQLException("Alternate login disabled");
            }
        };
    }
}
