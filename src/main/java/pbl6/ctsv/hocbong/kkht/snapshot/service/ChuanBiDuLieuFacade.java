package pbl6.ctsv.hocbong.kkht.snapshot.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.Preview;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPreviewService;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos.*;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Keeps bounded file decoding/parsing between local authorization/context and final commit transactions. */
public class ChuanBiDuLieuFacade {
    private final HocBongAccess access;private final NguCanhHocPhiService contexts;private final HocPhiExcelParser parser;
    private final HocPhiPreviewService preview;private final ChotDuLieuService writer;
    public ChuanBiDuLieuFacade(HocBongAccess access,NguCanhHocPhiService contexts,HocPhiExcelParser parser,HocPhiPreviewService preview,ChotDuLieuService writer){this.access=access;this.contexts=contexts;this.parser=parser;this.preview=preview;this.writer=writer;}
    public Preview xem(AuthAccess.Principal principal,long round,String tag,Lenh request){
        outside();HocBongEtagGuard.match(tag,tag);
        var context=access.execute(principal,true,a->contexts.doc(round,tag,request.academicSnapshotId()));
        var file=parse(request.file());return preview.xem(context,file,request.page()).body();
    }
    public Created xacNhan(AuthAccess.Principal principal,long round,String tag,UUID key,Lenh request){
        outside();HocBongEtagGuard.match(tag,tag);byte[] bytes=request.file();byte[] hash=requestHash(round,tag,request,bytes);
        var replay=access.execute(principal,true,a->{var receipt=writer.replay(round,tag,key,hash,a);if(receipt.isEmpty())contexts.doc(round,tag,request.academicSnapshotId());return receipt;});if(replay.isPresent())return replay.get();
        var file=parse(bytes);
        return access.execute(principal,true,a->writer.xacNhan(round,tag,key,request,hash,file,a));
    }
    private HocPhiExcelDtos.KetQua parse(byte[] bytes){
        outside();if(bytes==null)return null;
        try{return parser.doc(bytes);}catch(HocPhiExcelDtos.FileFailure e){throw new HocBongFailure(e.code().contains("LIMIT")?413:400,e.code(),"file");}
    }
    public static byte[] requestHash(long round,String tag,Lenh request,byte[] file){
        String sha=file==null?"NONE":HexFormat.of().formatHex(digest(file));
        return digest(("hocbong:prepared-request:v1|"+round+"|"+tag+"|"+request.academicSnapshotId()+"|"+request.previewRevision()+"|"+sha+"|"+(file==null?"NONE":HocPhiExcelParser.PROFILE)).getBytes(StandardCharsets.UTF_8));
    }
    private static byte[] digest(byte[] value){try{return MessageDigest.getInstance("SHA-256").digest(value);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static void outside(){if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Leave SQL transaction before preparing file input");}
}
