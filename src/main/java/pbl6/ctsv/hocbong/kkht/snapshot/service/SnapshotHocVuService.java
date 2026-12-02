package pbl6.ctsv.hocbong.kkht.snapshot.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.mapper.SnapshotHocVuMapper;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Legacy immutable readers and actor/key/hash replay only. Fresh input preparation is retired. */
public class SnapshotHocVuService {
    private final SnapshotHocVuRepository repo;private final DotXetRepository rounds;
    private final QuyTacApDungAccess policy;
    public SnapshotHocVuService(SnapshotHocVuRepository repo,DotXetRepository rounds,QuyTacApDungAccess policy){
        this.repo=repo;this.rounds=rounds;this.policy=policy;
    }
    public Created chup(long id,String tag,UUID key,HocBongAccess.Actor actor){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Snapshot publication requires caller transaction");
        HocBongEtagGuard.match(tag,tag);
        byte[] hash=hash(("hocbong:academic-request:v1|"+id+"|"+tag).getBytes(StandardCharsets.UTF_8));
        policy.khoaGhi();rounds.khoaGhi();
        var old=repo.receipt(actor.userId(),key);
        if(old.isPresent()){
            if(old.get().getDotXetId()!=id||!MessageDigest.isEqual(hash,old.get().getRequestHash()))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
            return new Created(SnapshotHocVuMapper.header(repo.header(id,old.get().getId())),true);
        }
        throw new HocBongFailure(410,"INPUT_PREPARATION_RETIRED");
    }
    public Header doc(long round,long batch){return SnapshotHocVuMapper.header(repo.header(round,batch));}
    public Header receipt(long round,UUID key,HocBongAccess.Actor actor){var b=repo.receipt(actor.userId(),key).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));return doc(round,b.getId());}
    public Page<SinhVien> sinhVien(long round,long batch,Boolean notAssessed,int[] page){repo.header(round,batch);return new Page<>(repo.sinhVien(batch,notAssessed,page[0],page[1]).stream().map(SnapshotHocVuMapper::sinhVien).toList(),page[0],page[1],repo.countSinhVien(batch,notAssessed));}
    public Page<HocPhan> hocPhan(long round,long batch,long student,int[] page){repo.header(round,batch);var s=repo.sinhVien(batch,student);return new Page<>(repo.hocPhan(s.getId(),page[0],page[1]).stream().map(SnapshotHocVuMapper::hocPhan).toList(),page[0],page[1],repo.countHocPhan(s.getId()));}
    private static byte[] hash(byte[] value){try{return MessageDigest.getInstance("SHA-256").digest(value);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
