package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.entity.*;
import pbl6.ctsv.foundation.sync.*;
import static org.assertj.core.api.Assertions.*;

/** REAL SQL and production durable consumer/target. JSON envelopes are SYNTHETIC; no claim of SIS provider/CT runtime. */
@SpringBootTest(properties={"spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration","spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false"})
@Import(JpaSyncCompatibilityIT.Database.class)
class JpaSyncCompatibilityIT {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Database {
        @org.springframework.context.annotation.Bean
        DataSource syncSource() throws Exception {
            return Boolean.getBoolean("sync.test.enabled")
                    ? SyncTargetTestDatabase.ensureLatestSchema() : RefactorDatabase.source();
        }
    }
    @Autowired DataSource ds;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager tx;
    private static final ObjectMapper JSON=new ObjectMapper();
    long source() { return new TransactionTemplate(tx).execute(s->{var e=new HeThongNgoai();e.setMa("SYNTHETIC-JPA-SYNC-"+UUID.randomUUID());em.persist(e);em.flush();return e.getId();}); }
    ObjectNode data(String resource) {
        var node=JSON.createObjectNode();
        for(var f:SyncResourceRegistry.entry(resource).fields())if(!f.json().equals("source_id"))node.putNull(f.json());
        return node;
    }
    ObjectNode item(long id,JsonNode data,Long version) {
        var n=JSON.createObjectNode().put("source_id",Long.toString(id)).put("operation",data==null?"delete":"upsert");
        if(version==null)n.putNull("change_version");else n.put("change_version",version.toString());
        if(data==null)n.putNull("data");else n.set("data",data);return n;
    }
    ObjectNode page(UUID epoch,Long lower,long upper,JsonNode...items) {
        var n=JSON.createObjectNode().put("mode",lower==null?"full":"incremental").put("source_epoch",epoch.toString()).put("export_id",UUID.randomUUID().toString());
        if(lower==null)n.putNull("from_version");else n.put("from_version",lower.toString());
        n.put("to_version",Long.toString(upper)).put("as_of","2026-11-13T01:00:00Z").putNull("next_cursor");n.set("items",JSON.valueToTree(items));return n;
    }
    void apply(DurableSyncStore store,long source,String resource,ObjectNode page) throws Exception {
        try(var lease=store.acquire(source,resource)) { var run=store.beginRun(lease,page);assertThat(store.page(lease,run,1,null,page,new JdbcFoundationTarget(resource)).complete()).isTrue(); }
    }
    DurableSyncStore store() { return new DurableSyncStore(ds, Boolean.getBoolean("sync.test.enabled")
            ? SyncTargetTestDatabase.DATABASE_NAME : RefactorDatabase.NAME, "DEV2022"); }
    long local(String table,long source,long external) { return jdbc.queryForObject("SELECT id FROM dbo."+table+" WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?",Long.class,source,Long.toString(external)); }
    @Test void fullIncrementalAndDeleteKeepCalendarLocalFieldsAndIdentity() throws Exception {
        long source=source();var epoch=UUID.randomUUID();var payload=data("plans").put("code","JPA-HK-"+source).put("name","SYNTHETIC raw semester");
        apply(store(),source,"plans",page(epoch,null,10,item(91001,payload,null)));long id=local("hoc_ky",source,91001);
        new TransactionTemplate(tx).executeWithoutResult(s->{var h=em.find(HocKy.class,id);h.setCanCuXacMinhMoc("SYNTHETIC local evidence");h.setNgayBatDau(java.time.LocalDate.of(2026,9,1));});
        apply(store(),source,"plans",page(epoch,10L,11,item(91001,payload.deepCopy().put("name","Changed source"),11L)));
        new TransactionTemplate(tx).executeWithoutResult(s->{var h=em.find(HocKy.class,id);assertThat(h.getTen()).isEqualTo("Changed source");assertThat(h.getCanCuXacMinhMoc()).isEqualTo("SYNTHETIC local evidence");assertThat(h.getNgayBatDau()).isEqualTo(java.time.LocalDate.of(2026,9,1));});
        apply(store(),source,"plans",page(epoch,11L,12,item(91001,null,12L)));
        assertThat(local("hoc_ky",source,91001)).isEqualTo(id).isNotEqualTo(91001);
        new TransactionTemplate(tx).executeWithoutResult(s->assertThat(em.find(HocKy.class,id).getDangHienDienNguon()).isFalse());
        try(var lease=store().acquire(source,"plans")){assertThat(store().checkpoint(lease).version()).isEqualTo(12);}
    }
    @Test void foreignKeyMappingAndFailedPagePreserveCheckpoint() throws Exception {
        long source=source();var epoch=UUID.randomUUID();
        var unit=data("units").put("unit_code","JPA-DV-"+source).put("unit_name","Khoa CNTT")
                .put("updated_at","2026-11-13T01:00:00Z").put("is_active",true);
        apply(store(),source,"units",page(epoch,null,20,item(92000,unit,null)));
        apply(store(),source,"plans",page(epoch,null,20));
        var parent=data("national-majors").put("code","JPA-QG-"+source);
        apply(store(),source,"national-majors",page(epoch,null,20,item(92001,parent,null)));
        var child=data("programs").put("code","JPA-CT-"+source).put("national_major_source_id","92001")
                .put("management_unit_source_id","92000");
        apply(store(),source,"programs",page(epoch,null,20,item(92002,child,null)));
        long unitId=local("don_vi",source,92000),parentId=local("nganh_quoc_gia",source,92001),childId=local("chuong_trinh_dao_tao",source,92002);
        new TransactionTemplate(tx).executeWithoutResult(s->{
            var p=em.find(ChuongTrinhDaoTao.class,childId);
            assertThat(p.getNganhQuocGia().getId()).isEqualTo(parentId);
            assertThat(p.getKhoaQuanLy().getId()).isEqualTo(unitId);
        });
        var bad=child.deepCopy().put("national_major_source_id","92999");
        assertThatThrownBy(()->apply(store(),source,"programs",page(epoch,20L,21,item(92003,child.deepCopy().put("code","GOOD-FIRST-"+source),21L),item(92004,bad,21L)))).hasMessageContaining("FK_MAPPING_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IN('92003','92004')",Integer.class,source)).isZero();
        try(var lease=store().acquire(source,"programs")){assertThat(store().checkpoint(lease).version()).isEqualTo(20);}

