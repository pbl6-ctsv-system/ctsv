package pbl6.ctsv.mghp.service.publication;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.publication.PublicationRules;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PublicationWorker {

    public final PublicationRepository publicationRepository;

    public final IntakeConfiguration config;

    public final Clock clock;

    public final TransactionTemplate transactions;

    public PublicationWorker(PublicationRepository publicationRepository, IntakeConfiguration config, Clock clock,
            PlatformTransactionManager manager) {
        this.publicationRepository = publicationRepository;
        this.config = config;
        this.clock = clock;
        transactions = new TransactionTemplate(manager);
    }

    public void tick() {
        // The source identity is canonical; ambiguous study processes do not get a
        // guessed class.
        transactions.executeWithoutResult(s -> {
            lock();
            for (var student : publicationRepository.findSinhVienForPublicationWorkerTick())
                profile(((Number) student.get("id")).longValue());
        });
        var ids = transactions
            .execute(s -> publicationRepository.findCongSvSuKienCapNhatForPublicationWorkerTick(now()));
        for (var row : ids)
            process(((Number) row.get("id")).longValue());
        var publications = transactions.execute(s -> publicationRepository.findCongBoForPublicationWorkerTick());
        for (var publication : publications)
            try {
                transactions.executeWithoutResult(s -> config
                    .completePublishedRound(((Number) publication.get("id")).longValue(), clock.instant()));
            }
            catch (RuntimeException failure) {
                LoggerFactory.getLogger(PublicationWorker.class)
                    .warn("Round completion deferred for publication {}", publication.get("id"));
            }
    }

    public void process(long id) {
        try {
            transactions.executeWithoutResult(s -> {
                lock();
                apply(id);
                var job = publicationRepository.findCongSvSuKienCapNhatForPublicationWorkerProcess(id);
                config.completePublishedRound(((Number) job.get("publicationId")).longValue(), clock.instant());
            });
        }
        catch (RuntimeException failure) {
            transactions.executeWithoutResult(s -> {
                lock();
                publicationRepository.updateCongSvSuKienCapNhatForPublicationWorkerProcess(now().plusMinutes(1), id);
            });
        }
    }

    public void lock() {
        publicationRepository.findChinhSachForPublicationWorkerLock();
        config.lockWrites();
    }

    public OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    public long profile(long student) {
        var existing = publicationRepository.findCongSvThongTinSvForPublicationWorkerProfile(student);
        var source = publicationRepository.findSinhVienForPublicationWorkerProfile(student);
        if (existing.size() == 1) {
            long id = ((Number) existing.getFirst().get("id")).longValue();
            publicationRepository.updateCongSvThongTinSvForPublicationWorkerProfile(source.get("mssv"),
                    source.get("ho_ten"), source.get("classCode"), source.get("unitCode"), source.get("programCode"),
                    now(), id, source.get("mssv"), source.get("ho_ten"), source.get("classCode"),
                    source.get("unitCode"), source.get("programCode"));
            return id;
        }
        return publicationRepository.insertRecordsForPublicationWorkerProfile(
                values("sinh_vien_nguon_id", student, "mssv", source.get("mssv"), "ho_ten", source.get("ho_ten"),
                        "ma_lop", source.get("classCode"), "ma_khoa", source.get("unitCode"), "ma_chuong_trinh",
                        source.get("programCode"), "lan_sua_doi_danh_ba", 1L, "thoi_diem_dong_bo", now()));
    }

    public void apply(long id) {
        var job = publicationRepository.findCongSvSuKienCapNhatForPublicationWorkerApply(id);
        if ("processed".equals(job.get("trang_thai")))
            return;
        var found = publicationRepository
            .findPolicyContentRevisionForPublicationWorkerApply(job.get("ket_qua_hoc_ky_nguon_id"));
        if (found.size() != 1)
            throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
        var k = found.getFirst();
        for (var pair : List.of(new String[] { "cong_bo_id", "publicationId" },
                new String[] { "sha256_du_lieu_gui", "datasetHash" },
                new String[] { "ma_doi_tuong", "ma_ket_qua_huong" },
                new String[] { "lan_sua_doi_nguon", "lan_sua_doi" }))
            if (!Objects.toString(job.get(pair[0]), "").equals(Objects.toString(k.get(pair[1]), "")))
                throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
        var old = publicationRepository.findCongSvKetQuaMghpForPublicationWorkerApply(k.get("id"));
        if (old.isEmpty()) {
            long profile = profile(((Number) k.get("sinh_vien_id")).longValue());
            boolean current = Boolean.TRUE.equals(k.get("la_ban_hien_hanh"));
            // Canonical current flag is authoritative. A delayed old job cannot evict a
            // newer result.
            if (current && !publicationRepository
                .findKetQuaHocKyForPublicationWorkerApply(k.get("ma_ket_qua_huong"), k.get("lan_sua_doi"))
                .isEmpty())
                current = false;
            if (current)
                publicationRepository.updateCongSvKetQuaMghpForPublicationWorkerApply(profile, k.get("processCode"),
                        k.get("semesterCode"), k.get("ma_pham_vi"));
            publicationRepository.insertRecordsForPublicationWorkerApply(values("sinh_vien_id", profile,
                    "ket_qua_hoc_ky_id", k.get("id"), "cong_bo_id", k.get("publicationId"), "su_kien_cap_nhat_id", id,
                    "ma_ket_qua_huong", k.get("ma_ket_qua_huong"), "lan_sua_doi_ket_qua_huong", k.get("lan_sua_doi"),
                    "ma_hoc_ky", k.get("semesterCode"), "ten_hoc_ky", k.get("semesterName"), "nam_hoc",
                    k.get("yearName"), "ma_qua_trinh_hoc", k.get("processCode"),
                    "chuong_trinh_dao_tao_id", k.get("chuong_trinh_dao_tao_id"), "ten_chuong_trinh_luc_chot", k.get("programName"),
                    "ma_pham_vi", k.get("ma_pham_vi"),
                    "ma_chinh_sach", k.get("policyCode"), "phien_ban_chinh_sach",
                    Objects.toString(k.get("policyRevision"), null), "ten_chinh_sach", k.get("policyName"),
                    "ty_le_giam", k.get("ty_le_giam"), "loai_huong", PublicationReads.operation(k.get("loai_thao_tac")),
                    "ma_qd", k.get("decisionCode"), "lan_sua_doi_qd", k.get("decisionRevision"), "so_qd",
                    k.get("decisionNumber"), "ngay_qd", k.get("decisionDate"), "thoi_diem_cong_bo",
                    k.get("publishedAt"), "ghi_chu_cong_khai", k.get("publicNote"), "sha256_du_lieu_nguon",
                    k.get("datasetHash"), "trang_thai", PublicationReads.operation(k.get("loai_thao_tac")),
                    "la_ban_hien_hanh", current, "thoi_diem_dong_bo", now(), "pham_vi_thoi_gian_huong",
                    k.get("pham_vi_thoi_gian_huong")));
        }
        else
            PublicationRules.applyProjection(((Number) old.getFirst().get("revision")).intValue(),
                    (String) old.getFirst().get("hash"), ((Number) k.get("lan_sua_doi")).intValue(),
                    (String) k.get("datasetHash"));
        publicationRepository.updateCongSvSuKienCapNhatForPublicationWorkerApply(now(), id);
    }

    public static Map<String, Object> values(Object... pairs) {
        var m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2)
            m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }

}
