package pbl6.ctsv.foundation.authz;

import java.io.StringReader;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.xml.sax.InputSource;
import static org.assertj.core.api.Assertions.*;

/** Unhinted parameterized queries; actual runtime XML, not estimated plans or string matching source SQL. */
class AuthzL2ExecutionPlanIT {
    @Test void allFourIndexesAreActuallySoughtWithParameterizedExistsAndFixtureRollsBack() throws Exception {
        var ds=AuthzTestDatabase.migrateFresh();
        var outside=new JdbcTemplate(ds);
        List<String> tables=List.of("RLDot","RLKhoaDot","RLLopDot","can_bo","sinh_vien","don_vi","lop_sinh_hoat","hoc_ky","RLBieuMau","RLXepLoai");
        var baseline=new LinkedHashMap<String,Long>();
        for(String table:tables) baseline.put(table,outside.queryForObject("SELECT COUNT(*) FROM dbo."+table,Long.class));
        Path directory=Path.of("target/authz-actual-plans"); Files.createDirectories(directory);
        try (var c=ds.getConnection()) {
            c.setAutoCommit(false); var sql=new JdbcTemplate(new SingleConnectionDataSource(c,true));
            try {
                String prefix="SYNTHETIC-AUTHZ-PLAN-"+UUID.randomUUID();
                long staff=sql.queryForObject("INSERT dbo.can_bo(ma_cb) OUTPUT inserted.id VALUES (?)",Long.class,prefix+"-target");
                long other=sql.queryForObject("INSERT dbo.can_bo(ma_cb) OUTPUT inserted.id VALUES (?)",Long.class,prefix+"-other");
                long student=sql.queryForObject("INSERT dbo.sinh_vien(mssv) OUTPUT inserted.id VALUES (?)",Long.class,prefix+"-target");
                long otherStudent=sql.queryForObject("INSERT dbo.sinh_vien(mssv) OUTPUT inserted.id VALUES (?)",Long.class,prefix+"-other");
                long form=sql.queryForObject("INSERT dbo.RLBieuMau(MaBieuMau,SoPhienBan,TenBieuMau,DiemToiDa) OUTPUT inserted.ID VALUES (?,1,N'Synthetic',100)",Long.class,prefix);
                sql.update("INSERT dbo.RLXepLoai(BieuMauID,DiemToiThieu,TenXepLoai) VALUES (?,0,N'Synthetic')",form);
                long semester=sql.queryForObject("INSERT dbo.hoc_ky(ma) OUTPUT inserted.id VALUES (?)",Long.class,prefix);
                sql.update("""
                    INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop,BatDauKhoa,KetThucKhoa)
                    VALUES (?,N'Synthetic',?,?,'2099-01-01','2099-02-01','2099-02-01','2099-03-01','2099-03-01','2099-04-01')
                    """,prefix,semester,form);
                long round=sql.queryForObject("SELECT ID FROM dbo.RLDot WHERE MaDot=?",Long.class,prefix);
                // Selective assignee among 4,000 roster rows; no RLPhieu or fake source checkpoints.
                sql.update("""
                    ;WITH n AS (SELECT TOP (4000) ROW_NUMBER() OVER(ORDER BY (SELECT NULL)) n FROM sys.all_objects a CROSS JOIN sys.all_objects b)
                    INSERT dbo.don_vi(ma) SELECT ?+CONVERT(nvarchar(10),n) FROM n
                    """,prefix);
                sql.update("""
                    INSERT dbo.RLKhoaDot(DotID,KhoaID,DaiDienKhoaID)
                    SELECT ?,id,CASE WHEN id=(SELECT MIN(id) FROM dbo.don_vi WHERE ma LIKE ?+'%') THEN ? ELSE ? END
                    FROM dbo.don_vi WHERE ma LIKE ?+'%'
                    """,round,prefix,staff,other,prefix);
                sql.update("""
                    INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) SELECT ma,id FROM dbo.don_vi WHERE ma LIKE ?+'%'
                    """,prefix);
                sql.update("""
                    INSERT dbo.RLLopDot(KhoaDotID,LopID,GVCNID,LopTruongID)
                    SELECT k.ID,l.id,CASE WHEN k.DaiDienKhoaID=? THEN ? ELSE ? END,
                      CASE WHEN k.DaiDienKhoaID=? THEN ? ELSE ? END
                    FROM dbo.RLKhoaDot k JOIN dbo.lop_sinh_hoat l ON l.khoa_quan_ly_id=k.KhoaID WHERE k.DotID=?
                    """,staff,staff,other,staff,student,otherStudent,round);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?",Integer.class,round)).isEqualTo(4000);
                actual(c,"khoa", "SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.RLKhoaDot k WHERE k.DaiDienKhoaID=? AND k.DaiDienKhoaID IS NOT NULL AND k.DotID=?) THEN 1 ELSE 0 END", new long[]{staff,round},"IX_RLKhoaDot_Authz_DaiDien",directory);
                actual(c,"gvcn", "SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE l.GVCNID=? AND l.GVCNID IS NOT NULL AND k.DotID=?) THEN 1 ELSE 0 END", new long[]{staff,round},"IX_RLLopDot_Authz_GVCN",directory);
                actual(c,"lop-truong", "SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE l.LopTruongID=? AND l.LopTruongID IS NOT NULL AND k.DotID=?) THEN 1 ELSE 0 END", new long[]{student,round},"IX_RLLopDot_Authz_LopTruong",directory);
                actual(c,"dot", "SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.RLDot d WHERE d.TrangThai=? AND d.ID>=?) THEN 1 ELSE 0 END", new long[]{0,round},"IX_RLDot_Authz_TrangThai",directory);
            } finally { c.rollback(); }
        }
        baseline.forEach((table,count) -> assertThat(outside.queryForObject("SELECT COUNT(*) FROM dbo."+table,Long.class)).as("rollback "+table).isEqualTo(count));
    }

