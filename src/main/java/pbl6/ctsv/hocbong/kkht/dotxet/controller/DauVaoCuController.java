package pbl6.ctsv.hocbong.kkht.dotxet.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.web.HocBongHttp;

/** Retired snapshot/fee lanes: preserve permission-first errors without retaining their readers/writers. */
@RestController
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}"})
public final class DauVaoCuController {
 private final AuthAccess auth;private final HocBongAccess access;
 public DauVaoCuController(AuthAccess auth,HocBongAccess access){this.auth=auth;this.access=access;}
 @GetMapping({"/hoc-phi/yeu-cau/{requestId}","/du-lieu-chuan-bi","/du-lieu-chuan-bi/{id}",
  "/du-lieu-chuan-bi/{id}/sinh-vien","/du-lieu-chuan-bi/{id}/sinh-vien/{student}/hoc-phan",
  "/snapshot-hoc-vu/yeu-cau/{requestId}","/snapshot-hoc-vu/{idSnapshot}",
  "/snapshot-hoc-vu/{idSnapshot}/sinh-vien","/snapshot-hoc-vu/{idSnapshot}/sinh-vien/{student}/hoc-phan"})
 public ResponseEntity<?> read(HttpServletRequest request){return retired(request,QuyenHocBong.READ);}
 @PostMapping({"/hoc-phi/xem-truoc","/hoc-phi/xac-nhan","/snapshot-hoc-vu"})
 public ResponseEntity<?> write(HttpServletRequest request){return retired(request,QuyenHocBong.MANAGE);}
 private ResponseEntity<?> retired(HttpServletRequest request,String permission){
  return access.execute(HocBongHttp.caller(request,auth),permission,a->{throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");});
 }
}
