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
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelDtos;
import pbl6.ctsv.hocbong.kkht.hocphi.service.*;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.*;
import pbl6.ctsv.hocbong.kkht.snapshot.mapper.SnapshotHocVuMapper;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.*;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.DuLieuHocPhiFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** TEST-ONLY legacy V58 fixture producer; never registered in production. Entire final confirmation is owned by one authorized local caller transaction. */
public class LegacyPreparedFixture extends ChotDuLieuService {
    private final DotXetRepository rounds;private final TruyVanDotXetService query;private final QuyTacApDungAccess rules;
    private final SnapshotHocVuRepository snapshots;private final DuLieuChuanBiRepository repo;private final NguCanhHocPhiService contexts;
    private final HocPhiPreviewService preview;private final LegacyTuitionFixture fees;private final NhatKyHocBongWriter audit;private final ObjectMapper json;private final Clock clock;
    public LegacyPreparedFixture(DotXetRepository rounds,TruyVanDotXetService query,QuyTacApDungAccess rules,SnapshotHocVuRepository snapshots,
            DuLieuChuanBiRepository repo,NguCanhHocPhiService contexts,HocPhiPreviewService preview,LegacyTuitionFixture fees,NhatKyHocBongWriter audit,ObjectMapper json,Clock clock){
        super(rounds,query,rules,snapshots,repo,contexts,preview,json);this.rounds=rounds;this.query=query;this.rules=rules;this.snapshots=snapshots;this.repo=repo;this.contexts=contexts;this.preview=preview;this.fees=fees;this.audit=audit;this.json=json;this.clock=clock;
    }
    public DuLieuChuanBiDtos.Created xacNhan(long round,String tag,UUID key,DuLieuChuanBiDtos.Lenh command,byte[] hash,HocPhiExcelDtos.KetQua file,HocBongAccess.Actor actor){
        var old=replay(round,tag,key,hash,actor);if(old.isPresent())return old.get();
        var context=contexts.doc(round,tag,command.academicSnapshotId());
        var plan=preview.xem(context,file,new int[]{0,100});
        if(!plan.body().previewRevision().equals(command.previewRevision()))throw new HocBongFailure(409,"PREVIEW_STALE");
        if(!plan.body().canConfirm())throw new DuLieuHocPhiFailure(plan.body());
        var root=rounds.dotXet(round);byte[] version=root.getVersion();Long pointer=root.getBoDuLieuHienTaiId();
        if(pointer!=null&&repo.header(round,pointer).getPhienChuanBi().equals(plan.semanticRevision()))throw new HocBongFailure(409,"INPUT_ALREADY_PREPARED");
        var c=context.dot().dotXet();var b=new LanDongBoHocBong();b.setDotXetId(round);b.setHocKyId(Long.parseLong(c.hocKy().id()));b.setHocKyNguonId(Long.parseLong(c.hocKyNguonId()));
        b.setPhamViId(Long.parseLong(context.dot().phamVi().id()));b.setQuyTacId(Long.parseLong(c.phienQuyTacId()));b.setInputRevision(c.inputRevision());
        b.setLoai("DAU_VAO_DOT");b.setTrangThai("PREPARING");b.setAcademicId(context.academicId());b.setPhienThanhVien(context.dot().phamVi().membershipRevision());b.setPhienNguon(context.sourceRevision());
        b.setPhienChuanBi(plan.semanticRevision());b.setNguCanhJson(encode(context.dot()));b.setQuyTacJson(context.quyTacJson());b.setRoundEtag(tag);
        b.setNguoiTaoId(actor.userId());b.setRequestId(key);b.setRequestHash(hash);b.setSoSinhVien(context.sinhVien().size());b.setSoHocPhi(context.sinhVien().size());
        b.setSoKhongXet((int)context.sinhVien().stream().filter(s->s.lyDo()!=null).count());b.setSoHocPhan(context.courseCount());b.setTaoLuc(OffsetDateTime.now(clock));
        b.setNhapHocPhiJson(encode(new CanCuHocPhi(1,plan.body().fileHash(),plan.body().profile())));snapshots.persist(b);long batch=b.getId();
        var versions=fees.luu(context,plan,batch,actor);int count=0;
        for(var s:context.sinhVien()){
            var f=versions.get(s.id());var copy=new SnapshotSinhVien();copy.setLanDongBoId(batch);copy.setHoSoKyId(s.hoSoKyId());copy.setSinhVienId(s.id());copy.setHocKyId(s.hocKyId());
            copy.setChuongTrinhId(s.chuongTrinhId());copy.setNganhQuocGiaId(s.nganhId());copy.setMssv(s.mssv());copy.setHoTen(s.hoTen());copy.setLoaiCtdt(s.loaiCtdt());
            copy.setDiemTbHb(s.diemTb());copy.setDrl(s.drl());copy.setDuDieuKienTotNghiep(s.totNghiep());copy.setLyDoKhongXet(s.lyDo());copy.setNguonJson(s.nguonJson());
            copy.setAcademicSnapshotId(s.snapshotId());copy.setHocPhiPhienId(f.id());copy.setHocPhiDaNop(f.soTien());copy.setNguonHocPhi(f.nguon());snapshots.persist(copy);
            if(++count%100==0)snapshots.clear();
        }
        b=snapshots.batch(batch);b.setTrangThai("READY");snapshots.flush();repo.publish(round,version,batch);
        var result=new DuLieuChuanBiDtos.Receipt(doc(round,batch),query.detail(round).etag());
        audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"prepared_input",batch,"HOC_BONG","prepared_input.confirmed",null,result,OffsetDateTime.now(clock),key));
        return new DuLieuChuanBiDtos.Created(result,false);
    }
    private record CanCuHocPhi(int manifestVersion,String fileHash,String profile){}
    private static String money(java.math.BigDecimal n){return n==null?null:n.stripTrailingZeros().toPlainString();}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Cannot encode prepared input",e);}}
    private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Prepared input requires caller transaction");}
}
