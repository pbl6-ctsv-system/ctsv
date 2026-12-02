package pbl6.ctsv.foundation.authz;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

class AuthzM2CatalogueIT {
    @Test void standbyCatalogueMatchesApprovedRolesPermissionsAndEveryBinding() throws Exception {
        var sql = new JdbcTemplate(AuthzTestDatabase.migrateFresh());
        assertThat(sql.queryForList("""
            SELECT ma+':'+cach_gan+':'+pham_vi_mac_dinh+':'+CONVERT(varchar,la_vai_tro_bao_ve)+':'+CONVERT(varchar,dang_hoat_dong)
            FROM dbo.vai_tro WHERE cach_gan IS NOT NULL ORDER BY ma
            """,String.class)).containsExactly(
                "admin_ctsv:GAN_TRUC_TIEP:TOAN_TRUONG:1:1", "cv_ctsv:GAN_TRUC_TIEP:TOAN_TRUONG:0:1",
                "gvcn:SUY_DIEN_DONG:LOP:0:1", "khoa:SUY_DIEN_DONG:DON_VI:0:1", "lop_truong:SUY_DIEN_DONG:LOP:0:1",
                "pho_hieu_truong:GAN_TRUC_TIEP:TOAN_TRUONG:0:1", "pho_truong_phong:GAN_TRUC_TIEP:TOAN_TRUONG:0:1", "sinh_vien:SUY_DIEN_DONG:CA_NHAN:0:1");
        assertThat(sql.queryForList("SELECT ma+':'+ma_phan_he+':'+CONVERT(varchar,chi_doc)+':'+CONVERT(varchar,la_quyen_bao_ve)+':'+CONVERT(varchar,dang_hoat_dong) FROM dbo.quyen",String.class))
            .containsExactlyInAnyOrder(
                "ctsv.roles.manage:CTSV:0:1:1", "ctsv.sync.manage:CTSV:0:0:1", "ctsv.student.read:CTSV:1:0:1",
                "ctsv.foundation.verify:CTSV:1:0:1", "ctsv.files.uploadDocument:CTSV:0:0:1", "ctsv.files.uploadEvidence:CTSV:0:0:1",
                "drl.config.manage:DRL:0:0:1", "drl.round.manage:DRL:0:0:1", "drl.round.read:DRL:1:0:1",
                "drl.record.review:DRL:0:0:1", "drl.record.adjust:DRL:0:0:1", "drl.signing.reconcile:DRL:0:0:1",
                "drl.approval.read:DRL:1:0:1", "drl.round.approve:DRL:0:0:1", "drl.unit.read:DRL:1:0:1",
                "drl.unit.manage:DRL:0:0:1", "drl.signing.sign:DRL:0:0:1", "drl.class.read:DRL:1:0:1",
                "drl.class.manage:DRL:0:0:1", "drl.self.read:DRL:1:0:1", "drl.self.interact:DRL:0:0:1");
        List<String> expected = List.of(
                "admin_ctsv:CTSV:ctsv.roles.manage:TOAN_TRUONG:1:0", "admin_ctsv:CTSV:ctsv.sync.manage:TOAN_TRUONG:0:0",
                "admin_ctsv:CTSV:ctsv.student.read:TOAN_TRUONG:0:0", "admin_ctsv:CTSV:ctsv.foundation.verify:TOAN_TRUONG:0:0",
                "cv_ctsv:DRL:drl.config.manage:TOAN_TRUONG:0:0", "cv_ctsv:DRL:drl.round.manage:TOAN_TRUONG:0:0",
                "cv_ctsv:DRL:drl.round.read:TOAN_TRUONG:0:0", "cv_ctsv:DRL:drl.record.review:TOAN_TRUONG:0:0",
                "cv_ctsv:DRL:drl.record.adjust:TOAN_TRUONG:0:0", "cv_ctsv:DRL:drl.signing.reconcile:TOAN_TRUONG:0:1",
                "cv_ctsv:DRL:ctsv.student.read:TOAN_TRUONG:0:0", "cv_ctsv:DRL:ctsv.foundation.verify:TOAN_TRUONG:0:0",
                "cv_ctsv:DRL:ctsv.files.uploadDocument:TOAN_TRUONG:0:0",
                "pho_truong_phong:DRL:drl.round.read:TOAN_TRUONG:0:0", "pho_truong_phong:DRL:drl.approval.read:TOAN_TRUONG:0:0",
                "pho_truong_phong:DRL:drl.round.approve:TOAN_TRUONG:0:0", "khoa:DRL:drl.unit.read:DON_VI:0:0",
                "khoa:DRL:drl.unit.manage:DON_VI:0:0", "khoa:DRL:drl.signing.sign:DON_VI:0:0",
                "gvcn:DRL:drl.class.read:LOP:0:0", "gvcn:DRL:drl.signing.sign:LOP:0:0",
                "lop_truong:DRL:drl.class.read:LOP:0:0", "lop_truong:DRL:drl.class.manage:LOP:0:0",
                "lop_truong:DRL:drl.signing.sign:LOP:0:0", "sinh_vien:DRL:drl.self.read:CA_NHAN:0:0", "sinh_vien:DRL:drl.self.interact:CA_NHAN:0:0");
        assertThat(sql.queryForList("""
            SELECT r.ma+':'+c.ma_phan_he_ap_dung+':'+p.ma+':'+c.pham_vi_yeu_cau+':'+CONVERT(varchar,c.la_bat_buoc)+':'+CONVERT(varchar,c.mac_dinh_chan)
            FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id JOIN dbo.quyen p ON p.id=c.quyen_id
            """,String.class)).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(sql.queryForList("""
            SELECT r.ma+':'+t.ma_phan_he_ap_dung+':'+p.ma+':'+t.pham_vi_yeu_cau+':'+CONVERT(varchar,c.la_bat_buoc)+':'+CONVERT(varchar,c.mac_dinh_chan)
            FROM dbo.vai_tro_quyen t JOIN dbo.vai_tro_tran_quyen c ON c.vai_tro_id=t.vai_tro_id AND c.quyen_id=t.quyen_id AND c.ma_phan_he_ap_dung=t.ma_phan_he_ap_dung
            JOIN dbo.vai_tro r ON r.id=t.vai_tro_id JOIN dbo.quyen p ON p.id=t.quyen_id
            """,String.class)).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung",Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung",Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id=1",Long.class)).isEqualTo(1);
    }
}
