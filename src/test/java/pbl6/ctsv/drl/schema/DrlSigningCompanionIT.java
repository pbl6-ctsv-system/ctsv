package pbl6.ctsv.drl.schema;

import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.signing.DrlSigningCompanion;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.inRollback;
import static pbl6.ctsv.drl.schema.DrlSigningLedgerIT.*;

@Tag("drl-sql")
class DrlSigningCompanionIT {
    @Test
    void secondAdvisorSignatureNeedsCurrentCompanionEvenWhenOtherCompletedDuringIo() throws Exception {
        inRollback(DrlTestDatabase.verifiedSource(), (c, db) -> {
            long root = DrlDossierFixture.create(db).root();
            var first = advisor(db, root, 1);
            var other = advisor(db, root, 2);
            var files = mock(ManagedFiles.class);
            var companion = new DrlSigningCompanion(db, files);
            var before = companion.verify(first);
            companion.requireCurrent(first, before);
            verifyNoInteractions(files);

            byte[] bytes = {1, 2, 3};
            var hash = CaPdfPreflight.sha256(bytes);
            long file = insert(db, """
                    INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,pham_vi_hien_thi,kich_thuoc_tep)
                    VALUES ('signed.pdf','application/pdf','available',?,'module:drl',3)
                    """, hash);
            db.update("""
                    UPDATE n SET duoc_chon=1 FROM dbo.bien_nhan_ky n
                    JOIN dbo.RLLenhKy l ON l.BienNhanKyID=n.id WHERE l.ID=?
                    """,other);
            long result = insert(db, """
                    INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,trang_thai_toan_ven)
                    SELECT YeuCauKyID,BienNhanKyID,?,'verified' FROM dbo.RLLenhKy WHERE ID=?
                    """, file,other);
            db.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='SIGNED',KetQuaTepID=?,ThuTuBanKy=1,
                        SoLanTai=1,KetThuc=CapNhat,HttpGoc=200,KetQuaGoc='SIGNED' WHERE ID=?
                    """, result,other);
            db.update("UPDATE dbo.buoc_ky SET trang_thai='signed' WHERE id=(SELECT BuocKyID FROM dbo.RLLenhKy WHERE ID=?)",other);
            assertThatThrownBy(() -> companion.requireCurrent(first, before)).isInstanceOf(DrlSigningCompanion.Changed.class);
            when(files.read(file)).thenReturn(new ManagedFiles.Pdf(file, "signed.pdf", hash, bytes));
            var checked = companion.verify(first);
            companion.requireCurrent(first, checked);
            verify(files, times(1)).read(file);
            when(files.read(file)).thenReturn(new ManagedFiles.Pdf(file, "signed.pdf", hash, new byte[]{9}));
            assertThatThrownBy(() -> companion.verify(first)).isInstanceOf(IllegalArgumentException.class);
        });
    }

    private static long advisor(JdbcTemplate db, long root, int type) {
        var data = fixture(db);
        db.update("UPDATE dbo.buoc_ky SET vai_tro_nguoi_ky='gvcn',trang_thai='prepared' WHERE id=?", data.slot());
        insert(db, "INSERT dbo.RLVanBanKy(LopDotID,LoaiVanBan,PhienBanVanBanID,LayoutVersion) VALUES(?,?,?,'drl-dossier-1')",
                root,type,data.version());
        long id = startSign(db, data, UUID.randomUUID());
        long provider = insert(db, "INSERT dbo.he_thong_ngoai(ma) VALUES(NEWID())");
        long receipt = insert(db, """
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,
                    chu_ky_ben_ngoai_id,duoc_chon,sha256_pdf_da_ky)
                SELECT YeuCauKyID,BuocKyID,LanKyID,?,NEWID(),0,? FROM dbo.RLLenhKy WHERE ID=?
                """, provider, CaPdfPreflight.sha256(new byte[]{1, 2, 3}), id);
        db.update("UPDATE dbo.RLLenhKy SET TrangThai='PENDING_SAVE',GiaiDoan='SAVE',BienNhanKyID=? WHERE ID=?",receipt,id);
        return id;
    }
}
