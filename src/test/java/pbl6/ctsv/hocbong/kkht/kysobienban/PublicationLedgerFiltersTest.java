package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository;
import pbl6.ctsv.hocbong.sponsorship.publication.PublicationRepository;
import static org.assertj.core.api.Assertions.*;

/** Read predicates with JDBC doubles; contains no connection or migration. */
class PublicationLedgerFiltersTest {
    static class Queries extends JdbcTemplate {
        final List<String> sql=new ArrayList<>();final List<List<Object>> args=new ArrayList<>();
        void record(String s,Object[] a){sql.add(s);args.add(Arrays.asList(a));}
        @Override public Map<String,Object> queryForMap(String s,Object... a){record(s,a);return Map.of("publications",0L,"recipients",0L,"total",BigDecimal.ZERO);}
        @Override public <T> T queryForObject(String s,Class<T> type,Object... a){record(s,a);return type.cast(0L);}
        @Override public <T> List<T> query(String s,RowMapper<T> mapper,Object... a){record(s,a);return List.of();}
    }
    @BeforeEach void begin(){TransactionSynchronizationManager.setActualTransactionActive(true);}
    @AfterEach void end(){TransactionSynchronizationManager.setActualTransactionActive(false);}
    @Test void ownResultsUseTwoStatementsEvenForManySignedLists(){
        for(int size:List.of(1,20,50)){
            var q=new Queries(){
                @Override public <T> T queryForObject(String sql,Class<T> type,Object...args){
                    record(sql,args);return type.cast(100L);
                }
                @Override public <T> List<T> query(String sql,RowMapper<T> mapper,Object...args){
                    record(sql,args);
                    if(this.sql.size()>2)throw new AssertionError("Nested publication read");
                    var rows=new ArrayList<T>();
                    try{
                        var r=org.mockito.Mockito.mock(java.sql.ResultSet.class);
                        org.mockito.Mockito.when(r.getObject("cong_bo_luc",OffsetDateTime.class)).thenReturn(OffsetDateTime.parse("2026-12-26T00:00:00Z"));
                        org.mockito.Mockito.when(r.getBigDecimal(org.mockito.Mockito.anyString())).thenReturn(BigDecimal.TEN);
                        org.mockito.Mockito.when(r.getString("file_id")).thenReturn("9007199254740993");
                        for(int i=0;i<size;i++)rows.add(mapper.mapRow(r,i));
                    }catch(java.sql.SQLException e){throw new AssertionError(e);}
                    return rows;
                }
            };
            var page=new PublicationRepository(q,null,null).own(501,1,size);
            assertThat(page.items()).hasSize(size).allMatch(item->item.publication().file().id().equals("9007199254740993"));
            assertThat(q.sql).hasSize(2).allMatch(sql->sql.contains("k.sinh_vien_id=?")&&sql.contains("a.sinh_vien_id=k.sinh_vien_id"));
            assertThat(q.args.get(1)).containsExactly(501L,size,size);
            assertThat(q.sql.get(1)).contains("p.tep_danh_sach_id","l.ghi_nhan_luc<=@asOf","l.xac_nhan_luc<=@asOf");
        }
    }
    @Test void reportSummaryAndPageSearchOnlyPublishedSnapshotTitles(){
        var q=new Queries();var r=new PublicationRepository(q,null,null).report("2026-2027",null,"NITORI %",1,20);
        assertThat(r.totalElements()).isZero();assertThat(q.sql).hasSize(2);
        for(String sql:q.sql)assertThat(sql).contains("p.thong_bao_tt_id IS NOT NULL","p.nam_hoc_tt=?","CHARINDEX(?,p.tieu_de_tt").doesNotContain("JOIN dbo.hbtt_thong_bao");
        assertThat(q.args.get(0)).containsExactly("2026-2027","NITORI %");
        assertThat(q.args.get(1)).containsExactly("2026-2027","NITORI %",20,20);
    }
    @Test void ledgerCountAndPageShareEntryTypeAndAsOfFence(){
        for(String type:List.of("grant","adjustment")){
            var q=new Queries();var now=OffsetDateTime.parse("2026-12-26T00:00:00Z");
            var r=new AwardLedgerRepository(q).book("1022","2026-2027",type,2,20,now);
            assertThat(r.totalElements()).isZero();
            for(String sql:q.sql)assertThat(sql).contains("trang_thai_xac_nhan='DA_XAC_NHAN'","l.ghi_nhan_luc<=? AND l.xac_nhan_luc<=?","l.ban_ghi_dieu_chinh_cho_id IS "+(type.equals("grant")?"NULL":"NOT NULL"));
            assertThat(q.sql.get(1)).doesNotContain("l.*");
            assertThat(q.args.get(0)).containsExactly(now,now,"2026-2027","1022","1022");
            assertThat(q.args.get(1)).containsExactly(now,now,"2026-2027","1022","1022",40,20);
        }
    }
}
