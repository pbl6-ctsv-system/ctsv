package pbl6.ctsv.hocbong.kkht.banxuat.service;

import java.util.*;
import pbl6.ctsv.foundation.api.StudentClassSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;

/** Read only. Authorized caller owns each short SQL transaction; render/stream outside it. */
public final class BanXuatCuoiService {
 private final HoiDongService council;private final HoiDongRepository decisions;private final KiemTraRepository reviews;
 private final LanXetRepository runs;private final KetQuaRepository rows;private final KetQuaHoanTatService proofs;
 private final DotXetRepository rounds;private final HocKyHeThongService semesters;private final StudentClassSource classes;
 public BanXuatCuoiService(HoiDongService council,HoiDongRepository decisions,KiemTraRepository reviews,LanXetRepository runs,KetQuaRepository rows,KetQuaHoanTatService proofs,DotXetRepository rounds,HocKyHeThongService semesters,StudentClassSource classes){
  this.council=council;this.decisions=decisions;this.reviews=reviews;this.runs=runs;this.rows=rows;this.proofs=proofs;this.rounds=rounds;this.semesters=semesters;this.classes=classes;
 }
 public record NguCanh(long round,long run,long revision,long generation,String filename,BanXuatCuoiExcel.KeHoach plan){}
 public NguCanh chuanBi(long round,long runId,long revision,Long groupId){
  kiemTra(round,runId,revision);var run=runs.doc(runId);var manifest=proofs.manifest(run);
  var plan=BanXuatCuoiExcel.lap(manifest,decisions.cacDong(revision),groupId);var root=rounds.dotXet(round);var semester=semesters.doc(run.getHocKyId());
  if(semester.academicYear()==null||semester.semesterOrder()==null)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  String group=groupId==null?"TatCaNhom":plan.groups().getFirst().fund().group().groupName();
  String filename=tenTep(semester.academicYear(),semester.semesterOrder(),root.getNumber(),group);
  return new NguCanh(round,runId,revision,run.getPublishedGeneration(),filename,plan);
 }
 public record TrangThai(String roundId,String runId,String revisionId,boolean confirmed){}
 public TrangThai trangThai(long round,long run,long revision){council.doc(round,run,revision);return new TrangThai(""+round,""+run,""+revision,reviews.daXacNhan(round,revision));}
 public void kiemTra(long round,long run,long revision){
  council.doc(round,run,revision);
  if(!reviews.daXacNhan(round,revision))throw new HocBongFailure(409,"REVIEW_NOT_CONFIRMED");
 }
 public List<BanXuatCuoiExcel.ChiTietDong> trang(NguCanh context,List<Long> ids){
  if(ids.size()>200||new HashSet<>(ids).size()!=ids.size()||!context.plan().decisions().keySet().containsAll(ids))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var values=rows.cacDong(context.run(),context.generation(),ids);var labels=classes.labels(values.stream().map(KetQuaRepository.Dong::studentId).distinct().toList());
  return values.stream().map(v->new BanXuatCuoiExcel.ChiTietDong(v,labels.get(v.studentId()))).toList();
 }
 static String tenTep(String academicYear,int semester,int round,String group){
  if(round<1||semester<1||semester>2||academicYear==null)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  return safe(academicYear,24)+"_HK"+(semester==1?"I":"II")+"_Dot"+round+"_"+safe(group,100)+".xlsx";
 }
 private static String safe(String value,int max){
  if(value==null||value.isBlank())return "Nhom";
  String text=value.replaceAll("[\\p{Cntrl}\\p{Cf}]","").replaceAll("[\\\\/:*?\"<>|]","-").strip();
  if(text.isBlank())return "Nhom";
  return text.codePoints().limit(max).collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString();
 }
}
