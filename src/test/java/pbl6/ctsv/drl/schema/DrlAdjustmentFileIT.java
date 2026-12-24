package pbl6.ctsv.drl.schema;

import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.assertSqlError;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.inRollback;

@Tag("drl-sql")
class DrlAdjustmentFileIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void sharedRecognizesBindingAndTwoStudentsOfOneClassMayShareIt() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long file = file(jdbc);
            var files = new ManagedFiles(jdbc, new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class),
                    new JdbcTransactionManager(source));
            assertThat(files.describeScoped(file).bound()).isFalse();
            append(jdbc, data.first(), file);
            append(jdbc, data.second(), file);
            assertThat(files.describeScoped(file).bound()).isTrue();
        });
    }

    @Test
    void anotherClassCannotReuseTheFile() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var first = DrlDossierFixture.create(jdbc);
            var other = DrlDossierFixture.create(jdbc);
            long file = file(jdbc);
            append(jdbc, first.first(), file);
            assertSqlError(51722, () -> append(jdbc, other.first(), file));
        });
    }

    private record Mutation(int code, String sql) {}

    static Mutation[] mutations() {
        return new Mutation[]{
                new Mutation(51724, "UPDATE dbo.tep_dinh_kem SET thoi_diem_xoa=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE id=?"),
                new Mutation(51724, "UPDATE dbo.tep_dinh_kem SET trang_thai_luu_tru='failed' WHERE id=?"),
                new Mutation(51724, "UPDATE dbo.tep_dinh_kem SET trang_thai_luu_tru=N'available ' WHERE id=?"),
                new Mutation(51724, "UPDATE dbo.tep_dinh_kem SET pham_vi_hien_thi=N'MODULE:DRL' WHERE id=?"),
                new Mutation(51057, "UPDATE dbo.tep_dinh_kem SET sha256=REPLICATE('b',64) WHERE id=?"),
                new Mutation(547, "DELETE FROM dbo.tep_dinh_kem WHERE id=?"),
                new Mutation(51720, "UPDATE dbo.RLDieuChinhDiem SET LyDo=N'Changed' WHERE TepToTrinhID=?"),
                new Mutation(51720, "DELETE FROM dbo.RLDieuChinhDiem WHERE TepToTrinhID=?")
        };
    }

    @ParameterizedTest
    @MethodSource("mutations")
    void preservesHistoricalEvidence(Mutation mutation) throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long file = file(jdbc);
            append(jdbc, data.first(), file);
            assertSqlError(mutation.code(), () -> jdbc.update(mutation.sql(), file));
        });
    }

    private static long file(JdbcTemplate jdbc) {
        return insert(jdbc, """
                INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,pham_vi_hien_thi)
                VALUES (N'request.pdf',N'application/pdf',N'available',?,N'module:drl')
                """, DrlDossierFixture.HASH);
    }

    private static void append(JdbcTemplate jdbc, long ballotId, long fileId) {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'Adjustment test')");
        jdbc.update("""
                INSERT dbo.RLDieuChinhDiem(PhieuID,LanDieuChinh,TongDiemTruoc,TongDiemSau,XepLoaiTruocID,
                    XepLoaiSauID,LyDo,TepToTrinhID,NguoiDieuChinhID,PhienBanKetQuaSau,MaChongTrung,MaBamYeuCau)
                SELECT p.ID,1,0,1,x.ID,x.ID,N'Test',?,?,1,NEWID(),REPLICATE('a',64)
                FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID JOIN dbo.RLDot d ON d.ID=k.DotID
                JOIN dbo.RLXepLoai x ON x.BieuMauID=d.BieuMauID AND x.DiemToiThieu=0
                WHERE p.ID=?
                """, fileId, actor, ballotId);
    }
}
