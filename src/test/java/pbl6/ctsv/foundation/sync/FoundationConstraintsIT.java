package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.assertj.core.api.Assertions.*;

/** Native SQL constraints on the actual four tables; fixtures are not provider/CT proof. */
class FoundationConstraintsIT {
    private static DataSource database;

    @BeforeAll static void prepare() throws Exception {
        if (Boolean.getBoolean("sync.test.enabled")) {
            database = SyncTargetTestDatabase.ensureLatestSchema();
        } else {
            P02Database.migrate();
            database = P02Database.source();
        }
    }
    static Stream<String> uniqueTables(){return Stream.of("phong_hoc","phan_lop_ren_luyen","ghep_lop_sinh_hoat","phan_cong_lop");}
    static long insert(Connection c,String table,String columns,String expressions)throws Exception {
        try(var s=c.createStatement();var q=s.executeQuery("INSERT dbo.["+table+"]("+columns+") OUTPUT INSERTED.id VALUES("+expressions+")")){q.next();return q.getLong(1);}
    }
    @ParameterizedTest @MethodSource("uniqueTables")
    void everyBusinessUniqueConstraintRejectsAnotherSourceIdWithoutMerging(String table)throws Exception{
        try(var c=database.getConnection()){
            long source = insert(c, "he_thong_ngoai","ma,ten","N'P02-"+UUID.randomUUID()+"',N'P02 SYNTHETIC'");
            long plan=insert(c,"hoc_ky","ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai","N'PLAN-"+source+"',"+source+",N'101'");
            long student=insert(c,"sinh_vien","mssv,he_thong_nguon_id,ma_dinh_danh_ben_ngoai","N'SV-"+source+"',"+source+",N'201'");
            long cl=insert(c,"lop_sinh_hoat","ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai","N'LOP-"+source+"',"+source+",N'301'");
            String cols="he_thong_nguon_id,ma_dinh_danh_ben_ngoai",tailColumns,tailValues;
            switch(table){
                case "phong_hoc" -> {
                    tailColumns = ",ma_phong_nguon";
                    tailValues = ",'P02-SAME'";
                }
                case "phan_lop_ren_luyen" -> {
                    tailColumns = ",hoc_ky_id,sinh_vien_id,lop_ren_luyen_id";
                    tailValues = ","+plan+","+student+","+cl;
                }
                case "ghep_lop_sinh_hoat" -> {
                    tailColumns = ",hoc_ky_id,lop_goc_id,lop_nhan_id";
                    tailValues = ","+plan+","+cl+","+cl;
                }
                case "phan_cong_lop" -> {
                    tailColumns = ",hoc_ky_id,sinh_vien_id,lop_id,ma_chuc_vu_nguon";
                    tailValues = ","+plan+","+student+","+cl+",N'LT'";
                }
                default->throw new AssertionError();
            }
            insert(c,table,cols+tailColumns,source+",N'1001'"+tailValues);
            assertThatThrownBy(()->insert(c,table,cols+tailColumns,source+",N'1002'"+tailValues)).isInstanceOfSatisfying(SQLException.class,e->assertThat(e.getErrorCode()).isIn(2601,2627));
            assertThat(P02Database.scalar(c,"SELECT COUNT(*) FROM dbo.["+table+"] WHERE he_thong_nguon_id="+source)).isEqualTo(1);
        }
    }
}