        var plan=data("plans").put("code","JPA-HK-"+source).put("name","HK1");
        apply(store(),source,"plans",page(epoch,20L,22,item(92010,plan,22L)));
        var staff=data("staff").put("staff_code","JPA-CB-"+source).put("unit_source_id","92000").put("full_name","GV");
        apply(store(),source,"staff",page(epoch,null,22,item(92011,staff,null)));
        var course=data("courses").put("course_code","JPA-HP-"+source).put("course_name","HP");
        apply(store(),source,"courses",page(epoch,null,22,item(92012,course,null)));
        var section=data("course-sections").put("course_class_code","10200012510.JPA")
                .put("course_class_name","LHP JPA").put("plan_source_id","92010")
                .put("staff_source_id","92011").put("course_source_id","92012")
                .put("updated_at","2026-11-13T01:00:00Z");
        apply(store(),source,"course-sections",page(epoch,null,22,item(92013,section,null)));
        long planLocal=local("hoc_ky",source,92010),staffLocal=local("can_bo",source,92011),
                courseLocal=local("hoc_phan",source,92012),sectionLocal=local("lop_hoc_phan",source,92013);
        new TransactionTemplate(tx).executeWithoutResult(s->{
            var lhp=em.find(LopHocPhan.class,sectionLocal);
            assertThat(lhp).isNotNull();
            assertThat(lhp.getMaLopHocPhan()).isEqualTo("10200012510.JPA");
            assertThat(lhp.getNgayCapNhatNguon()).isEqualTo(java.time.OffsetDateTime.parse("2026-11-13T01:00:00Z"));
            assertThat(lhp.getHocKy().getId()).isEqualTo(planLocal);
            assertThat(lhp.getCanBo().getId()).isEqualTo(staffLocal);
            assertThat(lhp.getHocPhan().getId()).isEqualTo(courseLocal);
        });
    }
}
