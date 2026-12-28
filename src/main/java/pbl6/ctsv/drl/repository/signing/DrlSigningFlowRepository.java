package pbl6.ctsv.drl.repository.signing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.signing.DrlSigner;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Certificate;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Request;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.SignedPdf;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaSignedPdf;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Short SQL transitions around provider and file I/O. Caller owns the transaction and business locks. */
public final class DrlSigningFlowRepository {
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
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
                       c.so_seri,c.ten_nguoi_so_huu,c.hieu_luc_tu,c.hieu_luc_den,l.DanhMucCAID,l.TieuDeGui,
                       a.vung_ky_goc_json,a.sha256_yeu_cau,n.chu_ky_ben_ngoai_id,n.sha256_pdf_da_ky,n.du_lieu_bien_nhan_json,
                       n.sha256_phan_hoi,n.thoi_diem_ky,n.ung_dung_nguon
                FROM dbo.RLLenhKy l
                JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID AND r.phien_ban_adapter='ctsv-drl-b5h-v1'
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
                JOIN dbo.buoc_ky b ON b.id=l.BuocKyID AND b.yeu_cau_ky_id=r.id
                LEFT JOIN dbo.he_thong_ngoai h ON h.id=r.he_thong_cung_cap_id
                LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.id=CASE WHEN l.GiaiDoan='UPLOAD' THEN l.LanTaiLenID
                      WHEN l.GiaiDoan IN ('SIGN','SAVE') THEN l.LanKyID END
                      AND a.yeu_cau_ky_id=r.id AND a.buoc_ky_id=b.id AND a.phien_ban_hop_dong='CA_DUT_V1'
                      AND a.phien_ban_adapter=r.phien_ban_adapter AND a.nguoi_thao_tac_noi_bo_id=l.NguoiDungID
                      AND a.ma_lenh_noi_bo=l.MaChongTrung
                      AND a.loai_thao_tac=CASE WHEN l.GiaiDoan='UPLOAD' THEN 'UPLOAD' ELSE 'SIGN' END
                      AND a.lan_kiem_tra_chung_thu_id=l.KiemTraChungThuID
                LEFT JOIN dbo.tep_dinh_kem t ON t.id=a.tep_dau_vao_id AND t.sha256=a.sha256_dau_vao_du_kien
                      AND t.pham_vi_hien_thi='module:drl'
                LEFT JOIN dbo.lan_kiem_tra_chung_thu c ON c.id=l.KiemTraChungThuID AND c.buoc_ky_id=b.id
                      AND c.trang_thai_ca='active' AND c.hop_le_theo_ca=1 AND c.khoa_rieng_san_sang_theo_ca=1
                      AND c.hieu_luc_tu<=c.thoi_diem_kiem_tra AND c.thoi_diem_kiem_tra<c.hieu_luc_den
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID AND n.lan_goi_id=a.id
                      AND a.ma_http=201 AND a.ket_luan='SUCCESS' AND a.co_the_da_thay_doi_ben_ngoai=0
                      AND n.sha256_phan_hoi=a.sha256_phan_hoi AND n.phien_ban_hop_dong=a.phien_ban_hop_dong
                      AND n.yeu_cau_ky_id=r.id AND n.buoc_ky_id=b.id AND n.he_thong_cung_cap_id=h.id
                      AND n.van_ban_ben_ngoai_id=r.van_ban_ben_ngoai_id AND n.trang_thai_chu_ky_phia_ca='valid'
                      AND n.chu_ky_ben_ngoai_id=a.chu_ky_ca_phan_hoi_id AND n.sha256_pdf_da_ky=a.sha256_pdf_phan_hoi
                      AND n.sha256_van_ban=t.sha256 AND n.chung_thu_id=c.chung_thu_ca_id
                      AND n.nguoi_thao_tac_phia_ca_id=c.nguoi_dung_ca_id AND n.email_nguoi_ky=l.EmailNguoiKy
                      AND n.so_seri_chung_thu=c.so_seri AND n.ten_nguoi_ky=c.ten_nguoi_so_huu
                      AND n.duoc_chon=CASE WHEN l.TrangThai='SIGNED' THEN 1 ELSE 0 END
                WHERE l.ID=? AND ((r.che_do_thuc_hien IS NULL AND r.he_thong_cung_cap_id IS NULL
                          AND r.van_ban_ben_ngoai_id IS NULL AND l.GiaiDoan='CHECK')
                      OR (r.che_do_thuc_hien='REAL' AND h.ma='CA_DUT'))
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
                    r.getString("so_seri"), r.getString("ten_nguoi_so_huu"), email,
                    r.getObject("hieu_luc_tu", OffsetDateTime.class).toInstant(),
                    r.getObject("hieu_luc_den", OffsetDateTime.class).toInstant());
            request = new Request(id, uuid(r,"ma_lien_ket_yeu_cau"), r.getString("loai_thao_tac"),
                    uuid(r,"van_ban_ca_luc_goi_id"), r.getLong("NguoiDungID"), email, cert, slot,
                    r.getString("sha256_dau_vao_du_kien"), r.getObject("thoi_diem_bat_dau", OffsetDateTime.class),
                    uuid(r,"DanhMucCAID"), r.getString("TieuDeGui"));
            var geometry = originalBox(slot, phase, r.getString("vung_ky_goc_json"));
            String fingerprint = fingerprint(request.correlation(), request.phase(), request.documentId(),
                    slot.id(), cert, request.inputSha256(), geometry, request.categoryId(), request.title());
            if (!json(geometry).equals(r.getString("vung_ky_goc_json"))
                    || !fingerprint.equals(r.getString("sha256_yeu_cau"))) throw conflict();
            if ("SAVE".equals(phase)) {
                var detail = storedReceipt(r, request);
                receipt = new SignedPdf(request.documentId(), uuid(r,"chu_ky_ben_ngoai_id"), cert,
                        request.inputSha256(), r.getString("sha256_pdf_da_ky"), "VERIFIED", "NOT_VERIFIED", detail);
            }
        }
        return new Step(id, r.getBytes("PhienBan"), r.getString("TrangThai"), phase,
                uuid(r,"van_ban_ben_ngoai_id"), request, r.getLong("file_id"), r.getString("ten_tep"), receipt);
    }

    private static UUID uuid(ResultSet r, String column) throws SQLException {
        String value = r.getString(column);
        return value == null ? null : UUID.fromString(value);
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw conflict();
        }
    }

    // Validate the upload intent without filling in missing coordinates on the live slot.
    private static CaPdfPreflight.Box originalBox(Slot slot, String phase, String snapshot) {
        if ("UPLOAD".equals(phase) && (slot.page() == null || slot.x() == null || slot.y() == null
                || slot.width() == null || slot.height() == null)) {
            try {
                return JSON.readValue(snapshot, CaPdfPreflight.Box.class);
            } catch (JsonProcessingException | IllegalArgumentException invalid) {
                throw conflict();
            }
        }
        return box(slot);
    }

    private static CaPdfPreflight.Box box(Slot slot) {
        if (slot.page() == null || slot.x() == null || slot.y() == null
                || slot.width() == null || slot.height() == null) throw conflict();
        return new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height());
    }

    private static String hash(String value) {
        return CaPdfPreflight.sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String fingerprint(UUID correlation, String phase, UUID document, long slotId,
                                      Certificate cert, String inputHash, CaPdfPreflight.Box geometry,
                                      UUID category, String title) {
        boolean upload = "UPLOAD".equals(phase);
        return hash(json(java.util.Arrays.asList(correlation, phase, document, slotId, cert.id(), cert.owner(),
                cert.email(), cert.name(), cert.serial(), inputHash, geometry,
                upload ? category : null, upload ? title : null)));
    }

    private static void verifyReceipt(Request request, DetailedReceipt detail) {
        var cert = request.certificate();
        CaSignedPdf.verifyReceipt(detail, request.documentId(), cert.id(), cert.owner(), cert.serial(),
                request.email(), cert.name(), box(request.slot()), request.inputSha256());
    }

    /** V128 added the JSON after the immutable receipt trigger. Its hash is in the protected core. */
    private static DetailedReceipt storedReceipt(ResultSet r, Request request) throws SQLException {
        String json = r.getString("du_lieu_bien_nhan_json");
        if (json == null || !hash(json).equals(r.getString("sha256_phan_hoi"))) throw conflict();
        try {
            var detail = JSON.readValue(json, DetailedReceipt.class);
            verifyReceipt(request, detail);
            var core = detail.receipt();
            if (!core.id().equals(uuid(r, "chu_ky_ben_ngoai_id"))
                    || !core.signedPdfHash().equals(r.getString("sha256_pdf_da_ky"))
                    || !Objects.equals(detail.sourceApp(), r.getString("ung_dung_nguon"))
                    || !sqlTime(core.signedAt()).toInstant().equals(r.getObject("thoi_diem_ky", OffsetDateTime.class).toInstant())) {
                throw conflict();
            }
            return detail;
        } catch (JsonProcessingException | pbl6.ctsv.shared.ca.CaFailure ex) {
            throw conflict();
        }
    }

    private static OffsetDateTime sqlTime(Instant at) {
        return at.atOffset(ZoneOffset.UTC).withNano(at.getNano() / 100 * 100);
    }

    public Step checked(Step step, Certificate cert) {
        var owners = jdbc.query("""
                SELECT n.nguoi_thao_tac_phia_ca_id FROM dbo.RLLenhKy l
                JOIN dbo.RLLenhKy old ON old.YeuCauKyID=l.YeuCauKyID AND old.NguoiDungID=l.NguoiDungID
                    AND old.TrangThai='SIGNED'
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=old.BienNhanKyID AND n.duoc_chon=1
                    AND n.yeu_cau_ky_id=old.YeuCauKyID AND n.buoc_ky_id=old.BuocKyID
                WHERE l.ID=? AND l.PhienBan=?
                """, (rs, i) -> uuid(rs, "nguoi_thao_tac_phia_ca_id"), step.id(), step.fence());
        owners.forEach(owner -> DrlSigner.requireSameOwner(owner, cert.owner()));
        return recordCheck(step, cert, null);
    }

    public Step checkFailed(Step step, String reason) {
        if (reason == null || !reason.matches("[A-Z0-9_]{1,128}")) reason = "DRL_SIGNING_CERTIFICATE_INVALID";
        return recordCheck(step, null, reason);
    }

    private Step recordCheck(Step step, Certificate cert, String reason) {
        if (!"CHECK".equals(step.phase()) || !"IN_PROGRESS".equals(step.state())) throw conflict();
        boolean valid = cert != null;
        if (valid && (cert.validFrom() == null || cert.validTo() == null)) throw conflict();
        var check = jdbc.queryForObject("""
                INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id,chung_thu_ca_id,nguoi_dung_ca_id,so_seri,ten_nguoi_so_huu,
                    trang_thai_ca,hop_le_theo_ca,khoa_rieng_san_sang_theo_ca,thoi_diem_kiem_tra,hieu_luc_tu,hieu_luc_den,
                    he_thong_ky,ket_qua,ma_loi)
                SELECT BuocKyID,?,?,?,?,?,?,?,SYSUTCDATETIME(),?,?,'CA_DUT',?,?
                FROM dbo.RLLenhKy WHERE ID=? AND PhienBan=? AND GiaiDoan='CHECK' AND KetThuc IS NULL
                    AND KiemTraChungThuID IS NULL AND (?=0 OR EmailNguoiKy=?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, valid ? cert.id() : null, valid ? cert.owner() : null, valid ? cert.serial() : null,
                valid ? cert.name() : null, valid ? "active" : null, valid ? true : null, valid ? true : null,
                valid ? sqlTime(cert.validFrom()) : null, valid ? sqlTime(cert.validTo()) : null,
                valid ? "VALID" : "FAILED", reason, step.id(), step.fence(), valid, valid ? cert.email() : null);
        if (check == null) throw conflict();
        one("""
                UPDATE dbo.RLLenhKy SET KiemTraChungThuID=?,CapNhat=SYSUTCDATETIME()
                WHERE ID=? AND PhienBan=? AND GiaiDoan='CHECK' AND KiemTraChungThuID IS NULL
                """, check, step.id(), step.fence());
        return load(step.id());
    }

    public Step intent(Step step, UUID correlation, String phase, Certificate cert, long fileId, String hash, UUID categoryId) {
        boolean upload = phase.equals("UPLOAD");
        if (!step.phase().equals("CHECK") || !step.state().equals("IN_PROGRESS")
                || upload != (step.documentId() == null) || (!upload && !phase.equals("SIGN"))) throw conflict();
        if (correlation == null || upload != (categoryId != null)) throw conflict();
        record Target(long actor, Long check, String category, String title, UUID key, CaPdfPreflight.Box box, Instant now) {}
        var target = jdbc.queryForObject("""
                SELECT l.NguoiDungID,l.KiemTraChungThuID,
                    CAST(? AS varchar(32)),
                    CONCAT(LEFT(COALESCE(p.tieu_de_tai_thoi_diem_chot,v.tieu_de,'DRL'),170),' [VB:',v.id,']'),
                    l.MaChongTrung,b.so_trang,b.toa_do_x,b.toa_do_y,b.chieu_rong,b.chieu_cao,SYSDATETIMEOFFSET()
                FROM dbo.RLLenhKy l JOIN dbo.yeu_cau_ky r ON l.YeuCauKyID=r.id
                JOIN dbo.buoc_ky b ON b.id=l.BuocKyID AND b.yeu_cau_ky_id=r.id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
                WHERE l.ID=? AND l.PhienBan=? AND l.GiaiDoan='CHECK' AND l.KetThuc IS NULL
                """, (r,i) -> new Target(r.getLong(1),r.getObject(2,Long.class),r.getString(3),r.getString(4),
                        uuid(r,"MaChongTrung"), new CaPdfPreflight.Box(r.getInt(6),r.getDouble(7),
                                r.getDouble(8),r.getDouble(9),r.getDouble(10)), r.getObject(11,OffsetDateTime.class).toInstant()),
                pbl6.ctsv.drl.service.signing.DrlSigningPort.CATEGORY_CODE, step.id(), step.fence());
        if (target.now().isBefore(cert.validFrom()) || !target.now().isBefore(cert.validTo())) {
            throw DrlProblem.conflict("DRL_SIGNING_CERTIFICATE_INVALID", "Chứng thư không còn hiệu lực.");
        }
        if (upload && (target.title().contains("\r") || target.title().contains("\n"))) throw conflict();
        var input = ledger.input(step.id(), target.actor(), cert.email(), hash);
        if (input.fileId() != fileId || (upload ? input.documentId()!=null :
                !step.documentId().toString().equalsIgnoreCase(input.documentId()))) throw conflict();
        if (target.check() == null) throw conflict();
        long check = target.check();
        if (upload) {
            one("""
                    UPDATE r SET he_thong_cung_cap_id=h.id,che_do_thuc_hien='REAL'
                    FROM dbo.yeu_cau_ky r JOIN dbo.he_thong_ngoai h ON h.ma='CA_DUT'
                    WHERE r.id=? AND r.van_ban_ben_ngoai_id IS NULL
                      AND ((r.he_thong_cung_cap_id IS NULL AND r.che_do_thuc_hien IS NULL)
                        OR (r.he_thong_cung_cap_id=h.id AND r.che_do_thuc_hien='REAL'))
                    """, input.requestId());
        }
        String fingerprint = fingerprint(correlation, phase, step.documentId(), input.slotId(),
                cert, hash, target.box(), categoryId, target.title());
        long call = jdbc.queryForObject("""
                INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau,
                    lan_kiem_tra_chung_thu_id,van_ban_ca_luc_goi_id,sha256_dau_vao_du_kien,tep_dau_vao_id,
                    co_the_da_thay_doi_ben_ngoai,phien_ban_adapter,phien_ban_hop_dong,thoi_diem_bat_dau,sha256_yeu_cau,
                    ma_lenh_noi_bo,nguoi_thao_tac_noi_bo_id,vung_ky_goc_json)
                VALUES(?,?,?,?,?,?,?,?,1,'ctsv-drl-b5h-v1','CA_DUT_V1',SYSUTCDATETIME(),?,?,?,?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, input.requestId(), input.slotId(), phase, correlation, check, step.documentId(),
                hash, fileId, fingerprint, target.key(), target.actor(), json(target.box()));
        if (upload) {
            one("""
                    UPDATE dbo.RLLenhKy SET GiaiDoan='UPLOAD',KiemTraChungThuID=?,LanTaiLenID=?,MaDanhMuc=?,
                        DanhMucCAID=?,TieuDeGui=?,CapNhat=SYSUTCDATETIME()
                    WHERE ID=? AND PhienBan=? AND GiaiDoan='CHECK' AND LanTaiLenID IS NULL
                    """, check,call,target.category(),categoryId,
                    target.title(),step.id(),step.fence());
        } else {
            one("""
                    UPDATE dbo.RLLenhKy SET GiaiDoan='SIGN',KiemTraChungThuID=?,LanKyID=?,CapNhat=SYSUTCDATETIME()
                    WHERE ID=? AND PhienBan=? AND GiaiDoan='CHECK'
                    """, check,call,step.id(),step.fence());
        }
        var current = load(step.id());
        var persisted = new Certificate(cert.id(), cert.owner(), cert.serial(), cert.name(), cert.email(),
                sqlTime(cert.validFrom()).toInstant(), sqlTime(cert.validTo()).toInstant());
        if (!persisted.equals(current.request().certificate())) throw conflict();
        return current;
    }

    public Step uploaded(Step step, UUID documentId, boolean reconciled) {
        if (!step.phase().equals("UPLOAD") || documentId == null ||
                !step.state().equals(reconciled ? "PENDING_RECONCILIATION" : "IN_PROGRESS")) throw conflict();
        one("""
                UPDATE r SET van_ban_ben_ngoai_id=?,sha256_tep_goc_phia_ca=?,danh_muc_ca_id=l.DanhMucCAID
                FROM dbo.yeu_cau_ky r JOIN dbo.RLLenhKy l ON r.id=l.YeuCauKyID
                WHERE l.ID=? AND l.PhienBan=? AND r.van_ban_ben_ngoai_id IS NULL AND r.che_do_thuc_hien='REAL'
                """, documentId,step.request().inputSha256(),step.id(),step.fence());
        resolveCall(step,documentId,null,201,null);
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
        verifyReceipt(step.request(), signed.detail());
        var core = signed.detail().receipt();
        if (!core.id().equals(signed.signatureId()) || !core.signedPdfHash().equals(signed.outputSha256())
                || !core.signedAt().equals(signedAt.toInstant())) throw conflict();
        resolveCall(step,signed.documentId(),signed,201,null);
        long receipt = jdbc.queryForObject("""
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,
                    van_ban_ben_ngoai_id,nguoi_thao_tac_phia_ca_id,chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,email_nguoi_ky,
                    sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,duoc_chon,thoi_diem_ky,ung_dung_nguon,thoi_diem_tiep_nhan,
                    phien_ban_hop_dong,sha256_phan_hoi,du_lieu_bien_nhan_json)
                SELECT r.id,l.BuocKyID,l.LanKyID,r.he_thong_cung_cap_id,a.chu_ky_ca_phan_hoi_id,
                    r.van_ban_ben_ngoai_id,c.nguoi_dung_ca_id,c.chung_thu_ca_id,c.so_seri,c.ten_nguoi_so_huu,l.EmailNguoiKy,
                    a.sha256_dau_vao_du_kien,a.sha256_pdf_phan_hoi,'valid',0,?,?,SYSUTCDATETIME(),
                    a.phien_ban_hop_dong,a.sha256_phan_hoi,?
                FROM dbo.RLLenhKy l JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID
                JOIN dbo.lan_goi_dich_vu_ky a ON a.id=l.LanKyID
                JOIN dbo.lan_kiem_tra_chung_thu c ON c.id=l.KiemTraChungThuID
                WHERE l.ID=? AND l.PhienBan=? AND l.GiaiDoan='SIGN' AND l.KetThuc IS NULL;
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, sqlTime(core.signedAt()), signed.detail().sourceApp(), json(signed.detail()),
                step.id(),step.fence());
        one("""
                UPDATE dbo.RLLenhKy SET GiaiDoan='SAVE',TrangThai='PENDING_SAVE',BienNhanKyID=?,CapNhat=SYSUTCDATETIME()
                WHERE ID=? AND PhienBan=? AND GiaiDoan='SIGN' AND KetThuc IS NULL
                """,receipt,step.id(),step.fence());
        return load(step.id());
    }

    private void resolveCall(Step step, UUID documentId, SignedPdf signed, int status, String error) {
        String responseHash = documentId == null ? null : hash(signed == null
                ? json(java.util.List.of(documentId, step.request().inputSha256(), step.request().categoryId()))
                : json(signed.detail()));
        one("""
                UPDATE a SET co_the_da_thay_doi_ben_ngoai=0,ket_luan=?,ma_http=COALESCE(NULLIF(?,0),a.ma_http),
                    ma_loi=?,sha256_phan_hoi=?,van_ban_ca_phan_hoi_id=?,
                    chu_ky_ca_phan_hoi_id=?,sha256_pdf_phan_hoi=?,trang_thai_ca_phan_hoi=?,thoi_diem_ket_thuc=SYSUTCDATETIME()
                FROM dbo.lan_goi_dich_vu_ky a JOIN dbo.RLLenhKy l ON a.id=CASE WHEN l.GiaiDoan='UPLOAD'
                    THEN l.LanTaiLenID ELSE l.LanKyID END
                WHERE l.ID=? AND l.PhienBan=? AND l.KetThuc IS NULL AND a.ma_lien_ket_yeu_cau=?
                    AND a.co_the_da_thay_doi_ben_ngoai=1
                """, documentId==null ? "NOT_EXECUTED" : "SUCCESS",status,error,responseHash,documentId,
                signed==null ? null : signed.signatureId(),signed==null ? null : signed.outputSha256(),
                signed==null ? null : "valid",step.id(),step.fence(),step.request().correlation());
    }

    public void exposeInterruptedSave(Step step) {
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET CapNhat=SYSUTCDATETIME(),HttpGoc=202,KetQuaGoc='PENDING_SAVE'
                WHERE ID=? AND PhienBan=? AND TrangThai='PENDING_SAVE' AND HttpGoc IS NULL
                """, step.id(), step.fence());
    }

    /** Count each actual API-10 dispatch, advancing the retry owner's fence in the same transaction. */
    public Step downloadStarted(Step step) {
        one("""
                UPDATE dbo.RLLenhKy SET SoLanTai=SoLanTai+1,CapNhat=SYSUTCDATETIME()
                WHERE ID=? AND PhienBan=? AND GiaiDoan='SAVE' AND TrangThai='PENDING_SAVE'
                  AND (HttpGoc IS NULL OR EXISTS (SELECT 1 FROM dbo.RLDoiSoatKy d
                       WHERE d.LenhKyID=RLLenhKy.ID AND d.LanGoiID=RLLenhKy.LanKyID
                       AND d.PhienBanGiu=RLLenhKy.PhienBan AND d.QuyetDinhLuc IS NULL AND d.HanhDong='retrySave'))
                """, step.id(), step.fence());
        Step next = load(step.id());
        jdbc.update("""
                UPDATE dbo.RLDoiSoatKy SET PhienBanGiu=?
                WHERE LenhKyID=? AND PhienBanGiu=? AND QuyetDinhLuc IS NULL AND HanhDong='retrySave'
                """,next.fence(), step.id(),step.fence());
        return next;
    }

    public void pending(Step step, boolean anomaly) {
        pending(step, anomaly, 0);
    }

    public void pending(Step step, boolean anomaly, int remoteStatus) {
        boolean save = step.phase().equals("SAVE");
        String state = save ? "PENDING_SAVE" : "PENDING_RECONCILIATION";
        if (!save) {
            one("""
                    UPDATE a SET ket_luan='UNKNOWN',ma_http=NULLIF(?,0),ma_loi=?,thoi_diem_ket_thuc=SYSUTCDATETIME()
                    FROM dbo.lan_goi_dich_vu_ky a JOIN dbo.RLLenhKy l ON a.id=CASE WHEN l.GiaiDoan='UPLOAD'
                        THEN l.LanTaiLenID ELSE l.LanKyID END
                    WHERE l.ID=? AND l.PhienBan=? AND l.KetThuc IS NULL AND a.ma_lien_ket_yeu_cau=?
                      AND a.co_the_da_thay_doi_ben_ngoai=1
                    """, remoteStatus, anomaly ? "CA_RESPONSE_MISMATCH" : "CA_RESULT_UNKNOWN",
                    step.id(),step.fence(),step.request().correlation());
        }
        one("""
                UPDATE dbo.RLLenhKy SET TrangThai=?,CapNhat=SYSUTCDATETIME(),HttpGoc=202,KetQuaGoc=ISNULL(KetQuaGoc,?),
                    CoBatThuong=CASE WHEN ?=1 THEN 1 ELSE CoBatThuong END
                WHERE ID=? AND PhienBan=? AND KetThuc IS NULL AND GiaiDoan=? AND GiaiDoan<>'CHECK'
                """,state,state,anomaly,step.id(),step.fence(),step.phase());
    }

    public void failed(Step step, int http, String code) {
        failed(step, http, code, 0);
    }

    public void failed(Step step, int http, String code, int remoteStatus) {
        if (step.phase().equals("SAVE")) throw conflict();
        if (step.request()!=null) resolveCall(step,null,null,remoteStatus,code);
        one("""
                DECLARE @now datetimeoffset(7)=SYSUTCDATETIME();
                UPDATE dbo.RLLenhKy SET TrangThai='FAILED',CapNhat=@now,KetThuc=@now,
                    CoBatThuong=CASE WHEN ?='DRL_SIGNING_INTEGRITY_CONFLICT' THEN 1 ELSE CoBatThuong END,
                    HttpGoc=ISNULL(HttpGoc,?),KetQuaGoc=ISNULL(KetQuaGoc,?)
                WHERE ID=? AND PhienBan=? AND KetThuc IS NULL AND GiaiDoan=?
                """,code,http,code,step.id(),step.fence(),step.phase());
    }

    public void complete(Step step, ManagedFiles.Info output, Instant now) {
        if (!step.state().equals("PENDING_SAVE")) throw conflict();
        ledger.complete(step,output,now);
    }

    private void one(String sql, Object... args) {
        if (jdbc.update(sql,args)!=1) throw conflict();
    }

    private static ManagedDocuments.Problem conflict() {
        return new ManagedDocuments.Problem(409,"DOCUMENT_STATE_CONFLICT");
    }
}
