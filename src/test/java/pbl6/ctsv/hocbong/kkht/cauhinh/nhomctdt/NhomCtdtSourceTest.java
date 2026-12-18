package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.NhomCtdtDanhMucSource;
import pbl6.ctsv.foundation.api.NhomCtdtDanhMucSource.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class NhomCtdtSourceTest {
 final NhomCtdtRepository repository=mock(NhomCtdtRepository.class);
 final NhomCtdtDanhMucSource source=mock(NhomCtdtDanhMucSource.class);
 final NhomCtdtService service=new NhomCtdtService(repository,source,mock(AcademicSemesterSource.class),new ObjectMapper(),mock(NhatKyHocBongWriter.class),Clock.systemUTC());

 @Test void facultyCatalogueIsIndependentOfSelectedCohortAndMajorLinks(){
  when(source.doc()).thenReturn(new DanhMuc("A".repeat(43),List.of(new KhoaHoc(1,"K24","2024")),
   List.of(new Khoa(3,"F3","Khoa 3"),new Khoa(9,"F9","Khoa chưa có ngành")),
   List.of(new Nganh(2,"QG","Ngành chưa có Khoa",null,null,null,false)),List.of()));
  var result=service.nguon(1L,9L,null,null);
  assertThat(result.faculties()).extracting(f->f.id()).containsExactly("3","9");
  assertThat(result.majors()).singleElement().satisfies(m->assertThat(m.facultyId()).isNull());
  assertThat(result.programmes()).isEmpty();
  assertThat(service.nguon(null,null,null,null).faculties()).isEqualTo(result.faculties());
 }

 @Test void programmeChoicesUseTheirDirectFacultyEvenWhenNationalMajorFacultyDisagrees(){
  when(source.doc()).thenReturn(new DanhMuc("A".repeat(43),List.of(new KhoaHoc(1,"K24","2024")),
   List.of(new Khoa(3,"F3","Khoa 3"),new Khoa(9,"F9","Khoa khác")),
   List.of(new Nganh(2,"QG","Ngành",3L,"F3","Khoa 3",true)),
   List.of(new ChuongTrinh(4,"P24","CTĐT 2024",2L,"2024","CN",5L,"2410",true,3L,"F3","Khoa 3",true),
    new ChuongTrinh(6,"P25","CTĐT 2025",2L,"2025","CN",7L,"2510",true,3L,"F3","Khoa 3",true),
    new ChuongTrinh(8,"POTHER","CTĐT Ngành khác",99L,"2024","CN",5L,"2410",true,3L,"F3","Khoa 3",true),
    new ChuongTrinh(10,"DIRECT","Khoa CTĐT khác Khoa Ngành",2L,"2024","CN",5L,"2410",true,9L,"F9","Khoa khác",true))));
  var matching=service.nguon(1L,3L,null,null).programmes();
  assertThat(matching).extracting(p->p.programme().id()).containsExactly("4","8");
  assertThat(matching).allSatisfy(p->assertThat(p.selectable()).isTrue());
  assertThat(service.nguon(1L,9L,null,null).programmes()).singleElement().satisfies(p->{assertThat(p.programme().id()).isEqualTo("10");assertThat(p.selectable()).isTrue();});
 }
 @Test void selectedCohortAndFacultyShowProgrammesWithRealIsoStartDates(){
  when(source.doc()).thenReturn(new DanhMuc("A".repeat(43),List.of(new KhoaHoc(1,"K24","2024")),List.of(new Khoa(3,"IT","CNTT")),List.of(),
   List.of(new ChuongTrinh(4,"P24","CTĐT K24",null,"2024-08-21","CN",5L,"2410",true,3L,"IT","CNTT",true))));
  assertThat(service.nguon(1L,3L,null,null).programmes()).singleElement().satisfies(p->{assertThat(p.programme().id()).isEqualTo("4");assertThat(p.selectable()).isTrue();});
 }
}
