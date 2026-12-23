package pbl6.ctsv.mghp.application;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.service.evidence.EvidenceContextService;
import static org.junit.jupiter.api.Assertions.*;


@EnabledIfSystemProperty(named="el.test.enabled",matches="true")
class EvidenceLifecycleSchemaIT {
    @Test void lifecycleRelationsAndGuardsExistWithoutReplacingLegacyData()throws Exception {
        var db=EvidenceLifecycleDatabase.migrate();var q=new JdbcTemplate(db);
        for(var name:java.util.List.of("mghp_loai_minh_chung","mghp_ngu_canh_cap_nhat_minh_chung","mghp_nghia_vu_minh_chung",
            "mghp_phien_ban_noi_dung_bo_sung","mghp_muc_phien_ban_bo_sung","mghp_xac_nhan_minh_chung",
            "mghp_can_cu_xac_nhan_minh_chung","mghp_nguon_chot_dot","mghp_thanh_phan_nguon_chot"))
            assertEquals(1,q.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE name=?",Integer.class,name),name);
        assertEquals(1,q.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE name='uq_mghp_supplement_active_root' AND has_filter=1",Integer.class));
        assertEquals(1,q.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE name='fk_el_basis_check_document'",Integer.class));
        assertEquals(0,q.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE name LIKE 'tr_el_%' AND is_disabled=1",Integer.class));
    }
    @Test void stableDocumentTypeUsesTheSameUnicodeLineageKeyInJavaAndSql()throws Exception {
        var q=new JdbcTemplate(EvidenceLifecycleDatabase.source());String group="G:nghèo",paper="X:giấy",policy="1";
        var key=q.queryForObject("SELECT N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',?,N':',DATALENGTH(CONVERT(nvarchar(128),?))/2,N':',?,N':',DATALENGTH(CONVERT(nvarchar(128),?))/2,N':',?))),2))",String.class,policy,group,group,paper,paper);
        assertEquals(EvidenceContextService.typeKey(policy,group,paper),key);
    }
}