    void actual(Connection c,String name,String query,long[] parameters,String index,Path directory) throws Exception {
        var plans=new ArrayList<String>(); boolean resultSeen=false;
        try(var setting=c.createStatement()) { setting.execute("SET STATISTICS XML ON"); }
        try(var s=c.prepareStatement(query)) {
            for(int i=0;i<parameters.length;i++) s.setLong(i+1,parameters[i]);
            boolean result=s.execute();
            while(true) {
                if(result) {
                    try(var r=s.getResultSet()) {
                        while(r.next()) {
                            String value=r.getString(1);
                            if(value!=null && value.contains("<ShowPlanXML")) plans.add(value);
                            else { assertThat(r.getInt(1)).as(name+" EXISTS result").isEqualTo(1); resultSeen=true; }
                        }
                    }
                } else if(s.getUpdateCount()==-1) break;
                result=s.getMoreResults();
            }
        } finally { try(var setting=c.createStatement()) { setting.execute("SET STATISTICS XML OFF"); } }
        assertThat(resultSeen).isTrue(); assertThat(plans).hasSize(1);
        String xml=plans.getFirst(); Files.writeString(directory.resolve(name+".sqlplan"),xml);
        var factory=DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,""); factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        var doc=factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        var xpath=XPathFactory.newInstance().newXPath();
        assertThat(Double.parseDouble(xpath.evaluate("count(//RunTimeCountersPerThread)",doc))).as(name+" actual runtime counters").isGreaterThan(0);
        assertThat(Double.parseDouble(xpath.evaluate("count(//RelOp[@PhysicalOp='Index Seek'][IndexScan/Object[@Index='["+index+"]']])",doc)))
                .as(name+" unhinted actual Index Seek on "+index).isGreaterThan(0);
        assertThat(Double.parseDouble(xpath.evaluate("count(//RelOp[@LogicalOp='Key Lookup' or @LogicalOp='RID Lookup'])",doc))).as(name+" covering access").isZero();
        System.out.println("ACTUAL PLAN: "+name+" -> Index Seek "+index+"; "+directory.resolve(name+".sqlplan"));
    }
}
