package pbl6.ctsv.mghp.repository.configuration;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Objects;
import pbl6.ctsv.mghp.entity.round.MghpDotXet;

public final class RoundCompletion {

    private final ConfigurationRepository configurationRepository;

    public RoundCompletion(ConfigurationRepository configurationRepository) {
        this.configurationRepository = configurationRepository;
    }

    public boolean complete(long publication, Instant at) {
        var matches = configurationRepository.findCongBoForRoundCompletionComplete(publication);
        if (matches.size() != 1)
            return false;
        long roundId = Long.parseLong(matches.getFirst().get("roundId").toString());
        configurationRepository.serializeWrites();
        byte[] fence = configurationRepository.fence("mghp_dot_xet", roundId);
        var round = configurationRepository.find(MghpDotXet.class, roundId);
        configurationRepository.em.refresh(round);
        if ("completed".equals(round.getTrangThai()))
            return Objects.equals(round.getCongBoHoanTatId(), publication);
        if (!"closed".equals(round.getTrangThai()) || round.getThoiDiemDongXet() == null
                || configurationRepository.pending(roundId))
            return false;
        var proof = configurationRepository.findCongBoForRoundCompletionComplete2(publication);
        if (proof.size() != 1 || !portalApplied(publication))
            return false;
        var values = new LinkedHashMap<String, Object>();
        values.put("trang_thai", "completed");
        values.put("thoi_diem_hoan_tat", at.atOffset(ZoneOffset.UTC));
        values.put("cong_bo_hoan_tat_id", publication);
        values.put("thoi_diem_cap_nhat", at.atOffset(ZoneOffset.UTC));
        configurationRepository.cas("mghp_dot_xet", roundId, fence, values);
        long actor = Long.parseLong(matches.getFirst().get("actor").toString());
        configurationRepository.audit(actor, "ROUND_COMPLETE", "mghp_dot_xet", roundId, "Tự hoàn tất sau công bố "
                + publication + " và Portal đúng toàn bộ kết quả; P13 hoãn theo owner27/11.");
        return true;
    }

    private boolean portalApplied(long publication) {
        var pub = configurationRepository.findCongBoForRoundCompletionPortalApplied(publication);
        long version = Long.parseLong(pub.get("versionId").toString());
        int results = configurationRepository.jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id WHERE l.phien_ban_qd_id=?",
                Integer.class, version);
        if (results < 1)
            return false;
        int jobs = configurationRepository.jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? AND loai_doi_tuong=N'mghp_result'",
                Integer.class, publication);
        int projections = configurationRepository.jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE cong_bo_id=?", Integer.class, publication);
        int matched = configurationRepository.jdbc.queryForObject(
                """
                        SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id
                        JOIN dbo.cong_sv_su_kien_cap_nhat j ON j.ket_qua_hoc_ky_nguon_id=k.id AND j.cong_bo_id=? AND j.loai_doi_tuong=N'mghp_result'
                        JOIN dbo.cong_sv_ket_qua_mghp c ON c.ket_qua_hoc_ky_id=k.id AND c.cong_bo_id=j.cong_bo_id AND c.su_kien_cap_nhat_id=j.id
                        JOIN dbo.cong_sv_thong_tin_sv s ON s.id=c.sinh_vien_id AND s.sinh_vien_nguon_id=k.sinh_vien_id
                        WHERE l.phien_ban_qd_id=? AND j.trang_thai=N'processed' AND j.sha256_du_lieu_gui=? AND c.sha256_du_lieu_nguon=j.sha256_du_lieu_gui
                        AND j.lan_sua_doi_nguon=k.lan_sua_doi AND c.lan_sua_doi_ket_qua_huong=k.lan_sua_doi
                        """,
                Integer.class, publication, version, pub.get("hash"));
        return jobs == results && projections == results && matched == results;
    }

}
