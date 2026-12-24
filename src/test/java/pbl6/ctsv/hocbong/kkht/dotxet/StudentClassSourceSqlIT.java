package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.repository.StudentClassRepository;
import static org.assertj.core.api.Assertions.*;

class StudentClassSourceSqlIT {
    @Test void resolvesCurrentClassByForeignKeyAndDoesNotInventMissingClasses()throws Exception {
        var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);var j=new JdbcTemplate(ds);var source=new StudentClassRepository(j);
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.executeWithoutResult(status->{status.setRollbackOnly();
            String key="SYN-HB-CLASS-"+UUID.randomUUID();
            long group=j.queryForObject("INSERT dbo.lop_sinh_hoat(ma,ten) OUTPUT inserted.id VALUES(?,N'23T_DT1')",Long.class,key);
            long a=j.queryForObject("INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) OUTPUT inserted.id VALUES(?,?)",Long.class,key,group);
            long b=j.queryForObject("INSERT dbo.sinh_vien(mssv) OUTPUT inserted.id VALUES(?)",Long.class,key+"-EMPTY");
            assertThat(source.labels(List.of(a,b))).containsEntry(a,"23T_DT1").doesNotContainKey(b);
            j.update("UPDATE dbo.lop_sinh_hoat SET ten=NULL WHERE id=?",group);
            assertThat(source.labels(List.of(a))).containsEntry(a,key);
            j.update("UPDATE dbo.sinh_vien SET lop_hien_tai_id=NULL WHERE id=?",a);
            assertThat(source.labels(List.of(a))).isEmpty();
            assertThatThrownBy(()->source.labels(List.of(-1L))).isInstanceOf(IllegalArgumentException.class);
        });
        assertThatThrownBy(()->source.labels(List.of(1L))).isInstanceOf(IllegalStateException.class);
    }
}
