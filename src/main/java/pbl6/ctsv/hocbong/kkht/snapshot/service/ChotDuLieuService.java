package pbl6.ctsv.hocbong.kkht.snapshot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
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
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Legacy immutable prepared-input readers and receipt replay; no fresh publication. */
public class ChotDuLieuService {
    private final DotXetRepository rounds;private final TruyVanDotXetService query;private final QuyTacApDungAccess rules;
    private final SnapshotHocVuRepository snapshots;private final DuLieuChuanBiRepository repo;private final NguCanhHocPhiService contexts;
    private final HocPhiPreviewService preview;private final ObjectMapper json;
    public ChotDuLieuService(DotXetRepository rounds,TruyVanDotXetService query,QuyTacApDungAccess rules,SnapshotHocVuRepository snapshots,
            DuLieuChuanBiRepository repo,NguCanhHocPhiService contexts,HocPhiPreviewService preview,ObjectMapper json){
        this.rounds=rounds;this.query=query;this.rules=rules;this.snapshots=snapshots;this.repo=repo;this.contexts=contexts;this.preview=preview;this.json=json;
    }
    public void yeuCauReplay(long round,UUID key,HocBongAccess.Actor actor){
        tx();var old=repo.receipt(actor.userId(),key).orElseThrow(()->new HocBongFailure(410,"INPUT_PREPARATION_RETIRED"));
        if(old.getDotXetId()!=round||!"DAU_VAO_DOT".equals(old.getLoai()))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
    }
    public Optional<DuLieuChuanBiDtos.Created> replay(long round,String tag,UUID key,byte[] hash,HocBongAccess.Actor actor){
        tx();HocBongEtagGuard.match(tag,tag);rules.khoaGhi();rounds.khoaGhi();var old=repo.receipt(actor.userId(),key);
        if(old.isEmpty())return Optional.empty();
        var b=old.get();if(b.getDotXetId()!=round||!"DAU_VAO_DOT".equals(b.getLoai())||!MessageDigest.isEqual(hash,b.getRequestHash()))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
        return Optional.of(new DuLieuChuanBiDtos.Created(receipt(round,b.getId()),true));
    }
    public DuLieuChuanBiDtos.Created xacNhan(long round,String tag,UUID key,DuLieuChuanBiDtos.Lenh command,byte[] hash,HocPhiExcelDtos.KetQua file,HocBongAccess.Actor actor){
        var old=replay(round,tag,key,hash,actor);if(old.isPresent())return old.get();
        throw new HocBongFailure(410,"INPUT_PREPARATION_RETIRED");
    }
    public DuLieuChuanBiDtos.Header doc(long round,long id){return header(repo.header(round,id));}
    public DuLieuChuanBiDtos.Receipt timYeuCau(long round,UUID key,HocBongAccess.Actor actor){
        var b=repo.receipt(actor.userId(),key).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));return receipt(round,b.getId());
    }
    public DuLieuChuanBiDtos.Current hienHanh(long round){
        tx();rules.khoaGhi();rounds.khoaGhi();var view=query.detail(round);var pointer=rounds.dotXet(round).getBoDuLieuHienTaiId();
        if(pointer==null)return new DuLieuChuanBiDtos.Current(Long.toString(round),view.etag(),null);
        var b=repo.header(round,pointer);var result=header(b);
        try{
            var academic=snapshots.header(round,b.getAcademicId());var context=contexts.kiemTraHienHanh(view,academic);
            if(!preview.xem(context,null,new int[]{0,1}).semanticRevision().equals(b.getPhienChuanBi()))throw new HocBongFailure(409,"PREPARED_INPUT_STALE");
        }catch(HocBongFailure e){if(e.status()==409||e.status()==404)throw new HocBongFailure(409,"PREPARED_INPUT_STALE");throw e;}
        return new DuLieuChuanBiDtos.Current(Long.toString(round),view.etag(),result);
    }
    public SnapshotHocVuDtos.Page<DuLieuChuanBiDtos.SinhVien> sinhVien(long round,long batch,int[] page){
        doc(round,batch);var rows=snapshots.sinhVien(batch,null,page[0],page[1]).stream().map(s->new DuLieuChuanBiDtos.SinhVien(s.getSinhVienId().toString(),s.getMssv(),s.getHoTen(),s.getChuongTrinhId().toString(),s.getNganhQuocGiaId().toString(),money(s.getDiemTbHb()),money(s.getDrl()),s.getDuDieuKienTotNghiep(),s.getLoaiCtdt(),s.getLyDoKhongXet(),s.getAcademicSnapshotId().toString(),s.getHocPhiPhienId().toString(),money(s.getHocPhiDaNop()),s.getNguonHocPhi())).toList();
        return new SnapshotHocVuDtos.Page<>(rows,page[0],page[1],snapshots.countSinhVien(batch,null));
    }
    public SnapshotHocVuDtos.Page<SnapshotHocVuDtos.HocPhan> hocPhan(long round,long batch,long student,int[] page){
        doc(round,batch);var s=snapshots.sinhVien(batch,student);long academic=s.getAcademicSnapshotId();
        return new SnapshotHocVuDtos.Page<>(snapshots.hocPhan(academic,page[0],page[1]).stream().map(SnapshotHocVuMapper::hocPhan).toList(),page[0],page[1],snapshots.countHocPhan(academic));
    }
    private DuLieuChuanBiDtos.Receipt receipt(long round,long id){var body=doc(round,id);return new DuLieuChuanBiDtos.Receipt(body,query.detail(round).etag());}
    private DuLieuChuanBiDtos.Header header(LanDongBoHocBong b){
        try{var format=json.readTree(b.getNhapHocPhiJson()).path("manifestVersion");if(!format.isIntegralNumber()||!format.canConvertToInt()||format.intValue()!=1)throw new IllegalStateException("Unsupported prepared input version");}
        catch(java.io.IOException|IllegalArgumentException e){throw new IllegalStateException("Invalid prepared input metadata",e);}
        return new DuLieuChuanBiDtos.Header(b.getId().toString(),b.getDotXetId().toString(),b.getHocKyId().toString(),b.getHocKyNguonId().toString(),b.getAcademicId().toString(),b.getInputRevision(),b.getPhamViId().toString(),b.getQuyTacId().toString(),b.getPhienChuanBi(),b.getSoSinhVien(),b.getSoHocPhan(),b.getSoKhongXet(),b.getSoHocPhi(),b.getTrangThai(),b.getTaoLuc().toString());
    }
    private static String money(java.math.BigDecimal n){return n==null?null:n.stripTrailingZeros().toPlainString();}
    private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Prepared input requires caller transaction");}
}
