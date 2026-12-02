package pbl6.ctsv.hocbong.kkht.xet.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
/** Reads reservations under the caller's existing global round fence. No reverse run→root locks. */
public final class LanXetGuard implements DauVaoDotXetGuard {
 private final LanXetRepository repo;private final ObjectMapper json;
 public LanXetGuard(LanXetRepository repo,ObjectMapper json){this.repo=repo;this.json=json;}
 @Override public void yeuCauDuocSua(long round){if(repo.dangChay(round))throw new HocBongFailure(409,"ROUND_RUN_ACTIVE");}
 @Override public void yeuCauDuocSuaQuy(long term,long cohort,long major){
  for(var run:repo.hoatDong())if(run.getHocKyId()==term){
   try{for(var g:json.readTree(run.getCanCuDuLieu()).path("groups"))if(g.path("cohortId").asText().equals(""+cohort)&&g.path("internalMajorId").asText().equals(""+major))throw new HocBongFailure(409,"ROUND_RUN_ACTIVE");}
   catch(HocBongFailure e){throw e;}catch(Exception e){throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
  }
 }
}
