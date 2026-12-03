package pbl6.ctsv.shcn.phancongkhoa.http;
import javax.sql.DataSource;
import pbl6.ctsv.shcn.phancongkhoa.ShcnTk01Database;
final class ShcnApiDatabase {
    static DataSource source() throws Exception {
        var ds=ShcnTk01Database.source();ShcnTk01Database.validateReady(ds);return ds;
    }
    private ShcnApiDatabase() {}
}
