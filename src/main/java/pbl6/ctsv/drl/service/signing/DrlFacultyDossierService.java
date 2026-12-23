package pbl6.ctsv.drl.service.signing;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.FacultyDossierRow;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.FacultyDossierCollection;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

public final class DrlFacultyDossierService {
    private static final String BASE = """
            FROM dbo.RLLopDot l
            JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
            JOIN dbo.RLDot d ON d.ID=k.DotID
            JOIN dbo.lop_sinh_hoat c ON c.id=l.LopID
            WHERE k.DaiDienKhoaID=? AND d.TrangThai=1 AND l.NgayGuiKhoa IS NOT NULL
            """;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final FoundationAuthzPort authz;

    public DrlFacultyDossierService(JdbcTemplate jdbc, PlatformTransactionManager manager, FoundationAuthzPort authz) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(manager);
        this.authz = authz;
    }

    public FacultyDossierCollection list(UserIdentity actor, int page, int size) {
        if (actor == null || actor.staffId() == null) {
            throw DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        }
        var decision = authz.checkDynamic(DynamicRoleCode.KHOA, DRL, "drl.unit.read");
        if (!decision.allowed()) throw DrlProblem.forbidden(decision);
        return tx.execute(status -> {
            long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + BASE, Long.class, actor.staffId());
            var rows = jdbc.query("""
                    SELECT l.ID class_round_id, d.ID round_id, d.MaDot, l.NgayGuiKhoa, l.NgayKhoaKy,
                           c.ma class_code, c.ten class_name,
                           (SELECT TOP(1) CONVERT(varchar(30),v.id) FROM dbo.RLVanBanKy x
                            JOIN dbo.phien_ban_van_ban p ON p.id=x.PhienBanVanBanID
                            JOIN dbo.van_ban v ON v.id=p.van_ban_id
                            WHERE x.LopDotID=l.ID AND x.LoaiVanBan=1 ORDER BY x.id) minutes_id,
                           (SELECT TOP(1) CONVERT(varchar(30),v.id) FROM dbo.RLVanBanKy x
                            JOIN dbo.phien_ban_van_ban p ON p.id=x.PhienBanVanBanID
                            JOIN dbo.van_ban v ON v.id=p.van_ban_id
                            WHERE x.LopDotID=l.ID AND x.LoaiVanBan=2 ORDER BY x.id) summary_id
                    """ + BASE + " ORDER BY l.ID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                    (rs, i) -> new FacultyDossierRow(
                            DrlWire.id(rs.getLong("round_id")), rs.getString("MaDot"),
                            DrlWire.id(rs.getLong("class_round_id")), rs.getString("class_code"),
                            rs.getString("class_name"), DrlWire.wire(rs.getObject("NgayGuiKhoa", OffsetDateTime.class).toInstant()),
                            rs.getObject("NgayKhoaKy", OffsetDateTime.class) == null ? null :
                                    DrlWire.wire(rs.getObject("NgayKhoaKy", OffsetDateTime.class).toInstant()),
                            rs.getString("minutes_id"), rs.getString("summary_id"), List.of()),
                    actor.staffId(), (long) page * size, size);
            return new FacultyDossierCollection(rows, DrlPaging.of(page, size, total), List.of(), java.util.Map.of());
        });
    }
}
