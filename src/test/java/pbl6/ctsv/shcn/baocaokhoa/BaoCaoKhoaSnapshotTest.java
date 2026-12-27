package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot.Source;
import static org.assertj.core.api.Assertions.*;

class BaoCaoKhoaSnapshotTest {
    final ObjectMapper json = new ObjectMapper();
    final BaoCaoKhoaSnapshot snapshot = new BaoCaoKhoaSnapshot(json);

    Source row(long id, String mode, int total, int present, int absent) {
        var facts = json.createObjectNode().put("tenLop", "Lớp đã chốt " + id)
            .put("tenGiaoVien", "GVCN đã chốt " + id);
        return new Source(id, "L" + id, mode, LocalDate.of(2026,12,15), 11,12,
            "F101", id + 100, "HOAN_TAT",total,present,absent,facts,"HS-" + id);
    }

    @Test void BCK01_SNAPSHOT_01_totalsAndEightColumnRowsUseCompletedSources() {
        var result = snapshot.build("Lần thứ 2", "Thông báo 123", List.of(
            row(1,"OFFLINE",40,38,2),row(2,"ONLINE",60,52,8)));
        assertThat(result.path("tongSoLop").asInt()).isEqualTo(2);
        assertThat(result.path("soLopOffline").asInt()).isEqualTo(1);
        assertThat(result.path("soLopOnline").asInt()).isEqualTo(1);
        assertThat(result.path("tongSoSv").asLong()).isEqualTo(100);
        assertThat(result.path("tongSoSvCoMat").asLong()).isEqualTo(90);
        assertThat(result.path("tongSoSvVangMat").asLong()).isEqualTo(10);
        assertThat(result.path("tyLeThamDu").asText()).isEqualTo("90.00");
        assertThat(result.path("lanSinhHoat").asText()).isEqualTo("Lần thứ 2");
        assertThat(result.path("canCuThongBao").asText()).isEqualTo("Thông báo 123");
        var first = result.path("danhSachLop").get(0);
        assertThat(first.path("tt").asInt()).isEqualTo(1);
        assertThat(first.path("bienBanId").asText()).isEqualTo("101");
        assertThat(first.path("tenLop").asText()).isEqualTo("Lớp đã chốt 1");
        assertThat(first.path("tenGiaoVien").asText()).isEqualTo("GVCN đã chốt 1");
        assertThat(first.path("thoiGianSinhHoat").path("ngayHop").asText()).isEqualTo("2026-12-15");
        assertThat(first.path("ghiChu").asText()).isEqualTo("F101");
        assertThat(first.path("maHoSoTaiLieu").asText()).isEqualTo("HS-1");
        assertThat(result.path("danhSachLop").get(1).path("ghiChu").asText()).isEqualTo("Trực tuyến / Ms Teams");
    }

    @Test void internalFixtureLabelsAreNotExposedAsSummaryContractFields()throws Exception {
        var stored=snapshot.build("1","",List.of(row(1,"ONLINE",40,40,0))).put("fixture","DEV").put("synthetic",true).put("signing","SIMULATED_NO_CA");
        var original=stored.deepCopy();
        var context=new pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Context(7,"DA_PHAT_HANH","DEV","2520","HK2","2025-2026","118","Faculty",1);
        var result=BaoCaoKhoaSnapshot.resolved(stored,context);
        new BaoCaoKhoaContractTest().validate("Summary",result);
        assertThat(stored).isEqualTo(original);
        assertThat(stored.path("fixture").asText()).isEqualTo("DEV");
    }

    @Test void BCK01_SNAPSHOT_02_zeroStudentsHasDefinedRate() {
        assertThat(snapshot.build("1","",List.of(row(1,"ONLINE",0,0,0)))
            .path("tyLeThamDu").asText()).isEqualTo("0.00");
    }

    @Test void BCK01_SNAPSHOT_03_totalsDoNotOverflowInteger() {
        var r = snapshot.build("1","",List.of(row(1,"ONLINE",Integer.MAX_VALUE,Integer.MAX_VALUE,0),
            row(2,"ONLINE",Integer.MAX_VALUE,0,Integer.MAX_VALUE)));
        assertThat(r.path("tongSoSv").asLong()).isEqualTo(4294967294L);
        assertThat(r.path("tyLeThamDu").asText()).isEqualTo("50.00");
    }

    @Test void BCK01_SNAPSHOT_04_invalidCompletedAttendanceCannotEnterSnapshot() {
        assertThatThrownBy(() -> snapshot.build("1","",List.of(row(1,"ONLINE",40,39,2))))
            .hasMessage("DEPENDENCY_UNAVAILABLE");
        assertThatThrownBy(() -> snapshot.build("1","",List.of(row(1,"ONLINE",-1,0,-1))))
            .hasMessage("DEPENDENCY_UNAVAILABLE");
    }

    @Test void BCK01_SNAPSHOT_05_sourceSnapshotIsUnchanged() {
        var source = row(1,"ONLINE",40,38,2);
        var before = source.facts().deepCopy();
        snapshot.build("2","Thông báo",List.of(source));
        assertThat(source.facts()).isEqualTo(before);
    }

    @Test void BCK01_SNAPSHOT_06_roundsAttendanceHalfUp() {
        assertThat(snapshot.build("1","",List.of(row(1,"ONLINE",3,2,1)))
            .path("tyLeThamDu").asText()).isEqualTo("66.67");
    }
}
