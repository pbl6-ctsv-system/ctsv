package pbl6.ctsv.shcn.dotsinhhoat.reference;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import pbl6.ctsv.shcn.dotsinhhoat.reference.SemesterAudienceResolver.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.Query;
class SemesterAudienceResolverTest {
 Member student(long id,long classroom,String kind){return new Member(id,"SV"+id,"Student "+id,classroom,"L"+classroom,"THUONG".equals(kind)?"Class "+classroom:"23RenLuyen_C1",1L,"2023","2023",kind);}
 @Test void periodGroupsComeFromStudentsOfThatPeriodNotAllSourceClasses(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG")),List.of());assertEquals(1,p.groups().khoaHoc().size());assertEquals(1,p.groups().khoaHoc().getFirst().soLop());assertEquals(1,p.members().size());}
 @Test void ordinaryClassStillReportsUnverifiedRosterCoverage(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG")),List.of());assertEquals("CAN_XAC_MINH",p.members().getFirst().verification());}
 @Test void eligibleDelayedRosterTakesPrecedenceOverOriginalClass(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG")),List.of(student(1,30,"TRE_TIEN_DO")));assertEquals(1,p.members().size());assertEquals(30,p.members().getFirst().member().classId());assertTrue(p.groups().khoaHoc().isEmpty());assertEquals(1,p.groups().lopTreTienDo().getFirst().soSinhVien());}
 @Test void conflictingDelayedAssignmentsAreReportedNotChosenArbitrarily(){var e=assertThrows(DotFailure.class,()->SemesterAudienceResolver.resolve(List.of(),List.of(student(1,30,"TRE_TIEN_DO"),student(1,31,"TRE_TIEN_DO"))));assertEquals("SOURCE_MAPPING_INCOMPLETE",e.code());}
 @Test void conflictingTrainingClassesForOneStudentAreRejected(){
  assertThrows(DotFailure.class,()->SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG"),student(1,11,"THUONG")),List.of()));
 }
 @Test void eligibleStudentsCanHaveADifferentCohortFromTheirClass(){
  var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG"),new Member(2,"SV2","Student",10,"L10","Class",2L,"2024","2024","THUONG")),List.of());
  assertEquals(2,p.groups().khoaHoc().size());
  assertEquals(1,SemesterAudienceResolver.classes(p,"KHOA_HOC","2024",query(0,25,"",false)).items().getFirst().soSinhVien());
 }
 @Test void missingCohortIsReportedWithoutGuessingFromClassName(){var m=new Member(1,"SV1","Student",10,"23DT1","23DT1",null,null,null,"THUONG");var p=SemesterAudienceResolver.resolve(List.of(m),List.of());assertEquals(1,p.groups().soLopChuaCoKhoa());assertTrue(p.groups().khoaHoc().isEmpty());assertEquals("CAN_XAC_MINH",p.members().getFirst().verification());}

 @Test void twoStudentsInOneClassCountAsOneClassAndTwoPeople(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG"),student(2,10,"THUONG")),List.of());assertEquals(1,p.groups().khoaHoc().getFirst().soLop());assertEquals(2,p.members().size());}
 @Test void duplicateDelayedRowsDoNotInflateRecipientCount(){var m=student(1,30,"TRE_TIEN_DO");var p=SemesterAudienceResolver.resolve(List.of(),List.of(m,m));assertEquals(1,p.members().size());assertEquals(1,p.groups().lopTreTienDo().getFirst().soSinhVien());}
 @Test void delayedStatusRemainsVerifiedWhenAcademicEvidenceAlsoExists(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG")),List.of(student(1,30,"TRE_TIEN_DO")));assertEquals("DU_CAN_CU_NGUON",p.members().getFirst().verification());}
 @Test void regularProfileInRenLuyenWithoutPeriodRosterDoesNotInventAnAssignment(){assertTrue(SemesterAudienceResolver.resolve(List.of(student(1,30,"TRE_TIEN_DO")),List.of()).members().isEmpty());}
 @Test void missingStudentIdentityIsMappingErrorNotAnEmptySemester(){var m=student(0,10,"THUONG");assertEquals("SOURCE_MAPPING_INCOMPLETE",assertThrows(DotFailure.class,()->SemesterAudienceResolver.resolve(List.of(m),List.of())).code());}

 Query query(int page,int size,String q,boolean descending){return new Query(page,size,page*size,descending,q,null,null,null);}
 @Test void classesAreFilteredBySelectorAndCountsIncludeAllStudentsBeforePaging(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG"),student(2,10,"THUONG"),student(3,11,"THUONG")),List.of());var out=SemesterAudienceResolver.classes(p,"KHOA_HOC","2023",query(0,1,"",false));assertEquals(2,out.totalElements());assertEquals(1,out.items().size());assertEquals(2,out.items().getFirst().soSinhVien());assertEquals(2,out.items().getFirst().soSinhVienCanXacMinh());}
 @Test void studentsFilterAndPageDoNotChangeSourceProjection(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG"),student(2,10,"THUONG")),List.of());var out=SemesterAudienceResolver.students(p,"L10",query(0,1,"Student",true));assertEquals(2,out.totalElements());assertEquals("SV2",out.items().getFirst().maSinhVien());assertFalse(out.items().getFirst().duCanCuNguon());assertEquals(2,p.members().size());}
 @Test void classOutsidePeriodIsRejectedInsteadOfReturningAnotherPeriodsStudents(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG")),List.of());assertThrows(DotFailure.class,()->SemesterAudienceResolver.students(p,"L11",query(0,25,"",false)));assertThrows(DotFailure.class,()->SemesterAudienceResolver.classes(p,"KHOA_HOC","2024",query(0,25,"",false)));}
 @Test void outOfRangePageReturnsEmptyWithCorrectTotal(){var p=SemesterAudienceResolver.resolve(List.of(student(1,10,"THUONG")),List.of());var out=SemesterAudienceResolver.students(p,"L10",query(3,25,"",false));assertTrue(out.items().isEmpty());assertEquals(1,out.totalElements());}
 @Test void renStudentsExposeReceivingClassAndExactPeriodEvidence(){var p=SemesterAudienceResolver.resolve(List.of(),List.of(student(1,30,"TRE_TIEN_DO")));var out=SemesterAudienceResolver.students(p,"L30",query(0,25,"",false));assertEquals("PHAN_LOP_REN_LUYEN_DUNG_KY",out.items().getFirst().canCu());assertEquals("LOP_NHAN_DUNG_KY",out.items().getFirst().canCuLop());assertEquals("DU_CAN_CU_NGUON",out.items().getFirst().trangThaiXacMinh());}
}
