package pbl6.ctsv.hocbong.access;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;

/** Published KKHT is school-wide read-only; no unpublished/signing permission is implied. */
@Component
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public final class HocBongContextualRoleContributor implements SubsystemContextualRoleContributor {
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public HocBongContextualRoleContributor(org.springframework.jdbc.core.JdbcTemplate jdbc){this.jdbc=jdbc;}
    public SubsystemCode subsystem(){return SubsystemCode.HOC_BONG;}
    public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity){
        if(identity==null||identity.studentId()==null||!Boolean.TRUE.equals(jdbc.queryForObject("SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.hb_cong_bo WHERE kiem_tra_id IS NOT NULL) OR EXISTS(SELECT 1 FROM dbo.hbtt_thong_bao WHERE trang_thai='DANG_HIEN') OR EXISTS(SELECT 1 FROM dbo.hbtt_ho_so WHERE sinh_vien_id=?) THEN CAST(1 AS bit) ELSE CAST(0 AS bit) END",Boolean.class,identity.studentId())))return List.of();
        return List.of(new DynamicRolePresence(DynamicScope.CA_NHAN,DynamicRoleCode.SINH_VIEN,AccessMode.ACTIVE));
    }
}
