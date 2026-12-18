package pbl6.ctsv.hocbong.kkht.xet.service;

import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Sorts small output projections, never retains course/source records or allocates awards. */
public final class XepHangKetQua {
 private final boolean signedPaid;private final boolean optionalTuition;
 public record Dong(long id,long studentId,long cohortId,long groupId,String status,String level,
  BigDecimal average,BigDecimal conduct,BigDecimal tuition,BigDecimal amount) {}
 public record QuyDaDung(String rootId,String versionId,String cohortId,String groupId,String etag,
  int studentCount,String totalTuition,String openingBalance,String generatedFund,String budget,pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom group) {
  public static QuyDaDung tu(pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.ChiTietNhom g){var v=g.fund().current();return new QuyDaDung(g.fund().rootId(),v.id(),g.group().cohortId(),g.group().groupId(),g.fundEtag(),v.studentCount(),v.totalTuition(),v.openingBalance(),v.generatedFund(),v.budget(),g.group());}
 }
 public record Nhom(QuyDaDung fund,List<Long> resultIds,List<Long> eligibleResultIds,int studentCount,int eligibleCount,
  int failedCount,int notAssessedCount,String totalAmount,String remainingIfAllSelected) {
  public Nhom {resultIds=List.copyOf(resultIds);eligibleResultIds=List.copyOf(eligibleResultIds);}
 }
 public record Manifest(int formatVersion,String dataHash,List<Nhom> groups) {public Manifest{groups=List.copyOf(groups);}}
 public Manifest lap(List<Dong> rows,List<QuyDaDung> funds,String hash){
  var ids=new HashSet<Long>();var students=new HashSet<Long>();var groups=new TreeMap<String,List<Dong>>();
  for(var r:rows){
   if(r.id()<1||r.studentId()<1||!ids.add(r.id())||!students.add(r.studentId())||!Set.of("DAT","KHONG_DAT","KHONG_XET").contains(r.status())||r.tuition()==null||!signedPaid&&r.tuition().signum()<0)throw invalid();
   if(r.status().equals("DAT")&&(r.level()==null||!Set.of("A","B","C").contains(r.level())||r.average()==null||r.conduct()==null||!optionalTuition&&r.amount()==null||r.amount()!=null&&r.amount().signum()<0))throw invalid();
   if(!r.status().equals("DAT")&&(r.level()!=null||r.amount()!=null))throw invalid();
   groups.computeIfAbsent(key(r.cohortId(),r.groupId()),k->new ArrayList<>()).add(r);
  }
  var result=new ArrayList<Nhom>();var seen=new HashSet<String>();
  for(var f:funds.stream().sorted(Comparator.comparingLong((QuyDaDung q)->Long.parseLong(q.cohortId())).thenComparingLong(q->Long.parseLong(q.groupId()))).toList()){
   String key=key(Long.parseLong(f.cohortId()),Long.parseLong(f.groupId()));if(!seen.add(key))throw invalid();var all=groups.getOrDefault(key,List.of());
   if((optionalTuition?all.size()<f.studentCount():all.size()!=f.studentCount())||all.stream().map(Dong::tuition).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(new BigDecimal(f.totalTuition()))!=0)throw invalid();
   var eligible=all.stream().filter(r->r.status().equals("DAT")).sorted(Comparator.comparing(Dong::level).thenComparing(Dong::average,Comparator.reverseOrder()).thenComparing(Dong::conduct,Comparator.reverseOrder()).thenComparingLong(Dong::studentId)).toList();
   var order=new ArrayList<Long>(eligible.stream().map(Dong::id).toList());all.stream().filter(r->!r.status().equals("DAT")).sorted(Comparator.comparingLong(Dong::studentId)).map(Dong::id).forEach(order::add);
   var total=TongTienHocBong.cong(eligible.stream().map(Dong::amount).toList());
   result.add(new Nhom(f,order,eligible.stream().map(Dong::id).toList(),all.size(),eligible.size(),(int)all.stream().filter(r->r.status().equals("KHONG_DAT")).count(),(int)all.stream().filter(r->r.status().equals("KHONG_XET")).count(),TienHocBong.canonical(total),TienHocBong.canonical(TongTienHocBong.conLai(f.budget(),total))));
  }
  if(!seen.containsAll(groups.keySet())||result.stream().mapToInt(Nhom::studentCount).sum()!=rows.size())throw invalid();
  return new Manifest(optionalTuition?2:1,hash,result);
 }
 private static String key(long cohort,long major){return cohort+":"+major;}
 private static HocBongFailure invalid(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
 private XepHangKetQua(boolean signedPaid) {this(signedPaid,false);}
 private XepHangKetQua(boolean signedPaid,boolean optionalTuition) {this.signedPaid=signedPaid;this.optionalTuition=optionalTuition;}
 public static XepHangKetQua tao(){return new XepHangKetQua(false);}
 public static XepHangKetQua tao(boolean signedPaid){return new XepHangKetQua(signedPaid);}
 public static XepHangKetQua tao(boolean signedPaid,boolean optionalTuition){return new XepHangKetQua(signedPaid,optionalTuition);}
}
