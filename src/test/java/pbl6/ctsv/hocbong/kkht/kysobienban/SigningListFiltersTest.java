package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.sponsorship.council.SponsoredSigningRepository;
import pbl6.ctsv.hocbong.web.HocBongListFilters;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** SQL construction and authorization scopes only; never opens a database. */
class SigningListFiltersTest {
    static class RecordingJdbc extends JdbcTemplate {
        final List<String> sql=new ArrayList<>(); final List<List<Object>> args=new ArrayList<>();
        void record(String query,Object[] values){sql.add(query);args.add(Arrays.asList(values));}
        @Override public <T> List<T> queryForList(String query,Class<T> type,Object... values){
            record(query,values);
            return query.startsWith("SELECT DISTINCT")?List.of(type.cast(1L),type.cast(2L)):List.of();
        }
        @Override public <T> T queryForObject(String query,Class<T> type,Object... values){record(query,values);return type.cast(0L);}
    }
    @BeforeEach void begin(){TransactionSynchronizationManager.setActualTransactionActive(true);}
    @AfterEach void end(){TransactionSynchronizationManager.setActualTransactionActive(false);}

    @Test void validatesFiltersWithoutInventingBusinessStates(){
        assertThat(new SigningListQuery(5000,20,"2026-2027","completed").filtered()).isTrue();
        for(String year:List.of("2026","2026-2028","0000-0001"," 2026-2027"))
            assertThatThrownBy(()->HocBongListFilters.year(year)).hasMessage("VALIDATION_ERROR");
        assertThatThrownBy(()->new SigningListQuery(0,20,null,"published")).hasMessage("VALIDATION_ERROR");
        assertThatThrownBy(()->new SigningListQuery(5001,20,null,null)).hasMessage("VALIDATION_ERROR");
        assertThat(HocBongListFilters.search("  NITORI  ")).isEqualTo("NITORI");
        assertThat(HocBongListFilters.search("  ")).isNull();
        assertThatThrownBy(()->HocBongListFilters.search("x".repeat(201))).hasMessage("VALIDATION_ERROR");
        assertThat(HocBongListFilters.entryType("adjustment")).isEqualTo("adjustment");
        assertThatThrownBy(()->HocBongListFilters.entryType("pending")).hasMessage("VALIDATION_ERROR");
    }
    @ParameterizedTest @EnumSource(KyHoSoPlan.class)
    void pageAndCountShareYearStateAndAuthorizedDossierScope(KyHoSoPlan plan){
        var jdbc=new RecordingJdbc();var semesters=mock(HocKyHeThongService.class);
        when(semesters.doc(1L)).thenReturn(new HocKyHeThongDtos.HocKy("1","2510","HKI","2025-2026",1,null,null,true,null));
        when(semesters.doc(2L)).thenReturn(new HocKyHeThongDtos.HocKy("2","2610","HKI","2026-2027",1,null,null,true,null));
        KyBienBanRepository repo=plan.sponsored()?new SponsoredSigningRepository(null,jdbc,plan,null):new KyBienBanRepository(null,jdbc,plan,semesters);
        var result=repo.readFiltered(new KyBienBanAccess.Actor(71L,81L,null,null),new SigningListQuery(2,20,"2026-2027","stopped"));
        assertThat(result.total()).isZero();
        int count=jdbc.sql.size()-2,page=count+1;String countSql=jdbc.sql.get(count),pageSql=jdbc.sql.get(page);
        assertThat(countSql).contains("nguoi_", "OUTER APPLY", "a.ma_loi IS NOT NULL THEN 'stopped'", "q.phien_ban_adapter=?");
        assertThat(countSql).doesNotContain("UPDATE ","INSERT ");
        String selection=countSql.substring("SELECT COUNT_BIG(*) FROM (".length(),countSql.length()-") filtered".length());
        assertThat(pageSql).isEqualTo("SELECT id FROM ("+selection+") filtered ORDER BY id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY");
        var pageArgs=new ArrayList<>(jdbc.args.get(count));pageArgs.add(40);pageArgs.add(20);
        assertThat(jdbc.args.get(page)).containsExactlyElementsOf(pageArgs);
        assertThat(jdbc.args.get(count)).endsWith(plan.adapter,plan.adapter,"stopped").contains(71L);
        if(plan.sponsored())assertThat(countSql).contains("n.nam_hoc=?");
        else {assertThat(countSql).contains("d.hoc_ky_foundation_id IN(?)");assertThat(jdbc.args.get(count)).contains(2L);verify(semesters).doc(1L);verify(semesters).doc(2L);}
    }
    @Test void filteredReadsStillRequireCallerTransaction(){
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThatThrownBy(()->new KyBienBanRepository(null,new RecordingJdbc()).readFiltered(new KyBienBanAccess.Actor(1L,2L,null,null),new SigningListQuery(0,20,null,"waiting"))).isInstanceOf(IllegalStateException.class);
    }
}
