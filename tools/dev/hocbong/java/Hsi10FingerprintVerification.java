import java.sql.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;

/** SQL Server expressions only. Adversarial tests of the real report fingerprint; no table/row writes. */
public final class Hsi10FingerprintVerification {
    static Connection connection;static final List<String> passed=new ArrayList<>();
    public static void main(String[] args){try{
        Hsi10RolloutCheck.require(args.length==1,"Verified port required");
        try(var c=Hsi10RolloutCheck.guardedSource("Test",args[0]).getConnection()){
            connection=c;
            try(var s=c.createStatement();var r=s.executeQuery("SELECT BINARY_CHECKSUM(CAST(REPLICATE(CAST(N'X' AS nvarchar(max)),300)+N'A' AS nvarchar(max))),BINARY_CHECKSUM(CAST(REPLICATE(CAST(N'X' AS nvarchar(max)),300)+N'B' AS nvarchar(max)))")){
                r.next();Hsi10RolloutCheck.require(r.getInt(1)==r.getInt(2),"Expected SQL Server checksum tail limitation reproduction");
            }
            different("tail-after-255-nvarchar",body("REPLICATE(CAST(N'X' AS nvarchar(max)),300)+N'A'"),body("REPLICATE(CAST(N'X' AS nvarchar(max)),300)+N'B'"));
            different("null-vs-literal-null",body("NULL"),body("N'NULL'"));
            different("null-vs-zero-tuition","SELECT CAST(NULL AS decimal(28,10)) AS amount","SELECT CAST(0 AS decimal(28,10)) AS amount");
            different("exact-money-last-digit","SELECT CAST(10000000.1234567890 AS decimal(28,10)) AS amount","SELECT CAST(10000000.1234567891 AS decimal(28,10)) AS amount");
            different("unicode-and-trailing-space",body("N'Sinh viên'"),body("N'Sinh viên '"));
            different("typed-text-vs-int","SELECT CAST(1 AS int) AS v","SELECT CAST(N'1' AS nvarchar(max)) AS v");
            different("column-boundaries","SELECT CAST(N'ab' AS nvarchar(max)) AS a,CAST(N'c' AS nvarchar(max)) AS b","SELECT CAST(N'a' AS nvarchar(max)) AS a,CAST(N'bc' AS nvarchar(max)) AS b");
            different("binary-full-value","SELECT CAST(0x0001 AS varbinary(max)) AS v","SELECT CAST(0x0002 AS varbinary(max)) AS v");
            equal("sorted-primary-key-order","SELECT * FROM (VALUES(CAST(2 AS bigint),N'B'),(1,N'A')) v(id,name) ORDER BY id","SELECT * FROM (VALUES(CAST(1 AS bigint),N'A'),(2,N'B')) v(id,name) ORDER BY id",Set.of());
            equal("expected-auth-token-activity","SELECT CAST(1 AS bigint) AS id,CAST(N'account' AS nvarchar(32)) AS name,CAST(1 AS bigint) AS PhienBanToken","SELECT CAST(1 AS bigint) AS id,CAST(N'account' AS nvarchar(32)) AS name,CAST(2 AS bigint) AS PhienBanToken",Set.of("PhienBanToken"));
            different("account-status-is-protected","SELECT CAST(1 AS bit) AS TrangThai","SELECT CAST(0 AS bit) AS TrangThai");
            try{Hsi10RolloutCheck.guardedSource("OtherDatabase",args[0]);throw new IllegalStateException("Unknown target accepted");}catch(IllegalStateException expected){Hsi10RolloutCheck.require(expected.getMessage().equals("Fixed target and port required"),"Unexpected guard failure");passed.add("unknown-target-rejected-before-connection");}
        }
        System.out.println("HSI10_FINGERPRINT_JSON:"+new ObjectMapper().writeValueAsString(Map.of("task","HSI-10","database","ctsv_hocbong_test","passed",passed,"writes",0)));
    }catch(Exception e){System.err.println("HSI10 fingerprint verification failed ["+e.getClass().getSimpleName()+"]: "+e.getMessage());System.exit(1);}}
    static String body(String value){return "SELECT CAST("+value+" AS nvarchar(max)) AS body";}
    static void different(String name,String first,String second)throws Exception{var a=Hsi10RolloutCheck.queryFingerprint(connection,first,Set.of());var b=Hsi10RolloutCheck.queryFingerprint(connection,second,Set.of());Hsi10RolloutCheck.require(!a.get("sha256").equals(b.get("sha256")),name+" changed value was missed");passed.add(name);}
    static void equal(String name,String first,String second,Set<String> skipped)throws Exception{var a=Hsi10RolloutCheck.queryFingerprint(connection,first,skipped);var b=Hsi10RolloutCheck.queryFingerprint(connection,second,skipped);Hsi10RolloutCheck.require(a.equals(b),name+" changed despite equivalent values");passed.add(name);}
}
