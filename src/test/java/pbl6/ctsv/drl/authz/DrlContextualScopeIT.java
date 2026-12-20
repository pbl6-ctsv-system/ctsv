package pbl6.ctsv.drl.authz;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode.ACTIVE;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode.HISTORY_ONLY;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.CA_NHAN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.DON_VI;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.LOP;

@Tag("drl-sql")
class DrlContextualScopeIT {

    @Test
    void derivesAssignedRolesFromTheirRoundEvenWhenAnUnrelatedRoundIsOpen() throws Exception {
        try (var connection = DrlTestDatabase.migrateFresh().getConnection()) {
            connection.setAutoCommit(false);
            try {
                var source = new SingleConnectionDataSource(connection, true);
                var jdbc = new JdbcTemplate(source);
                var contributor = new DrlContextualRoleContributor(source, Clock.systemUTC());
                var assigned = DrlDossierFixture.create(jdbc);
                var unrelated = DrlDossierFixture.create(jdbc);
                var advisor = createStaff(jdbc);
                var facultyRepresentative = createStaff(jdbc);
                var outsider = createStaff(jdbc);
                long leaderUserId = createUser(jdbc);
                jdbc.update("UPDATE dbo.sinh_vien SET nguoi_dung_id = ? WHERE id = ?", leaderUserId, assigned.spareStudent());
                var leader = new UserIdentity(leaderUserId, assigned.spareStudent(), null);

                jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID = ?, GVCNID = ? WHERE ID = ?",
                        leader.studentId(), advisor.staffId(), assigned.root());
                jdbc.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID = ? WHERE ID = ?",
                        facultyRepresentative.staffId(), assigned.facultyRound());
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", unrelated.round());

                assertThat(contributor.findDynamicRoles(leader))
                        .containsExactly(new DynamicRolePresence(CA_NHAN, SINH_VIEN, ACTIVE));
                assertThat(contributor.findDynamicRoles(advisor)).isEmpty();
                assertThat(contributor.findDynamicRoles(facultyRepresentative)).isEmpty();

                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", assigned.round());
                contributor.invalidate();
                assertAssignedRoles(contributor, leader, advisor, facultyRepresentative, ACTIVE);
                assertThat(contributor.findDynamicRoles(outsider)).isEmpty();

                DrlDossierFixture.closeClass(jdbc, assigned.root());
                DrlDossierFixture.pair(jdbc, assigned.root());
                DrlDossierFixture.complete(jdbc, assigned.root());
                jdbc.update("""
                        UPDATE dbo.RLLopDot
                        SET NgayGuiKhoa = SYSDATETIMEOFFSET(), NgayKhoaKy = SYSDATETIMEOFFSET(),
                            NguoiXNCTSVID = ?, NgayXNCTSV = SYSDATETIMEOFFSET()
                        WHERE ID = ?
                        """, advisor.userId(), assigned.root());
                jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV = SYSDATETIMEOFFSET() WHERE ID = ?",
                        assigned.facultyRound());
                jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", assigned.round());
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 2, PhienBanKetQuaCongBo = 0 WHERE ID = ?", assigned.round());
                contributor.invalidate();
                assertAssignedRoles(contributor, leader, advisor, facultyRepresentative, HISTORY_ONLY);
                assertThat(contributor.findDynamicRoles(outsider)).isEmpty();
            } finally {
                connection.rollback();
            }
        }
    }

    private static void assertAssignedRoles(DrlContextualRoleContributor contributor, UserIdentity leader,
                                            UserIdentity advisor, UserIdentity facultyRepresentative, AccessMode mode) {
        assertThat(contributor.findDynamicRoles(leader)).containsExactlyInAnyOrder(
                new DynamicRolePresence(CA_NHAN, SINH_VIEN, ACTIVE),
                new DynamicRolePresence(LOP, LOP_TRUONG, mode));
        assertThat(contributor.findDynamicRoles(advisor)).containsExactly(new DynamicRolePresence(LOP, GVCN, mode));
        assertThat(contributor.findDynamicRoles(facultyRepresentative))
                .containsExactly(new DynamicRolePresence(DON_VI, KHOA, mode));
    }

    private static UserIdentity createStaff(JdbcTemplate jdbc) {
        long userId = createUser(jdbc);
        long staffId = insert(jdbc, "INSERT dbo.can_bo (ma_cb, nguoi_dung_id) VALUES (?, ?)",
                "D101-" + UUID.randomUUID(), userId);
        return new UserIdentity(userId, null, staffId);
    }

    private static long createUser(JdbcTemplate jdbc) {
        return insert(jdbc, "INSERT dbo.nguoi_dung (ho_ten, dia_chi_email, dang_hoat_dong) VALUES (?, ?, 1)",
                "DRL-101 synthetic", UUID.randomUUID() + "@example.test");
    }
}
