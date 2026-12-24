package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Persistence doubles: validates write whitelist/CAS and role evidence; no SQL-engine claims. */
class BaoCaoKhoaRepositoryTest {
    final EntityManager em=mock(EntityManager.class);final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final ShcnRecommendationAccess recommendations=mock(ShcnRecommendationAccess.class);
    final ObjectMapper json=new ObjectMapper();final BaoCaoKhoaRepository repo=new BaoCaoKhoaRepository(em,jdbc,json,mock(BienBanLopRepository.class),recommendations,mock(pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess.class));
    final OffsetDateTime now=OffsetDateTime.parse("2026-12-15T00:00:00Z");
    @BeforeEach void begin(){TransactionSynchronizationManager.setActualTransactionActive(true);}
    @AfterEach void end(){TransactionSynchronizationManager.clear();}

    @Test void canonicalSpecialistCanReadButCannotDraftWithoutFacultyDuty(){
        when(recommendations.allowed(31)).thenReturn(true);
        var actor=new FoundationAccess.Identity(31,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
        assertThat(repo.permissions(actor)).isEqualTo(new Permissions(true,false,true));
    }

    @ParameterizedTest @CsvSource({
        "shcn_thu_ky_khoa,shcn.baoCaoKhoa.prepare,false,false,true,false",
        "shcn_truong_khoa,shcn.baoCaoKhoa.prepare,false,false,false,false",
        "shcn_thu_ky_khoa,shcn.baoCaoKhoa.prepare,true,false,false,false",
        "shcn_thu_ky_khoa,shcn.baoCaoKhoa.read,false,true,false,false",
        "shcn_truong_khoa,shcn.baoCaoKhoa.read,false,false,false,false",
        "shcn_truong_khoa,shcn.baoCaoKhoa.read,true,false,false,false",
        "shcn_chuyen_vien,shcn.baoCaoKhoa.read,true,false,false,false",
        "shcn_chuyen_vien,shcn.baoCaoKhoa.prepare,true,false,false,false",
        "AUTH_ADMIN,shcn.baoCaoKhoa.read,true,false,false,false"})
    void BCK01_REPO_01_roleCapabilityAndScopeAllMatter(String role,String capability,boolean global,boolean read,boolean prepare,boolean specialist) throws Exception {
        var rs=mock(ResultSet.class);when(rs.getString(1)).thenReturn(role);when(rs.getString(2)).thenReturn(capability);when(rs.getBoolean(3)).thenReturn(global);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),any(Object[].class))).thenAnswer(i->{RowMapper<?> mapper=i.getArgument(1);return List.of(mapper.mapRow(rs,0));});
        var actor=new FoundationAccess.Identity(31,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
        assertThat(repo.permissions(actor)).isEqualTo(new Permissions(read,prepare,specialist));
    }
    @Test void BCK01_REPO_02_tickWritesOnlyFlagAndAuditMetadataWithSourceScope() {
        when(jdbc.update(anyString(),any(Object[].class))).thenReturn(1);
        repo.select(7,"CNTT",new Selection(501,false),31,now);
        var sql=org.mockito.ArgumentCaptor.forClass(String.class);var args=org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(),args.capture());
        String set=sql.getValue().split("SET ")[1].split("WHERE")[0];
        assertThat(set.replaceAll("\\s+","").split(",")).containsExactly("duoc_chon_gui_ctsv=?","ma_nguoi_cap_nhat=?","ngay_cap_nhat=?");
        assertThat(args.getValue()).containsExactly(false,"31",now,501L,7L,"CNTT");
        assertThat(sql.getValue()).contains("loai_ban_ghi='GOC'");verify(em).clear();verify(em,never()).remove(any());verify(em,never()).persist(any());
    }
    @Test void BCK01_REPO_03_contentAndTickTouchBothUseCasAndRejectZeroRows() {
        assertThatThrownBy(()->repo.update(90,new byte[8],MucIi.empty(),now)).isInstanceOfSatisfying(BaoCaoKhoaFailure.class,e->assertThat(e.code()).isEqualTo("VERSION_CONFLICT"));
        assertThatThrownBy(()->repo.touch(90,new byte[8],now)).isInstanceOfSatisfying(BaoCaoKhoaFailure.class,e->assertThat(e.code()).isEqualTo("VERSION_CONFLICT"));
        var sql=org.mockito.ArgumentCaptor.forClass(String.class);verify(jdbc,times(2)).update(sql.capture(),any(Object[].class));
        assertThat(sql.getAllValues()).allSatisfy(s->assertThat(s).contains("phien_ban_ghi=?","trang_thai='DANG_SOAN'").doesNotContain("muc_i_tong_hop="));
    }
    @Test void BCK01_REPO_04_outOfScopeOriginalHasNoWriteSuccess() {
        assertThatThrownBy(()->repo.select(7,"CNTT",new Selection(999,true),31,now)).isInstanceOfSatisfying(BaoCaoKhoaFailure.class,e->assertThat(e.status()).isEqualTo(404));
    }
    @Test void BCK01_REPO_05_factoryCreatesOnlyDraftAndKeepsHeadUnset() {
        doAnswer(i->{ReflectionTestUtils.setField(i.getArgument(0,Object.class),"id",90L);return null;}).when(em).persist(any());
        repo.create(new Context(7,"DA_PHAT_HANH","Đợt","2610","HK I","2026-2027","CNTT","CNTT",1),"CB31",json.createObjectNode().put("tongSoLop",2),now);
        var capture=org.mockito.ArgumentCaptor.forClass(BaoCaoKhoa.class);verify(em).persist(capture.capture());
        var row=capture.getValue();assertThat(row.getMaThuKyKhoa()).isEqualTo("CB31");assertThat(row.getMaTruongKhoa()).isNull();
        assertThat(row.getTrangThai()).isEqualTo("DANG_SOAN");assertThat(repo.object(row.getMucIiNoiDung()).size()).isEqualTo(6);assertThat(row.getMaHoSoTaiLieu()).isNull();
    }
    @Test void BCK01_REPO_06_requiresLocalTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThatThrownBy(()->repo.audit(31,90,"synthetic")).isInstanceOf(IllegalStateException.class);verifyNoInteractions(jdbc);
    }
    @Test void BCK_UPDATE_forwardingUpdatesOnlyOriginalFlagsForCompletedMinutesInTheExactRoundAndFaculty() {
        repo.forwardAllOriginals(7,"CNTT",31,now);
        var sql=org.mockito.ArgumentCaptor.forClass(String.class);var args=org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(),args.capture());assertThat(args.getValue()).containsExactly("31",now,7L,"CNTT");
        assertThat(sql.getValue()).contains("k.loai_ban_ghi='GOC'","b.trang_thai='HOAN_TAT'","b.id=k.ma_bien_ban","b.ma_dot=k.ma_dot","b.ma_khoa=k.ma_khoa","k.ma_dot=?","k.ma_khoa=?","k.duoc_chon_gui_ctsv=0");
        String set=sql.getValue().split("SET ")[1].split("FROM")[0];assertThat(set.replaceAll("\\s+","").split(",")).containsExactly("duoc_chon_gui_ctsv=1","ma_nguoi_cap_nhat=?","ngay_cap_nhat=?");
        verify(em).flush();verify(em).clear();verify(em,never()).persist(any());verify(em,never()).remove(any());
    }
    @Test void BCK_UPDATE_contextMapsTheSameSemesterRoundOrdinal() throws Exception {
        var rs=mock(ResultSet.class);when(rs.getLong(1)).thenReturn(7L);when(rs.getInt(9)).thenReturn(3);
        when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Context>>any(),any(Object[].class))).thenAnswer(i->{RowMapper<Context> mapper=i.getArgument(1);return List.of(mapper.mapRow(rs,0));});
        assertThat(repo.context(5,7,"CNTT").lanSinhHoatMacDinh()).isEqualTo(3);
        verify(jdbc).query(argThat(sql->sql.contains("COUNT(*)")&&sql.contains("d2.ma_hoc_ky=d.ma_hoc_ky")&&sql.contains("d2.id<=d.id")),any(RowMapper.class),eq(5L),eq("CNTT"),eq(5L),eq(7L));
    }
    @Test void BCK4_contextsWithoutFacultyOrGlobalReadCannotQueryAnyRows(){
        assertThat(repo.contexts(5,Set.of(),false)).isEmpty();verifyNoInteractions(jdbc);
    }
    @Test void BCK4_contextsBindSourceScopeAndRestrictGlobalReadersToCompletedReports(){
        repo.contexts(5,Set.of("CNTT"),true);
        verify(jdbc).query(argThat(sql->sql.contains("d.trang_thai='DA_PHAT_HANH'")&&sql.contains("OPENJSON(?)")&&sql.contains("b.trang_thai='HOAN_TAT_DA_GUI_CTSV'")&&!sql.contains("muc_i_tong_hop")&&!sql.contains("noi_dung")),any(RowMapper.class),eq(5L),eq(5L),eq("[\"CNTT\"]"),eq(true));
    }
}
