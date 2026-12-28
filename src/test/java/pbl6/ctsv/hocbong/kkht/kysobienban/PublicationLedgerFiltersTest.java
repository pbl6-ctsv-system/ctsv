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
    @Test void publicationBatchesOnlyGrantedRowsAndPreservesLedgerKeys(){
        var q=new Queries(){
            final List<Integer> sizes=new ArrayList<>();
            final List<Object[]> ledger=new ArrayList<>();
            @Override public int update(String sql,Object... args){
                assertThat(sql).contains("INSERT dbo.hb_cong_bo(");
                return 1;
            }
            @Override public int[] batchUpdate(String sql,List<Object[]> batch){
                assertThat(sql).contains("INSERT dbo.hbtt_hoc_bong_da_nhan(");
                sizes.add(batch.size());
                ledger.addAll(batch);
                return new int[batch.size()];
            }
        };
        var awards=new ArrayList<PublicationRepository.Award>();
        for(int i=1;i<=402;i++)awards.add(new PublicationRepository.Award(i,i,"SYN"+i,
            i==200?"KHONG_CAP":"CAP",BigDecimal.TEN,"SYN","2026-2027","10","DA_NOP"));
        var file=new KyBienBanDtos.File("77","SYN.pdf","hash");
        var source=new PublicationRepository.Source(2,8L,1,"SYN","2026-2027",true,true,true,10L,file,"v",awards);
        var now=OffsetDateTime.parse("2026-12-31T18:00:00Z");
        new PublicationRepository(q,null,null).insert(source,3,UUID.randomUUID(),"hash",now);
        assertThat(q.sizes).containsExactly(200,200,1);
        assertThat(q.ledger).hasSize(401);
        for(int i=0;i<401;i++){
            int id=i<199?i+1:i+2;
            assertThat(q.ledger.get(i)).containsExactly("SYN"+id,"2026-2027",2L,"SYN",BigDecimal.TEN,
                java.time.LocalDate.of(2027,1,1),String.valueOf(id),77L,3L,now,now);
        }
    }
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
