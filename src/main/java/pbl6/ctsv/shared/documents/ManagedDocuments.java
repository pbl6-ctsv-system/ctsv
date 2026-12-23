package pbl6.ctsv.shared.documents;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shared.files.ManagedFiles;

/** Original document metadata; caller authorizes its business root and supplies the transaction. */
@Service
@ConditionalOnProperty(name = "ctsv.files.enabled", havingValue = "true")
public class ManagedDocuments {
    public record SlotInput(int position, String role, Long userId, Long staffId,
                            int page, double x, double y, double width, double height) {}
    public record Original(String type, String title, Long ownerUnitId, long fileId,
                           String fileSha256, List<SlotInput> slots) {
        public Original {
            slots = slots == null ? null : List.copyOf(slots);
        }
    }
    public record Slot(long id, int position, String role, Long userId, Long staffId,
                       Integer page, Double x, Double y, Double width, Double height, String state) {}
    public record Document(long documentId, long versionId, Long requestId, String type, String title,
                           long fileId, String fileName, long size, String sha256, Integer pageCount,
                           String snapshotSha256, List<Slot> slots) {
        public Document {
            slots = List.copyOf(slots);
        }
    }
    public record Recipient(long slotId, Long userId, Long staffId) {}
    public static final class Problem extends RuntimeException {
        private final int status;
        private final String code;
        public Problem(int status, String code) {
            super(code);
            this.status = status;
            this.code = code;
        }
        public int status() { return status; }
        public String code() { return code; }
    }
    private final JdbcTemplate jdbc;
    private final ManagedFiles files;

    static final String VERIFIED_PDF_CONDITION = """
            k.tep_dinh_kem_id=t.id AND k.trang_thai_toan_ven=N'verified'
                AND k.trang_thai_cau_truc_pdf=N'valid' AND k.pdf_co_mat_khau=0
                AND k.kieu_noi_dung_thuc_te=N'application/pdf' AND t.kieu_noi_dung=N'application/pdf'
                AND k.sha256_mong_doi=t.sha256 AND k.sha256_thuc_te=t.sha256
                AND k.kich_thuoc_thuc_te=t.kich_thuoc_tep AND k.so_trang_pdf>0
            """;

    private static final String VERIFIED_PDF = """
            SELECT TOP(1) k.so_trang_pdf FROM dbo.lan_kiem_tra_tep k
            WHERE %s
            ORDER BY k.so_thu_tu DESC,k.id DESC
            """.formatted(VERIFIED_PDF_CONDITION);

    private static final String SAFE_SLOT = """
            r.trang_thai = N'prepared' AND b.trang_thai = N'prepared'
            AND r.van_ban_ben_ngoai_id IS NULL AND r.he_thong_cung_cap_id IS NULL
            AND b.chung_thu_id IS NULL AND b.nguoi_dung_ca_id IS NULL
            AND NOT EXISTS (SELECT 1 FROM dbo.lan_goi_dich_vu_ky a WHERE a.yeu_cau_ky_id = r.id OR a.buoc_ky_id = b.id)
            AND NOT EXISTS (SELECT 1 FROM dbo.bien_nhan_ky n
                JOIN dbo.buoc_ky nb ON nb.id = n.buoc_ky_id WHERE nb.yeu_cau_ky_id = r.id)
            """;

