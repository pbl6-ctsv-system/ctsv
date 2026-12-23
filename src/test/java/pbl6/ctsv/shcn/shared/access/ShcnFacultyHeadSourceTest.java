package pbl6.ctsv.shcn.shared.access;
import java.util.*;
import java.sql.ResultSet;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.StaffReferenceSource.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ShcnFacultyHeadSourceTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);final FoundationSyncReadPort gate=mock(FoundationSyncReadPort.class);final StaffReferenceSource staff=mock(StaffReferenceSource.class);
 final FoundationSyncReadPort.VerifiedSourceContext source=new FoundationSyncReadPort.VerifiedSourceContext(5,UUID.randomUUID(),null);
 final ShcnFacultyHeadSource reader=new ShcnFacultyHeadSource(jdbc,gate,staff,"SIS");
 @BeforeEach void setup()throws Exception{
  when(gate.acquireVerifiedSnapshotGate(Set.of("staff","units"))).thenReturn(source);
  var candidate=mock(ResultSet.class);when(candidate.getLong(1)).thenReturn(13L);when(candidate.getLong(2)).thenReturn(9L);
  var unit=mock(ResultSet.class);when(unit.getLong(1)).thenReturn(9L);when(unit.getString(2)).thenReturn("CNTT");when(unit.getString(3)).thenReturn("CNTT");
  when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Object>>any(),any(Object[].class))).thenAnswer(a->{RowMapper<?> mapper=a.getArgument(1);return List.of(mapper.mapRow(((String)a.getArgument(0)).contains("SELECT c.id")?candidate:unit,0));});
 }
 Staff person(long id,Long user,boolean present,String group){return new Staff(id,"CB13","Synthetic",user,9L,FacultyPosition.TRUONG_KHOA,present,group);}
 @Test void currentServingFacultyHeadUsesOnlyVerifiedSourceAndExactUnit(){when(staff.findServingStaff(source,Set.of(9L),Set.of(FacultyPosition.TRUONG_KHOA))).thenReturn(List.of(person(13,7L,true,"199")));assertThat(reader.resolve(7)).containsExactly(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT"));var order=inOrder(gate,jdbc,staff);order.verify(gate).acquireVerifiedSnapshotGate(Set.of("staff","units"));order.verify(jdbc).query(anyString(),any(RowMapper.class),eq("SIS"),eq(5L),eq(7L));order.verify(staff).findServingStaff(source,Set.of(9L),Set.of(FacultyPosition.TRUONG_KHOA));}
 @Test void absentOrRetiredHeadIsNotReturnedByServingSource(){assertThat(reader.resolve(7)).isEmpty();}
 @Test void colleagueOrNonFacultyUnitCannotBorrowHeadPosition(){for(var person:List.of(person(14,7L,true,"199"),person(13,99L,true,"199"),person(13,7L,false,"199"),person(13,7L,true,"990"))){when(staff.findServingStaff(source,Set.of(9L),Set.of(FacultyPosition.TRUONG_KHOA))).thenReturn(List.of(person));assertThat(reader.resolve(7)).isEmpty();}}
 @Test void ambiguousHeadsFailClosed(){when(staff.findServingStaff(source,Set.of(9L),Set.of(FacultyPosition.TRUONG_KHOA))).thenReturn(List.of(person(13,7L,true,"199"),person(14,8L,true,"199")));assertThatThrownBy(()->reader.resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);}
 @Test void unverifiedSnapshotStopsBeforeStaffQueries(){when(gate.acquireVerifiedSnapshotGate(any())).thenThrow(new FoundationSyncReadPort.ReadUnavailable("SYNC_BASELINE_REQUIRED","synthetic"));assertThatThrownBy(()->reader.resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(jdbc,staff);}
}
