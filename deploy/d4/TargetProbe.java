import java.sql.DriverManager;
import java.util.Properties;
import pbl6.ctsv.foundation.sync.SyncLockProtocol;

public final class TargetProbe {
    public static void main(String[] args) throws Exception {
        var login = new Properties();
        login.setProperty("user", "ctsv_runtime");
        login.setProperty("password", System.getenv("D2_PASSWORD"));
        login.setProperty("trustStorePassword", System.getenv("D2_TRUST_PASSWORD"));
        var url = "jdbc:sqlserver://sqlserver:1433;databaseName=ctsv_demo;encrypt=true;trustServerCertificate=false;"
                + "trustStore=/sql.p12;trustStoreType=PKCS12;connectRetryCount=0;loginTimeout=5";
        try (var c = DriverManager.getConnection(url, login)) {
            SyncLockProtocol.verifyDedicatedTarget(c,"ctsv_demo","default@sqlserver");
            for (var test : new String[][] {{"sis_demo","default@sqlserver"},{"ctsv_demo","default@other"},
                    {"ctsv_demo","named"},{"ctsv_demo",""}}) {
                try {
                    SyncLockProtocol.verifyDedicatedTarget(c,test[0],test[1]);
                    throw new AssertionError("Invalid target accepted");
                } catch (IllegalStateException expected) {
                    if (!expected.getMessage().equals("Unexpected sync database target")) throw expected;
                }
            }
            System.out.println("SQL identity accepted. Four incorrect targets rejected.");
        }
    }
}
