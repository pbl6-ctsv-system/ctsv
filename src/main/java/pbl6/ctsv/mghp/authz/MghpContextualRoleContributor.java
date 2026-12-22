package pbl6.ctsv.mghp.authz;

import java.time.*;
import java.util.List;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;

/** One MGHP SPI. Login never scans personal dossiers; only a shared 30s lifecycle snapshot. */
@Component
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public final class MghpContextualRoleContributor implements SubsystemContextualRoleContributor {
    record Lifecycle(boolean active,boolean historical){}
    private record Cached(Lifecycle value,Instant at){}
    private final Supplier<Lifecycle> load;
    private final Clock clock;
    private Cached cached;
    @Autowired public MghpContextualRoleContributor(DataSource source,Clock clock){this(reader(source),clock);}
    MghpContextualRoleContributor(Supplier<Lifecycle> load,Clock clock){this.load=load;this.clock=clock;}
    private static Supplier<Lifecycle> reader(DataSource source){
        var jdbc=new JdbcTemplate(source);jdbc.setQueryTimeout(2);
        return ()->jdbc.queryForObject("""
            SELECT CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE trang_thai IN ('open','closed'))
              OR EXISTS(SELECT 1 FROM dbo.mghp_yeu_cau_bo_sung y
                JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id
                LEFT JOIN dbo.mghp_dot_xet d ON d.id=c.dot_xet_id
                WHERE y.trang_thai IN ('open','responded','expired') AND c.trang_thai IN ('planning','processing')
                  AND (c.dot_xet_id IS NULL OR d.trang_thai IN ('open','closed')))
              THEN 1 ELSE 0 END AS bit),
              CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE trang_thai='completed') THEN 1 ELSE 0 END AS bit)
            """,(r,n)->new Lifecycle(r.getBoolean(1),r.getBoolean(2)));
    }
    @Override public SubsystemCode subsystem(){return SubsystemCode.MGHP;}
    @Override public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity){
        if(identity==null||identity.studentId()==null)return List.of();
        var state=current();if(!state.active()&&!state.historical())return List.of();
        return List.of(new DynamicRolePresence(DynamicScope.CA_NHAN,DynamicRoleCode.SINH_VIEN,state.active()?AccessMode.ACTIVE:AccessMode.HISTORY_ONLY));
    }
    private synchronized Lifecycle current(){var now=clock.instant();if(cached==null||!now.isBefore(cached.at().plusSeconds(30)))cached=new Cached(load.get(),now);return cached.value();}
    public void invalidateAfterCommit(){
        if(TransactionSynchronizationManager.isSynchronizationActive())TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){@Override public void afterCommit(){invalidate();}});
        else invalidate();
    }
    private synchronized void invalidate(){cached=null;}
}
