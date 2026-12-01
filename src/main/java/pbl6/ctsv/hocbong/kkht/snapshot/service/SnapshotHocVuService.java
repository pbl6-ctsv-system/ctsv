package pbl6.ctsv.hocbong.kkht.snapshot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.*;
import pbl6.ctsv.hocbong.kkht.snapshot.mapper.SnapshotHocVuMapper;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Component publication in one authorized caller TX. No network, money, eligibility engine or full-ready pointer. */
public class SnapshotHocVuService {
    private final SnapshotHocVuRepository repo;private final DotXetRepository rounds;
    private final TruyVanDotXetService query;private final HocVuService source;private final QuyTacApDungAccess policy;
    private final NhatKyHocBongWriter audit;private final ObjectMapper json;private final Clock clock;
    private final HocVuSnapshotValidator validator=new HocVuSnapshotValidator();
    public SnapshotHocVuService(SnapshotHocVuRepository repo,DotXetRepository rounds,TruyVanDotXetService query,
            HocVuService source,QuyTacApDungAccess policy,NhatKyHocBongWriter audit,ObjectMapper json,Clock clock){
        this.repo=repo;this.rounds=rounds;this.query=query;this.source=source;this.policy=policy;this.audit=audit;this.json=json;this.clock=clock;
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
        var input=source.doc(id,tag);var context=input.nguCanh();var data=input.duLieu();var round=context.dotXet();
        long semester=Long.parseLong(round.hocKy().id());
        var rule=policy.chup(Long.parseLong(round.phienQuyTacId()));
        byte[] version=rounds.dotXet(id).getVersion();
        var profiles=repo.hoSo(semester,data.sinhVien().stream().map(s->s.id()).sorted().toList());
        var additional=new TreeMap<Long,HocVuSnapshotValidator.BoSung>();
        profiles.forEach((student,h)->additional.put(student,new HocVuSnapshotValidator.BoSung(h.getDuDieuKienTotNghiep(),h.getNguonTotNghiep(),h.getMocTotNghiep())));
        var checked=validator.kiemTra(data,rule,round.applyGraduationEligibility(),round.programTypeFilter(),additional);
        if(checked.errorCount()>0)throw new DuLieuHocVuFailure(checked);
        for(var student:checked.sinhVien())if(!profiles.containsKey(student.sinhVien().id())){
            var profile=new HoSoKy();profile.setSinhVienId(student.sinhVien().id());profile.setHocKyId(semester);repo.persist(profile);profiles.put(student.sinhVien().id(),profile);
        }
        var batch=new LanDongBoHocBong();batch.setDotXetId(id);batch.setHocKyId(semester);batch.setHocKyNguonId(data.hocKyNguonId());
        batch.setPhamViId(Long.parseLong(context.phamVi().id()));batch.setQuyTacId(Long.parseLong(round.phienQuyTacId()));batch.setInputRevision(round.inputRevision());
        batch.setLoai("HOC_VU");batch.setTrangThai("PREPARING");batch.setPhienThanhVien(data.phienThanhVien());batch.setPhienNguon(data.phienDuLieu());
        batch.setNguCanhJson(encode(context));batch.setQuyTacJson(rule.json());batch.setNguoiTaoId(actor.userId());batch.setRequestId(key);batch.setRequestHash(hash);
        batch.setSoSinhVien(checked.sinhVien().size());batch.setSoHocPhan(data.diemHocPhan().size());batch.setSoKhongXet((int)checked.sinhVien().stream().filter(s->s.lyDo()!=null).count());batch.setTaoLuc(OffsetDateTime.now(clock));repo.persist(batch);
        long batchId=batch.getId();int done=0;
        for(var row:checked.sinhVien()){
            var sv=row.sinhVien();var snapshot=new SnapshotSinhVien();snapshot.setLanDongBoId(batchId);snapshot.setHoSoKyId(profiles.get(sv.id()).getId());
            snapshot.setSinhVienId(sv.id());snapshot.setHocKyId(semester);snapshot.setChuongTrinhId(sv.chuongTrinhId());snapshot.setNganhQuocGiaId(sv.nganhQuocGiaId());
            snapshot.setMssv(sv.mssv());snapshot.setHoTen(sv.hoTen());snapshot.setLoaiCtdt(sv.loaiChuongTrinh());snapshot.setDiemTbHb(row.hocVu().diemTrungBinhHocBong());
            snapshot.setDrl(row.drl());snapshot.setDuDieuKienTotNghiep(row.boSung().totNghiep());snapshot.setLyDoKhongXet(row.lyDo());snapshot.setNguonJson(encode(List.of(sv,row.hocVu(),row.boSung())));repo.persist(snapshot);
            for(var grade:row.hocPhan()){
                var hp=new SnapshotHocPhan();hp.setSnapshotId(snapshot.getId());hp.setDiemNguonId(grade.id());hp.setHocPhanId(grade.hocPhanId());hp.setHocPhanTuongDuongId(grade.hocPhanTuongDuongId());
                hp.setMaHp(grade.maHocPhan());hp.setTenHp(grade.tenHocPhan());hp.setDiem(grade.diemNguon());hp.setHocLaiNguon(grade.hocLaiNguon());hp.setNguonJson(encode(grade));repo.persist(hp);
            }
            if(++done%100==0)repo.clear();
        }
        String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(hash(("hocbong:academic-component:v1|"+encode(List.of(context,rule.json(),data,checked.sinhVien()))).getBytes(StandardCharsets.UTF_8)));
        repo.touch(id,version);String newTag=query.detail(id).etag();
        batch=repo.batch(batchId);batch.setPhienChuanBi(revision);batch.setRoundEtag(newTag);batch.setTrangThai("READY");repo.flush();
        var result=SnapshotHocVuMapper.header(batch);
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"academic_snapshot",batchId,"HOC_BONG","academic_snapshot.created",null,result,OffsetDateTime.now(clock),key));
        return new Created(result,false);
    }
    public Header doc(long round,long batch){return SnapshotHocVuMapper.header(repo.header(round,batch));}
    public Header receipt(long round,UUID key,HocBongAccess.Actor actor){var b=repo.receipt(actor.userId(),key).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));return doc(round,b.getId());}
    public Page<SinhVien> sinhVien(long round,long batch,Boolean notAssessed,int[] page){repo.header(round,batch);return new Page<>(repo.sinhVien(batch,notAssessed,page[0],page[1]).stream().map(SnapshotHocVuMapper::sinhVien).toList(),page[0],page[1],repo.countSinhVien(batch,notAssessed));}
    public Page<HocPhan> hocPhan(long round,long batch,long student,int[] page){repo.header(round,batch);var s=repo.sinhVien(batch,student);return new Page<>(repo.hocPhan(s.getId(),page[0],page[1]).stream().map(SnapshotHocVuMapper::hocPhan).toList(),page[0],page[1],repo.countHocPhan(s.getId()));}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Cannot encode academic snapshot",e);}}
    private static byte[] hash(byte[] value){try{return MessageDigest.getInstance("SHA-256").digest(value);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
