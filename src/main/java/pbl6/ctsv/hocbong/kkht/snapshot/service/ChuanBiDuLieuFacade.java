package pbl6.ctsv.hocbong.kkht.snapshot.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.Preview;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Legacy receipt compatibility only. No workbook parser or fresh prepared-input publication. */
public class ChuanBiDuLieuFacade {
    private static final String LEGACY_PROFILE="hoc-phi-xlsx-v1";
    private final HocBongAccess access;private final ChotDuLieuService writer;
    public ChuanBiDuLieuFacade(HocBongAccess access,ChotDuLieuService writer){this.access=access;this.writer=writer;}
    public Preview xem(AuthAccess.Principal principal,long round,String tag,Lenh request){
        outside();return access.execute(new HocBongAccess.Caller(principal,null),true,a->{throw new HocBongFailure(410,"INPUT_PREPARATION_RETIRED");});
    }
    public Created xacNhan(AuthAccess.Principal principal,long round,String tag,UUID key,Lenh request){
        outside();HocBongEtagGuard.match(tag,tag);byte[] hash=requestHash(round,tag,request,request.file());
        return access.execute(new HocBongAccess.Caller(principal,null),true,a->writer.replay(round,tag,key,hash,a).orElseThrow(()->new HocBongFailure(410,"INPUT_PREPARATION_RETIRED")));
    }
    public static byte[] requestHash(long round,String tag,Lenh request,byte[] file){
        String sha=file==null?"NONE":HexFormat.of().formatHex(digest(file));
        return digest(("hocbong:prepared-request:v1|"+round+"|"+tag+"|"+request.academicSnapshotId()+"|"+request.previewRevision()+"|"+sha+"|"+(file==null?"NONE":LEGACY_PROFILE)).getBytes(StandardCharsets.UTF_8));
    }
    private static byte[] digest(byte[] value){try{return MessageDigest.getInstance("SHA-256").digest(value);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static void outside(){if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Legacy receipt facade requires no outer transaction");}
}
