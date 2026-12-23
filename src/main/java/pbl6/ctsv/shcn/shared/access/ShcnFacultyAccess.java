package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort.*;
import pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;

public class ShcnFacultyAccess {
 private final ShcnFacultyHeadSource heads;private final FoundationAuthzPort authz;
 public ShcnFacultyAccess(ShcnFacultyHeadSource heads,FoundationAuthzPort authz){this.heads=heads;this.authz=authz;}
 public Actor assignments(FoundationAccess.Identity who){
  var duties=heads.resolve(who.userId());
  if(duties.isEmpty())return new Actor(who.userId(),who.principal().accountId().toString(),false,false,false,List.of());
  var decision=authz.checkDynamic(KHOA,SHCN,"shcn.phanCongKhoa.manage");
  if(!decision.allowed())throw PhanCongKhoaFailure.authorization(decision);
  return new Actor(who.userId(),who.principal().accountId().toString(),true,true,true,
   duties.stream().map(h->new Khoa(h.unitId(),h.code(),h.name(),true,true,true,true)).toList());
 }
 public boolean canAssign(long user){return !heads.resolve(user).isEmpty()&&authz.checkDynamic(KHOA,SHCN,"shcn.phanCongKhoa.manage").allowed();}
 public Set<String> reportScopes(long user){
  var duties=heads.resolve(user);
  if(duties.isEmpty()||!authz.checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.signTruongKhoa").allowed())return Set.of();
  var result=new LinkedHashSet<String>();duties.forEach(h->result.add(h.code()));return Set.copyOf(result);
 }
}
