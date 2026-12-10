package pbl6.ctsv.shcn.dotsinhhoat;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.service.DotService.Action;

class DotAudienceServiceTest {
    final DotServiceTest f=new DotServiceTest();
    final List<DoiTuong> groups=List.of(new DoiTuong("KHOA_HOC","2023","ONLINE",LocalDate.of(2026,12,1),LocalDate.of(2026,12,7)));
    @BeforeEach void setup(){f.setup();}
    CauHinh input(List<DoiTuong> g){var i=f.input;return new CauHinh(i.maHocKy(),i.tenDot(),11,12,g);}
    @Test void createValidatesAudienceBeforeAnyWriteAndReturnsStoredGroups(){
        var c=input(groups);when(f.repository.create(eq(c),eq(4L),any(),any())).thenReturn(f.root());when(f.repository.audiences(7)).thenReturn(groups);
        var saved=f.service.execute(f.principal,Action.PREPARE,a->f.service.create(a,c));
        assertEquals(groups,saved.value().doiTuongApDung());var order=inOrder(f.reference,f.repository);
        order.verify(f.reference).requireAudiences("0010",groups);order.verify(f.repository).create(eq(c),eq(4L),any(),any());order.verify(f.repository).synchronize(eq(7L),eq(groups),any(),any(),any());
        assertEquals(1,f.manager.commits);
    }
    @Test void invalidRosterCannotLeaveOrphanDraft(){
        doThrow(DotFailure.invalid("doiTuongApDung")).when(f.reference).requireAudiences("0010",groups);
        assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.create(a,input(groups))));verify(f.repository,never()).create(any(),anyLong(),any(),any());assertEquals(1,f.manager.rollbacks);
    }
    @Test void omittedArrayPreservesExistingGroups(){
        var omitted=new CauHinh(null,f.input.tenDot(),11,12,null);
        when(f.repository.find(7,true)).thenReturn(f.root());when(f.repository.audiences(7)).thenReturn(groups);when(f.repository.update(eq(7L),any(),any(),any())).thenReturn(f.root());
        var saved=f.service.execute(f.principal,Action.PREPARE,a->f.service.update(a,7,new SuaDot(f.token,omitted)));
        assertEquals(groups,saved.value().doiTuongApDung());verify(f.repository,never()).synchronize(anyLong(),any(),any(),any(),any());verify(f.reference,never()).requireAudiences(any(),any());
    }
    @Test void explicitEmptyArrayIsRejectedWithoutErasingGroups(){
        var c=new CauHinh(null,null,null,null,List.of());when(f.repository.find(7,true)).thenReturn(f.root());when(f.repository.audiences(7)).thenReturn(groups);
        assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.update(a,7,new SuaDot(f.token,c))));
        verify(f.repository,never()).synchronize(anyLong(),any(),any(),any(),any());verify(f.repository,never()).update(anyLong(),any(),any(),any());
    }
    @Test void semesterChangeIsRejectedBeforeReusingRoster(){
        var c=new CauHinh("0020",f.input.tenDot(),11,12,null);
        when(f.repository.find(7,true)).thenReturn(f.root());when(f.repository.audiences(7)).thenReturn(groups);doThrow(DotFailure.invalid("doiTuongApDung")).when(f.reference).requireAudiences("0020",groups);
        assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.update(a,7,new SuaDot(f.token,c))));verify(f.repository,never()).update(anyLong(),any(),any(),any());
    }
    @Test void staleVersionCannotReplaceChildren(){
        when(f.repository.find(7,true)).thenReturn(f.root());
        assertEquals("VERSION_CONFLICT",assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.update(a,7,new SuaDot(new byte[8],input(groups))))).code());
        verify(f.repository,never()).synchronize(anyLong(),any(),any(),any(),any());verify(f.reference,never()).requireAudiences(any(),any());
    }
    @Test void childWriteFailureRollsBackWholeOperationAndDoesNotAuditSuccess(){
        var c=input(groups);when(f.repository.create(eq(c),eq(4L),any(),any())).thenReturn(f.root());doThrow(new IllegalStateException("synthetic child failure")).when(f.repository).synchronize(anyLong(),any(),any(),any(),any());
        assertThrows(IllegalStateException.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.create(a,c)));assertEquals(1,f.manager.rollbacks);assertEquals(0,f.manager.commits);verify(f.repository,never()).audit(anyLong(),any(),anyLong());
    }
    @Test void revokedPermissionBlocksAudienceWrites(){
        when(f.reference.permissions(f.identity)).thenReturn(new Quyen(true,false,true));assertEquals("FORBIDDEN",assertThrows(DotFailure.class,()->f.service.execute(f.principal,Action.PREPARE,a->f.service.create(a,input(groups)))).code());verifyNoInteractions(f.repository);
    }
}
