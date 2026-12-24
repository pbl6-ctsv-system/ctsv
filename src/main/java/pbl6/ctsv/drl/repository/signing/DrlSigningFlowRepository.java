package pbl6.ctsv.drl.repository.signing;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Certificate;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Request;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.SignedPdf;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Short SQL transitions around provider and file I/O. Caller owns the transaction and business locks. */
public final class DrlSigningFlowRepository {
    public record Step(long id, byte[] fence, String state, String phase, UUID documentId,
                       Request request, long fileId, String name, SignedPdf receipt) {}

    private final JdbcTemplate jdbc;
    private final DrlSigningLedger ledger;

    public DrlSigningFlowRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.ledger = new DrlSigningLedger(jdbc);
    }

    public Step load(long id) {
        return jdbc.query("""
                SELECT l.ID,l.PhienBan,l.TrangThai,l.GiaiDoan,l.NguoiDungID,l.EmailNguoiKy,l.BienNhanKyID,
                       r.van_ban_ben_ngoai_id,b.id slot_id,b.thu_tu_ky,b.vai_tro_nguoi_ky,b.nguoi_dung_noi_bo_id,
                       b.can_bo_id,b.so_trang,b.toa_do_x,b.toa_do_y,b.chieu_rong,b.chieu_cao,b.trang_thai,
                       a.ma_lien_ket_yeu_cau,a.loai_thao_tac,a.sha256_dau_vao_du_kien,a.thoi_diem_bat_dau,
                       a.van_ban_ca_luc_goi_id,t.id file_id,t.ten_tep,c.chung_thu_ca_id,c.nguoi_dung_ca_id,
                       c.so_seri,c.ten_nguoi_so_huu,n.chu_ky_ben_ngoai_id,n.sha256_pdf_da_ky
                FROM dbo.RLLenhKy l
                JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID AND r.phien_ban_adapter='ctsv-drl-b5h-v1'
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
                JOIN dbo.buoc_ky b ON b.id=l.BuocKyID AND b.yeu_cau_ky_id=r.id
                LEFT JOIN dbo.he_thong_ngoai h ON h.id=r.he_thong_cung_cap_id
                LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.id=CASE WHEN l.GiaiDoan='UPLOAD' THEN l.LanTaiLenID
                      WHEN l.GiaiDoan IN ('SIGN','SAVE') THEN l.LanKyID END
                      AND a.yeu_cau_ky_id=r.id AND a.buoc_ky_id=b.id AND a.phien_ban_hop_dong='STUB'
                      AND a.loai_thao_tac=CASE WHEN l.GiaiDoan='UPLOAD' THEN 'UPLOAD' ELSE 'SIGN' END
                      AND a.lan_kiem_tra_chung_thu_id=l.KiemTraChungThuID
                LEFT JOIN dbo.tep_dinh_kem t ON t.id=a.tep_dau_vao_id AND t.sha256=a.sha256_dau_vao_du_kien
                      AND t.pham_vi_hien_thi='module:drl'
                LEFT JOIN dbo.lan_kiem_tra_chung_thu c ON c.id=l.KiemTraChungThuID AND c.buoc_ky_id=b.id
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID AND n.lan_goi_id=a.id
                      AND n.yeu_cau_ky_id=r.id AND n.buoc_ky_id=b.id AND n.he_thong_cung_cap_id=h.id
                      AND n.van_ban_ben_ngoai_id=r.van_ban_ben_ngoai_id AND n.trang_thai_chu_ky_phia_ca='valid'
                      AND n.chu_ky_ben_ngoai_id=a.chu_ky_ca_phan_hoi_id AND n.sha256_pdf_da_ky=a.sha256_pdf_phan_hoi
                      AND n.sha256_van_ban=t.sha256 AND n.chung_thu_id=c.chung_thu_ca_id
                      AND n.nguoi_thao_tac_phia_ca_id=c.nguoi_dung_ca_id AND n.email_nguoi_ky=l.EmailNguoiKy
                      AND n.so_seri_chung_thu=c.so_seri AND n.ten_nguoi_ky=c.ten_nguoi_so_huu
                      AND n.duoc_chon=CASE WHEN l.TrangThai='SIGNED' THEN 1 ELSE 0 END
                WHERE l.ID=? AND (r.che_do_thuc_hien IS NULL OR r.che_do_thuc_hien='STUB')
                      AND (r.he_thong_cung_cap_id IS NULL OR h.ma='DRL_CA_STUB')
                      AND (l.GiaiDoan='CHECK' OR (a.id IS NOT NULL AND t.id IS NOT NULL AND c.id IS NOT NULL
                           AND (l.GiaiDoan='UPLOAD' OR a.van_ban_ca_luc_goi_id=r.van_ban_ben_ngoai_id)))
                      AND (l.BienNhanKyID IS NULL OR n.id IS NOT NULL)
                """, (r, i) -> step(r), id).stream().findFirst().orElseThrow(DrlSigningFlowRepository::conflict);
    }

    private static Step step(ResultSet r) throws SQLException {
        String phase = r.getString("GiaiDoan");
        long id = r.getLong("ID");
        Request request = null;
        SignedPdf receipt = null;
        if (!"CHECK".equals(phase)) {
            var slot = new Slot(r.getLong("slot_id"), r.getInt("thu_tu_ky"), r.getString("vai_tro_nguoi_ky"),
                    r.getObject("nguoi_dung_noi_bo_id", Long.class), r.getObject("can_bo_id", Long.class),
                    r.getObject("so_trang", Integer.class), r.getObject("toa_do_x", Double.class),
                    r.getObject("toa_do_y", Double.class), r.getObject("chieu_rong", Double.class),
                    r.getObject("chieu_cao", Double.class), r.getString("trang_thai"));
            String email = r.getString("EmailNguoiKy");
            var cert = new Certificate(uuid(r,"chung_thu_ca_id"), uuid(r,"nguoi_dung_ca_id"),
                    r.getString("so_seri"), r.getString("ten_nguoi_so_huu"), email);
            request = new Request(id, uuid(r,"ma_lien_ket_yeu_cau"), r.getString("loai_thao_tac"),
                    uuid(r,"van_ban_ca_luc_goi_id"), r.getLong("NguoiDungID"), email, cert, slot,
                    r.getString("sha256_dau_vao_du_kien"), r.getObject("thoi_diem_bat_dau", OffsetDateTime.class));
            if ("SAVE".equals(phase)) {
                receipt = new SignedPdf(request.documentId(), uuid(r,"chu_ky_ben_ngoai_id"), cert, new byte[0],
                        request.inputSha256(), r.getString("sha256_pdf_da_ky"), "SIMULATED", "NOT_VERIFIED");
            }
        }
        return new Step(id, r.getBytes("PhienBan"), r.getString("TrangThai"), phase,
                uuid(r,"van_ban_ben_ngoai_id"), request, r.getLong("file_id"), r.getString("ten_tep"), receipt);
    }

    private static UUID uuid(ResultSet r, String column) throws SQLException {
        String value = r.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
    public Step intent(Step step, UUID correlation, String phase, Certificate cert, long fileId, String hash) {
        boolean upload = phase.equals("UPLOAD");
        if (!step.phase().equals("CHECK") || !step.state().equals("IN_PROGRESS")
                || upload != (step.documentId() == null) || (!upload && !phase.equals("SIGN"))) throw conflict();
        record Target(long actor, Long check, String category, String title) {}
        var target = jdbc.queryForObject("""
                SELECT l.NguoiDungID,l.KiemTraChungThuID,
                    CASE WHEN v.loai_van_ban='BANG_TONG_HOP' THEN 'bang_diem' ELSE 'bao_cao' END,
                    CONCAT(LEFT(COALESCE(p.tieu_de_tai_thoi_diem_chot,v.tieu_de,'DRL'),170),' [VB:',v.id,']')
                FROM dbo.RLLenhKy l JOIN dbo.yeu_cau_ky r ON l.YeuCauKyID=r.id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
                WHERE l.ID=? AND l.PhienBan=? AND l.GiaiDoan='CHECK' AND l.KetThuc IS NULL
                """, (r,i) -> new Target(r.getLong(1),r.getObject(2,Long.class),r.getString(3),r.getString(4)),
                step.id(), step.fence());
        var input = ledger.input(step.id(), target.actor(), cert.email(), hash);
        if (input.fileId() != fileId || (upload ? input.documentId()!=null :
                !step.documentId().toString().equalsIgnoreCase(input.documentId()))) throw conflict();
        long check = target.check() == null ? jdbc.queryForObject("""
                DECLARE @now datetimeoffset(7)=SYSUTCDATETIME();
                INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id,chung_thu_ca_id,nguoi_dung_ca_id,so_seri,ten_nguoi_so_huu,
                    trang_thai_ca,hop_le_theo_ca,khoa_rieng_san_sang_theo_ca,thoi_diem_kiem_tra,hieu_luc_tu,hieu_luc_den)
                VALUES(?,?,?,?,?,N'active',1,1,@now,DATEADD(second,-1,@now),DATEADD(day,1,@now));
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, input.slotId(), cert.id(), cert.owner(), cert.serial(), cert.name()) : target.check();
        if (upload) {
            one("""
                    DECLARE @provider bigint=(SELECT id FROM dbo.he_thong_ngoai WHERE ma='DRL_CA_STUB');
                    IF @provider IS NULL
                    BEGIN
                        INSERT dbo.he_thong_ngoai(ma) VALUES('DRL_CA_STUB');
                        SET @provider=SCOPE_IDENTITY();
                    END;
                    UPDATE dbo.yeu_cau_ky SET he_thong_cung_cap_id=@provider,che_do_thuc_hien='STUB'
                    WHERE id=? AND van_ban_ben_ngoai_id IS NULL AND (he_thong_cung_cap_id IS NULL
                        OR (he_thong_cung_cap_id=@provider AND che_do_thuc_hien='STUB'))
                    """, input.requestId());
        }
        String fingerprint = CaPdfPreflight.sha256((correlation + ":" + phase + ":" + step.documentId()
                + ":" + input.slotId() + ":" + cert.id() + ":" + hash).getBytes(StandardCharsets.UTF_8));
        long call = jdbc.queryForObject("""
                INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau,
                    lan_kiem_tra_chung_thu_id,van_ban_ca_luc_goi_id,sha256_dau_vao_du_kien,tep_dau_vao_id,
                    co_the_da_thay_doi_ben_ngoai,phien_ban_adapter,phien_ban_hop_dong,thoi_diem_bat_dau,sha256_yeu_cau)
                VALUES(?,?,?,?,?,?,?,?,1,'ctsv-drl-b5h-v1','STUB',SYSUTCDATETIME(),?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, input.requestId(), input.slotId(), phase, correlation, check, step.documentId(),
                hash, fileId, fingerprint);
        if (upload) {
            one("""
                    UPDATE dbo.RLLenhKy SET GiaiDoan='UPLOAD',KiemTraChungThuID=?,LanTaiLenID=?,MaDanhMuc=?,
                        DanhMucCAID=?,TieuDeGui=?,CapNhat=SYSUTCDATETIME()
                    WHERE ID=? AND PhienBan=? AND GiaiDoan='CHECK' AND LanTaiLenID IS NULL
                    """, check,call,target.category(),UUID.nameUUIDFromBytes(target.category().getBytes(StandardCharsets.UTF_8)),
                    target.title(),step.id(),step.fence());
        } else {
            one("""
                    UPDATE dbo.RLLenhKy SET GiaiDoan='SIGN',KiemTraChungThuID=?,LanKyID=?,CapNhat=SYSUTCDATETIME()
                    WHERE ID=? AND PhienBan=? AND GiaiDoan='CHECK'
                    """, check,call,step.id(),step.fence());
        }
        var current = load(step.id());
        if (!cert.equals(current.request().certificate())) throw conflict();
        return current;
    }

    public Step uploaded(Step step, UUID documentId, boolean reconciled) {
        if (!step.phase().equals("UPLOAD") || documentId == null ||
                !step.state().equals(reconciled ? "PENDING_RECONCILIATION" : "IN_PROGRESS")) throw conflict();
        one("""
                UPDATE r SET van_ban_ben_ngoai_id=?,sha256_tep_goc_phia_ca=?,danh_muc_ca_id=l.DanhMucCAID
                FROM dbo.yeu_cau_ky r JOIN dbo.RLLenhKy l ON r.id=l.YeuCauKyID
                WHERE l.ID=? AND l.PhienBan=? AND r.van_ban_ben_ngoai_id IS NULL AND r.che_do_thuc_hien='STUB'
                """, documentId,step.request().inputSha256(),step.id(),step.fence());
        resolveCall(step,documentId,null);
        one("""
                DECLARE @now datetimeoffset(7)=SYSUTCDATETIME();
                UPDATE dbo.RLLenhKy SET GiaiDoan=?,TrangThai=?,CapNhat=@now,
                    KetThuc=CASE WHEN ?=1 THEN @now ELSE NULL END
                WHERE ID=? AND PhienBan=? AND GiaiDoan='UPLOAD' AND KetThuc IS NULL
                """, reconciled ? "UPLOAD" : "CHECK",reconciled ? "UPLOAD_RESOLVED" : "IN_PROGRESS",
                reconciled,step.id(),step.fence());
        return load(step.id());
    }

    public Step received(Step step, SignedPdf signed, OffsetDateTime signedAt) {
        if (!step.phase().equals("SIGN") || !signed.documentId().equals(step.documentId())
                || !signed.certificate().equals(step.request().certificate())
                || !signed.inputSha256().equals(step.request().inputSha256())) throw conflict();
        resolveCall(step,signed.documentId(),signed);
        long receipt = jdbc.queryForObject("""
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,
                    van_ban_ben_ngoai_id,nguoi_thao_tac_phia_ca_id,chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,email_nguoi_ky,
                    sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,duoc_chon,thoi_diem_ky,ung_dung_nguon,thoi_diem_tiep_nhan)
                SELECT r.id,l.BuocKyID,l.LanKyID,r.he_thong_cung_cap_id,a.chu_ky_ca_phan_hoi_id,
                    r.van_ban_ben_ngoai_id,c.nguoi_dung_ca_id,c.chung_thu_ca_id,c.so_seri,c.ten_nguoi_so_huu,l.EmailNguoiKy,
                    a.sha256_dau_vao_du_kien,a.sha256_pdf_phan_hoi,'valid',0,?,'DRL-STUB',SYSUTCDATETIME()
                FROM dbo.RLLenhKy l JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID
                JOIN dbo.lan_goi_dich_vu_ky a ON a.id=l.LanKyID
                JOIN dbo.lan_kiem_tra_chung_thu c ON c.id=l.KiemTraChungThuID
                WHERE l.ID=? AND l.PhienBan=? AND l.GiaiDoan='SIGN' AND l.KetThuc IS NULL;
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, signedAt, step.id(),step.fence());
        one("""
                UPDATE dbo.RLLenhKy SET GiaiDoan='SAVE',TrangThai='PENDING_SAVE',BienNhanKyID=?,CapNhat=SYSUTCDATETIME()
                WHERE ID=? AND PhienBan=? AND GiaiDoan='SIGN' AND KetThuc IS NULL
                """,receipt,step.id(),step.fence());
        return load(step.id());
    }

    private void resolveCall(Step step, UUID documentId, SignedPdf signed) {
        one("""
                UPDATE a SET co_the_da_thay_doi_ben_ngoai=0,ket_luan=?,ma_http=?,van_ban_ca_phan_hoi_id=?,
                    chu_ky_ca_phan_hoi_id=?,sha256_pdf_phan_hoi=?,trang_thai_ca_phan_hoi=?,thoi_diem_ket_thuc=SYSUTCDATETIME()
                FROM dbo.lan_goi_dich_vu_ky a JOIN dbo.RLLenhKy l ON a.id=CASE WHEN l.GiaiDoan='UPLOAD'
                    THEN l.LanTaiLenID ELSE l.LanKyID END
                WHERE l.ID=? AND l.PhienBan=? AND l.KetThuc IS NULL AND a.ma_lien_ket_yeu_cau=?
                    AND a.co_the_da_thay_doi_ben_ngoai=1
                """, documentId==null ? "NOT_EXECUTED" : "SUCCESS",documentId==null ? null : 201,documentId,
                signed==null ? null : signed.signatureId(),signed==null ? null : signed.outputSha256(),
                signed==null ? null : "valid",step.id(),step.fence(),step.request().correlation());
    }

    public void exposeInterruptedSave(Step step) {
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET CapNhat=SYSUTCDATETIME(),HttpGoc=202,KetQuaGoc='PENDING_SAVE'
                WHERE ID=? AND PhienBan=? AND TrangThai='PENDING_SAVE' AND HttpGoc IS NULL
                """, step.id(), step.fence());
    }

    public void pending(Step step, boolean anomaly) {
        boolean save = step.phase().equals("SAVE");
        String state = save ? "PENDING_SAVE" : "PENDING_RECONCILIATION";
        one("""
                UPDATE dbo.RLLenhKy SET TrangThai=?,CapNhat=SYSUTCDATETIME(),HttpGoc=202,KetQuaGoc=ISNULL(KetQuaGoc,?),
                    CoBatThuong=CASE WHEN ?=1 THEN 1 ELSE CoBatThuong END,SoLanTai=SoLanTai+?
                WHERE ID=? AND PhienBan=? AND KetThuc IS NULL AND GiaiDoan=? AND GiaiDoan<>'CHECK'
                """,state,state,anomaly,save ? 1 : 0,step.id(),step.fence(),step.phase());
    }

    public void failed(Step step, int http, String code) {
        if (step.phase().equals("SAVE")) throw conflict();
        if (step.request()!=null) resolveCall(step,null,null);
        one("""
                DECLARE @now datetimeoffset(7)=SYSUTCDATETIME();
                UPDATE dbo.RLLenhKy SET TrangThai='FAILED',CapNhat=@now,KetThuc=@now,
                    HttpGoc=ISNULL(HttpGoc,?),KetQuaGoc=ISNULL(KetQuaGoc,?)
                WHERE ID=? AND PhienBan=? AND KetThuc IS NULL AND GiaiDoan=?
                """,http,code,step.id(),step.fence(),step.phase());
    }

    public void complete(Step step, ManagedFiles.Info output, Instant now) {
        if (!step.state().equals("PENDING_SAVE")) throw conflict();
        ledger.completeStub(step,output,now);
    }

    private void one(String sql, Object... args) {
        if (jdbc.update(sql,args)!=1) throw conflict();
    }

    private static ManagedDocuments.Problem conflict() {
        return new ManagedDocuments.Problem(409,"DOCUMENT_STATE_CONFLICT");
    }
}