    public ManagedDocuments(JdbcTemplate jdbc, ManagedFiles files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    public List<Document> createPrepared(String moduleCode, String scope, String adapterVersion, String businessReference,
                                         String snapshotSha256, long actor, Instant frozenAt,
                                         List<Original> originals) {
        requireTransaction();
        module(moduleCode);
        if (!Objects.equals(scope, "module:" + moduleCode.toLowerCase(Locale.ROOT))
                || !label(adapterVersion, 128) || !label(businessReference, 512)
                || !hash(snapshotSha256) || actor < 1 || frozenAt == null
                || originals == null || originals.isEmpty()) {
            throw invalid();
        }
        var fileIds = new HashSet<Long>();
        for (Original original : originals) {
            validate(original);
            if (!fileIds.add(original.fileId())) {
                throw invalid();
            }
        }
        // A caller may bind a batch, so establish file fences in identity order before any INSERT.
        var byFile = originals.stream().sorted(Comparator.comparingLong(Original::fileId)).toList();
        for (Original original : byFile) {
            var candidate = files.forBinding(scope, original.fileId());
            if (candidate.bound() || !candidate.file().ready()
                    || !Objects.equals(candidate.file().owner(), actor)
                    || !original.fileSha256().equals(candidate.file().sha256())) {
                throw conflict();
            }
        }
        Map<Long, Integer> pageCounts = new HashMap<>();
        jdbc.query(("""
                SELECT t.id,checks.so_trang_pdf FROM dbo.tep_dinh_kem t
                OUTER APPLY (%s) checks
                WHERE t.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                """).formatted(VERIFIED_PDF), rs -> {
            pageCounts.put(rs.getLong("id"), rs.getObject("so_trang_pdf", Integer.class));
        }, jsonIds(fileIds));
        for (Original original : originals) {
            Integer pages = pageCounts.get(original.fileId());
            if (pages == null || pages < 1 || original.slots().stream().anyMatch(slot -> slot.page() > pages)) {
                throw conflict();
            }
        }
        var now = OffsetDateTime.ofInstant(frozenAt, ZoneOffset.UTC);
        var versions = new ArrayList<Long>();
        for (Original original : originals) {
            long documentId = inserted("""
                    DECLARE @ids TABLE(id bigint);
                    INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban,tieu_de,don_vi_so_huu_id,
                        nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat)
                    OUTPUT inserted.id INTO @ids VALUES(?,?,?,?,?,?,?,?);
                    SELECT id FROM @ids;
                    """, UUID.randomUUID().toString(), moduleCode, original.type(), original.title(),
                    original.ownerUnitId(), actor, now, now);
            long versionId = inserted("""
                    DECLARE @ids TABLE(id bigint);
                    INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,
                        ma_tham_chieu_nghiep_vu,lan_sua_doi_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,
                        nguoi_doi_chieu_id,thoi_diem_doi_chieu,nguoi_chot_id,thoi_diem_chot,nguoi_tao_id,thoi_diem_tao)
                    OUTPUT inserted.id INTO @ids VALUES(?,1,?,?,?,1,?,N'frozen',?,?,?,?,?,?);
                    SELECT id FROM @ids;
                    """, documentId, original.title(), original.fileId(), businessReference, snapshotSha256,
                    actor, now, actor, now, actor, now);
            long requestId = inserted("""
                    DECLARE @ids TABLE(id bigint);
                    INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,trang_thai,nguoi_yeu_cau_id,
                        thoi_diem_yeu_cau,thoi_diem_tao,thoi_diem_cap_nhat,phien_ban_adapter)
                    OUTPUT inserted.id INTO @ids VALUES(?,?,N'prepared',?,?,?,?,?);
                    SELECT id FROM @ids;
                    """, UUID.randomUUID().toString(), versionId, actor, now, now, now, adapterVersion);
            for (SlotInput slot : original.slots().stream().sorted(Comparator.comparingInt(SlotInput::position)).toList()) {
                jdbc.update("""
                        INSERT dbo.buoc_ky(yeu_cau_ky_id,nguoi_dung_noi_bo_id,can_bo_id,thu_tu_ky,
                            vai_tro_nguoi_ky,so_trang,toa_do_x,toa_do_y,chieu_rong,chieu_cao,trang_thai,
                            thoi_diem_tao,thoi_diem_cap_nhat)
                        VALUES(?,?,?,?,?,?,?,?,?,?,N'prepared',?,?)
                        """, requestId, slot.userId(), slot.staffId(), slot.position(), slot.role(), slot.page(),
                        slot.x(), slot.y(), slot.width(), slot.height(), now, now);
            }
            versions.add(versionId);
        }
        return describe(moduleCode, versions);
    }

    public List<Document> describe(String moduleCode, Collection<Long> versionIds) {
        var result = describeVersions(moduleCode, versionIds);
        if (result.stream().map(Document::versionId).distinct().count() != result.size()) {
            throw conflict();
        }
        return result;
    }

    /** Batch readers must treat each omitted version as unavailable, including ambiguous requests. */
    public List<Document> describeUnambiguous(String moduleCode, Collection<Long> versionIds) {
        var result = describeVersions(moduleCode, versionIds);
        var counts = result.stream().collect(Collectors.groupingBy(Document::versionId, Collectors.counting()));
        return result.stream().filter(document -> counts.get(document.versionId()) == 1).toList();
    }

    private List<Document> describeVersions(String moduleCode, Collection<Long> versionIds) {
        requireTransaction();
        module(moduleCode);
        var ids = ids(versionIds);
        if (ids.isEmpty()) {
            return List.of();
        }
        String json = jsonIds(ids);
        Map<Long, List<Slot>> slots = new HashMap<>();
        jdbc.query("""
                SELECT b.*,r.phien_ban_van_ban_id AS version_id
                FROM dbo.buoc_ky b JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id
                WHERE v.ma_phan_he=? AND p.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                ORDER BY p.id,b.thu_tu_ky,b.id
                """, rs -> {
            var slot = new Slot(rs.getLong("id"), rs.getInt("thu_tu_ky"), rs.getString("vai_tro_nguoi_ky"),
                    rs.getObject("nguoi_dung_noi_bo_id", Long.class), rs.getObject("can_bo_id", Long.class),
                    rs.getObject("so_trang", Integer.class), number(rs, "toa_do_x"), number(rs, "toa_do_y"),
                    number(rs, "chieu_rong"), number(rs, "chieu_cao"), rs.getString("trang_thai"));
            slots.computeIfAbsent(rs.getLong("version_id"), ignored -> new ArrayList<>()).add(slot);
        }, moduleCode, json);
        var result = jdbc.query(("""
                SELECT v.id AS document_id,p.id AS version_id,r.id AS request_id,v.loai_van_ban,
                    p.tieu_de_tai_thoi_diem_chot,t.id AS file_id,t.ten_tep,t.kich_thuoc_tep,t.sha256,
                    p.sha256_tap_du_lieu,checks.so_trang_pdf
                FROM dbo.phien_ban_van_ban p JOIN dbo.van_ban v ON v.id=p.van_ban_id
                JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id
                LEFT JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=p.id
                OUTER APPLY (%s) checks
                WHERE v.ma_phan_he=? AND p.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                ORDER BY p.id
                """).formatted(VERIFIED_PDF), (rs, row) -> new Document(rs.getLong("document_id"), rs.getLong("version_id"),
                rs.getObject("request_id", Long.class), rs.getString("loai_van_ban"), rs.getString("tieu_de_tai_thoi_diem_chot"),
                rs.getLong("file_id"), rs.getString("ten_tep"), rs.getLong("kich_thuoc_tep"),
                rs.getString("sha256"), rs.getObject("so_trang_pdf", Integer.class), rs.getString("sha256_tap_du_lieu"),
                slots.getOrDefault(rs.getLong("version_id"), List.of())), moduleCode, json);
        return List.copyOf(result);
    }

    public Optional<Document> findByFile(String moduleCode, long fileId) {
        requireTransaction();
        module(moduleCode);
        if (fileId < 1) {
            throw invalid();
        }
        var versions = jdbc.queryForList("""
                SELECT p.id FROM dbo.phien_ban_van_ban p JOIN dbo.van_ban v ON v.id=p.van_ban_id
                WHERE v.ma_phan_he=? AND p.tep_goc_id=?
                """, Long.class, moduleCode, fileId);
        if (versions.isEmpty()) {
            return Optional.empty();
        }
        if (versions.size() != 1) {
            throw conflict();
        }
        return describe(moduleCode, versions).stream().findFirst();
    }

    /** Resolves a frozen document when the caller has either its original file or a verified signed output file. */
    public Optional<Document> findByAnyFile(String moduleCode, long fileId) {
        requireTransaction();
        module(moduleCode);
        if (fileId < 1) {
            throw invalid();
        }
        var original = jdbc.queryForList("""
                SELECT DISTINCT p.id
                FROM dbo.phien_ban_van_ban p
                JOIN dbo.van_ban v ON v.id=p.van_ban_id
                LEFT JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=p.id
                LEFT JOIN dbo.tep_ket_qua_ky o ON o.yeu_cau_ky_id=r.id AND o.trang_thai_toan_ven=N'verified'
                LEFT JOIN dbo.bien_nhan_ky n ON n.id=o.bien_nhan_ky_id AND n.duoc_chon=1
                WHERE v.ma_phan_he=? AND (p.tep_goc_id=? OR (n.id IS NOT NULL AND o.tep_dinh_kem_id=?))
                """, Long.class, moduleCode, fileId, fileId);
        if (original.isEmpty()) {
            return Optional.empty();
        }
        if (original.size() != 1) {
            throw conflict();
        }
        return describe(moduleCode, original).stream().findFirst();
    }

    /** Finds the latest frozen version of one document without exposing Shared tables to a consumer. */
    public Optional<Document> findByDocument(String moduleCode, long documentId) {
        requireTransaction();
        module(moduleCode);
        if (documentId < 1) {
            throw invalid();
        }
        var versions = jdbc.queryForList("""
                SELECT TOP(1) p.id FROM dbo.phien_ban_van_ban p
                JOIN dbo.van_ban v ON v.id=p.van_ban_id
                WHERE v.ma_phan_he=? AND v.id=?
                ORDER BY p.so_phien_ban DESC,p.id DESC
                """, Long.class, moduleCode, documentId);
        return versions.isEmpty() ? Optional.empty() : describe(moduleCode, versions).stream().findFirst();
    }

    /** Resolves the latest verified output of a signing request, falling back to the frozen original. */
    public Optional<Document> current(String moduleCode, long versionId) {
        requireTransaction();
        module(moduleCode);
        var original = describe(moduleCode, List.of(versionId)).stream().findFirst();
        if (original.isEmpty()) {
            return Optional.empty();
        }
        var output = jdbc.query("""
                SELECT TOP(1) t.id,t.ten_tep,t.kich_thuoc_tep,t.sha256,checks.so_trang_pdf
                FROM dbo.yeu_cau_ky r
                JOIN dbo.tep_ket_qua_ky o ON o.yeu_cau_ky_id=r.id
                JOIN dbo.bien_nhan_ky n ON n.id=o.bien_nhan_ky_id AND n.duoc_chon=1
                JOIN dbo.tep_dinh_kem t ON t.id=o.tep_dinh_kem_id
                OUTER APPLY (SELECT TOP(1) k.so_trang_pdf FROM dbo.lan_kiem_tra_tep k
                             WHERE %s ORDER BY k.so_thu_tu DESC,k.id DESC) checks
                WHERE r.phien_ban_van_ban_id=? AND o.trang_thai_toan_ven=N'verified'
                  AND t.trang_thai_luu_tru=N'available'
                ORDER BY n.thoi_diem_ky DESC,n.id DESC
                """.formatted(VERIFIED_PDF_CONDITION), (rs, index) ->
                new FileView(rs.getLong("id"), rs.getString("ten_tep"), rs.getLong("kich_thuoc_tep"),
                        rs.getString("sha256"), rs.getObject("so_trang_pdf", Integer.class)), versionId).stream().findFirst();
        if (output.isEmpty()) {
            return original;
        }
        var base = original.get();
        var file = output.get();
        return Optional.of(new Document(base.documentId(), base.versionId(), base.requestId(), base.type(), base.title(),
                file.id(), file.name(), file.size(), file.sha256(), file.pageCount(), base.snapshotSha256(), base.slots()));
    }

    private record FileView(long id, String name, long size, String sha256, Integer pageCount) {}

    /** The caller supplies the ordered input and selected identifiers. A broken link must not expose older bytes. */
    public Document signedOutput(String moduleCode, Document input, long slotId, long callId, long receiptId, long resultId) {
        requireTransaction();
        module(moduleCode);
        return jdbc.query("""
                SELECT t.id,t.ten_tep,t.kich_thuoc_tep,t.sha256,k.so_trang_pdf
                FROM dbo.van_ban v
                JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
                JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=p.id
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id AND b.trang_thai='signed'
                JOIN dbo.lan_goi_dich_vu_ky a ON a.yeu_cau_ky_id=r.id AND a.buoc_ky_id=b.id
                    AND a.loai_thao_tac='SIGN' AND a.co_the_da_thay_doi_ben_ngoai=0
                JOIN dbo.bien_nhan_ky n ON n.lan_goi_id=a.id AND n.buoc_ky_id=b.id
                    AND n.yeu_cau_ky_id=r.id AND n.duoc_chon=1 AND n.trang_thai_chu_ky_phia_ca='valid'
                    AND n.sha256_van_ban=a.sha256_dau_vao_du_kien AND n.sha256_pdf_da_ky=a.sha256_pdf_phan_hoi
                JOIN dbo.tep_ket_qua_ky o ON o.yeu_cau_ky_id=r.id AND o.bien_nhan_ky_id=n.id
                    AND o.trang_thai_toan_ven='verified'
                JOIN dbo.lan_kiem_tra_tep k ON k.id=o.lan_kiem_tra_tep_id AND k.tep_ket_qua_ky_id=o.id
                    AND k.trang_thai_kiem_tra_chu_ky=o.trang_thai_kiem_tra_chu_ky
                JOIN dbo.tep_dinh_kem t ON t.id=o.tep_dinh_kem_id AND t.trang_thai_luu_tru='available'
                    AND t.sha256=n.sha256_pdf_da_ky AND %s
                WHERE v.ma_phan_he=? AND v.id=? AND p.id=? AND r.id=? AND b.id=? AND a.id=? AND n.id=? AND o.id=?
                  AND a.tep_dau_vao_id=? AND n.sha256_van_ban=? AND t.pham_vi_hien_thi=?
                """.formatted(VERIFIED_PDF_CONDITION), (rs, index) -> new Document(input.documentId(),
                input.versionId(), input.requestId(), input.type(), input.title(), rs.getLong("id"),
                rs.getString("ten_tep"), rs.getLong("kich_thuoc_tep"), rs.getString("sha256"),
                rs.getInt("so_trang_pdf"), input.snapshotSha256(), input.slots()), moduleCode, input.documentId(),
                input.versionId(), input.requestId(), slotId, callId, receiptId, resultId, input.fileId(), input.sha256(),
                "module:" + moduleCode.toLowerCase(Locale.ROOT))
                .stream().findFirst().orElseThrow(ManagedDocuments::conflict);
    }

    /** Batched proof for overview rendering; the writer must check again under its locks. */
    public Set<Long> reassignablePreparedSlots(String moduleCode, Collection<Long> slotIds) {
        requireTransaction();
        module(moduleCode);
        var selected = ids(slotIds);
        if (selected.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(jdbc.queryForList("""
                SELECT b.id FROM dbo.buoc_ky b JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id
                WHERE v.ma_phan_he=? AND b.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                AND
                """ + SAFE_SLOT, Long.class, moduleCode, jsonIds(selected)));
    }

    public void reassignPrepared(String moduleCode, List<Recipient> recipients) {
        requireTransaction();
        module(moduleCode);
        if (recipients == null) {
            throw invalid();
        }
        var slotIds = new HashSet<Long>();
        for (Recipient recipient : recipients) {
            if (recipient == null || recipient.slotId() < 1 || !positiveOrNull(recipient.userId())
                    || !positiveOrNull(recipient.staffId()) || !slotIds.add(recipient.slotId())) {
                throw invalid();
            }
        }
        if (recipients.isEmpty()) {
            return;
        }
        // Stable request -> slot lock order, after the owning module's business-root fence.
        var requestIds = jdbc.queryForList("""
                SELECT DISTINCT r.id FROM dbo.yeu_cau_ky r JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id JOIN dbo.van_ban v ON v.id=p.van_ban_id
                WHERE v.ma_phan_he=? AND b.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                ORDER BY r.id
                """, Long.class, moduleCode, jsonIds(slotIds));
        for (long requestId : requestIds) {
            jdbc.queryForList("SELECT id FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE id=?", Long.class, requestId);
        }
        for (long slotId : slotIds.stream().sorted().toList()) {
            jdbc.queryForList("SELECT id FROM dbo.buoc_ky WITH(UPDLOCK,HOLDLOCK) WHERE id=?", Long.class, slotId);
        }
        if (!reassignablePreparedSlots(moduleCode, slotIds).containsAll(slotIds)) {
            throw conflict();
        }
        for (Recipient recipient : recipients.stream().sorted(Comparator.comparingLong(Recipient::slotId)).toList()) {
            if (jdbc.update("""
                    UPDATE dbo.buoc_ky SET nguoi_dung_noi_bo_id=?,can_bo_id=?,
                        thoi_diem_cap_nhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
                    WHERE id=? AND trang_thai=N'prepared'
                    """, recipient.userId(), recipient.staffId(), recipient.slotId()) != 1) {
                throw conflict();
            }
        }
    }

    private long inserted(String sql, Object... arguments) {
        Long id = jdbc.queryForObject(sql, Long.class, arguments);
        if (id == null) {
            throw conflict();
        }
        return id;
    }

    private static void validate(Original original) {
        if (original == null || !label(original.type(), 128) || !label(original.title(), 512)
                || !positiveOrNull(original.ownerUnitId()) || original.fileId() < 1
                || !hash(original.fileSha256()) || original.slots() == null || original.slots().isEmpty()) {
            throw invalid();
        }
        var positions = new HashSet<Integer>();
        for (SlotInput slot : original.slots()) {
            if (slot == null || slot.position() < 1 || !positions.add(slot.position())
                    || !label(slot.role(), 128) || !positiveOrNull(slot.userId()) || !positiveOrNull(slot.staffId())
                    || slot.page() < 1 || !Double.isFinite(slot.x()) || !Double.isFinite(slot.y())
                    || !Double.isFinite(slot.width()) || !Double.isFinite(slot.height())
                    || slot.x() < 0 || slot.y() < 0 || slot.width() <= 0 || slot.height() <= 0) {
                throw invalid();
            }
        }
    }

    private static void module(String moduleCode) {
        if (moduleCode == null || !moduleCode.matches("[A-Z][A-Z0-9_]{0,63}")) {
            throw invalid();
        }
    }

    private static Set<Long> ids(Collection<Long> values) {
        if (values == null || values.stream().anyMatch(id -> id == null || id < 1)) {
            throw invalid();
        }
        return Set.copyOf(values);
    }

    static String jsonIds(Collection<Long> values) {
        return values.stream().sorted().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
    }

    private static Double number(ResultSet result, String column) throws SQLException {
        var value = result.getBigDecimal(column);
        return value == null ? null : value.doubleValue();
    }

    private static boolean positiveOrNull(Long value) {
        return value == null || value > 0;
    }

    private static boolean label(String value, int maximum) {
        return value != null && !value.isBlank() && value.length() <= maximum;
    }

    private static boolean hash(String value) {
        return value != null && value.matches("[a-f0-9]{64}");
    }

    static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Document metadata requires the caller transaction");
        }
    }

    private static Problem invalid() {
        return new Problem(400, "VALIDATION_ERROR");
    }

    static Problem conflict() {
        return new Problem(409, "DOCUMENT_STATE_CONFLICT");
    }
}
