package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import static org.assertj.core.api.Assertions.*;

/** Real SQL/JPA/provider + final XLSX. All synthetic rows roll back. Auth/grants/file provider STUB. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BanXuatCuoiSqlIT {
 final KiemTraSqlIT reviews=new KiemTraSqlIT();BanXuatCuoiService service;
 @BeforeAll void setup()throws Exception{
  var target=FinalExportTestDatabase.prepare();
  reviews.data.data.h.base.fund.hsi.groups.db=new HocBongSqlFixture(){
   @Override javax.sql.DataSource database(){return target;}
   @Override String semesterCode(){return "9210";}
  };
  reviews.setup();var h=reviews.data.h();var db=reviews.db();
  service=new BanXuatCuoiService(reviews.data.service,reviews.data.repo,reviews.repo,h.base.repo,h.results,(KetQuaHoanTatService)h.proofs(),db.context.getBean(DotXetRepository.class),new HocKyHeThongService(db.context.getBean(pbl6.ctsv.foundation.api.AcademicSemesterSource.class)),db.context.getBean(pbl6.ctsv.foundation.api.StudentClassSource.class));
 }
 @AfterAll void close(){reviews.close();}
 @Test void onlyConfirmedExactRevisionDownloadsFinalGrantsAndClassDoesNotChangeResultHash(){reviews.fixture(true,c->{
  assertThatThrownBy(()->service.chuanBi(c.round(),c.run(),c.revision(),null)).hasMessage("REVIEW_NOT_CONFIRMED");
  var sent=reviews.send(c);assertThatThrownBy(()->service.chuanBi(c.round(),c.run(),c.revision(),null)).hasMessage("REVIEW_NOT_CONFIRMED");
  reviews.service.ketLuan(reviews.id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());
  var context=service.chuanBi(c.round(),c.run(),c.revision(),null);assertThat(context.plan().ids()).isNotEmpty();assertThat(context.filename()).startsWith("2092-2093_HKI_Dot").endsWith("_TatCaNhom.xlsx");
  var before=reviews.data.h().read().danhSach(c.round(),c.run(),new int[]{0,200},null,null,null,null);
  var chosen=service.trang(context,context.plan().ids());long student=chosen.getFirst().automatic().studentId();
  long classroom=reviews.db().insert("INSERT dbo.lop_sinh_hoat(ma,ten) OUTPUT inserted.id VALUES(?,N'23T_DT1')","SYN-FINAL-CLASS-"+UUID.randomUUID());
  reviews.db().jdbc.update("UPDATE dbo.sinh_vien SET lop_hien_tai_id=? WHERE id=?",classroom,student);
  var now=reviews.data.h().read().danhSach(c.round(),c.run(),new int[]{0,200},null,null,null,null);assertThat(now.resultHash()).isEqualTo(before.resultHash());assertThat(now.items()).filteredOn(v->v.studentId().equals(""+student)).singleElement().satisfies(v->assertThat(v.className()).isEqualTo("23T_DT1"));
  assertThat(reviews.data.service.danhSach(c.round(),c.run(),c.revision(),new int[]{0,200},null,null,null).items()).filteredOn(v->v.studentId().equals(""+student)).singleElement().satisfies(v->assertThat(v.autoResult().className()).isEqualTo("23T_DT1"));
  try(var file=new BanXuatCuoiExcel().tao(context.plan(),ids->service.trang(context,ids))){assertThat(file.kichThuoc()).isPositive();}catch(java.io.IOException e){throw new AssertionError(e);}
  long group=chosen.getFirst().automatic().groupId();assertThat(service.chuanBi(c.round(),c.run(),c.revision(),group).plan().decisions().values()).allSatisfy(v->assertThat(v.groupId()).isEqualTo(group));
  assertThatThrownBy(()->service.chuanBi(c.round()+9999,c.run(),c.revision(),null)).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->service.chuanBi(c.round(),c.run()+9999,c.revision(),null)).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->service.chuanBi(c.round(),c.run(),c.revision(),Long.MAX_VALUE)).hasMessage("VALIDATION_ERROR");
 });}
 @Test void returnedReviewCannotDownload(){reviews.fixture(true,c->{
  var sent=reviews.send(c);reviews.service.ketLuan(reviews.id(sent),"changes_requested","SYN return",UUID.randomUUID(),sent.view().etag(),c.pp());assertThatThrownBy(()->service.chuanBi(c.round(),c.run(),c.revision(),null)).hasMessage("REVIEW_NOT_CONFIRMED");
 });}
 @Test void postflightPreservesOriginalRowsAndMigrationHistory()throws Exception{FinalExportTestDatabase.prepare();}
}
