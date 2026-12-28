package pbl6.ctsv.hocbong.sponsorship.application;

import java.time.*;import java.math.BigDecimal;import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.StudentAcademicSource;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SponsoredAcademicReaderTest {
 final StudentAcademicSource source=mock(StudentAcademicSource.class);final SponsoredAcademicReader reader=new SponsoredAcademicReader(source);
 final StudentAcademicSource.AtDate request=SponsoredAcademicReader.request(77,501,OffsetDateTime.parse("2026-12-24T19:00:00Z"));
 @Test void usesVietnamSubmissionDateWithoutChangingTheSource(){assertThat(request.date()).isEqualTo(LocalDate.of(2026,12,25));}
 @Test void missingAcademicDataStaysNullAndExplicit(){
  when(source.read(List.of(request))).thenReturn(List.of(new StudentAcademicSource.Scores(77,request.date(),12L,"Kỳ 1",null,null,null,"ACADEMIC_UNAVAILABLE")));
  var value=reader.readRequests(List.of(request)).get("77");assertThat(value.average()).isNull();assertThat(value.conduct()).isNull();assertThat(value.status()).isEqualTo("ACADEMIC_UNAVAILABLE");
 }
 @Test void rejectsMissingOrForeignLookupResults(){
  when(source.read(anyList())).thenReturn(List.of());assertThatThrownBy(()->reader.readRequests(List.of(request))).hasMessageContaining("DEPENDENCY_UNAVAILABLE");
  when(source.read(anyList())).thenReturn(List.of(new StudentAcademicSource.Scores(78,request.date(),null,null,null,null,null,"SEMESTER_UNAVAILABLE")));
  assertThatThrownBy(()->reader.readRequests(List.of(request))).hasMessageContaining("APPLICATION_INTEGRITY_FAILED");
 }
 @Test void sortPassesEveryCandidateBeforePagingAndPreservesDecimals(){
  var second=new StudentAcademicSource.AtDate(78,502,request.date());var all=List.of(request,second);
  when(source.pageByScore(all,StudentAcademicSource.Metric.AVERAGE,StudentAcademicSource.Direction.DESC,0,1)).thenReturn(List.of(new StudentAcademicSource.Scores(78,request.date(),12L,"Kỳ 1",null,new BigDecimal("9.9999999999"),new BigDecimal("90"),"AVAILABLE")));
  var rows=reader.page(all,"average","desc",0,1);assertThat(rows).extracting(StudentAcademicSource.Scores::reference).containsExactly(78L);assertThat(SponsoredAcademicReader.map(rows.getFirst()).average()).isEqualTo("9.9999999999");
 }
 @Test void rejectsDuplicateOrForeignSortedRows(){
  when(source.pageByScore(anyList(),any(),any(),anyInt(),anyInt())).thenReturn(List.of(new StudentAcademicSource.Scores(99,request.date(),null,null,null,null,null,"SEMESTER_UNAVAILABLE")));
  assertThatThrownBy(()->reader.page(List.of(request),"conduct","asc",0,1)).hasMessageContaining("DEPENDENCY_UNAVAILABLE");
 }
 @Test void rejectsDuplicateInputsBeforeAskingFoundation(){
  var repeated=List.of(request,request);
  assertThatThrownBy(()->reader.readRequests(repeated)).hasMessageContaining("APPLICATION_INTEGRITY_FAILED");
  assertThatThrownBy(()->reader.page(repeated,"average","asc",0,1)).hasMessageContaining("APPLICATION_INTEGRITY_FAILED");
  verifyNoInteractions(source);
 }
}
