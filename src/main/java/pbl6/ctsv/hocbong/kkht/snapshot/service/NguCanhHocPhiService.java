package pbl6.ctsv.hocbong.kkht.snapshot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiDotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPhienService;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.LanDongBoHocBong;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.SnapshotSinhVien;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.HocVuSnapshotValidator;

/** Reconciles an explicitly selected immutable academic component with current authorized inputs. */
public class NguCanhHocPhiService {
    private final HocVuService academic;private final HocVuHocBongSource rawSource;private final AcademicSemesterSource semesters;
    private final SnapshotHocVuRepository snapshots;private final QuyTacApDungAccess rules;private final HocPhiPhienService fees;private final ObjectMapper json;
    public NguCanhHocPhiService(HocVuService academic,HocVuHocBongSource rawSource,AcademicSemesterSource semesters,
            SnapshotHocVuRepository snapshots,QuyTacApDungAccess rules,HocPhiPhienService fees,ObjectMapper json){
        this.academic=academic;this.rawSource=rawSource;this.semesters=semesters;this.snapshots=snapshots;this.rules=rules;this.fees=fees;
        this.json=json.copy().enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }
    public NguCanh doc(long round,String tag,long academicId){
        var source=academic.doc(round,tag);var b=snapshots.header(round,academicId);
        return validate(source.nguCanh(),b,source.duLieu());
    }
    /** Read-only current inspection uses the same frozen basis without an edit/active-run guard. Caller holds fences. */
    public NguCanh kiemTraHienHanh(DotXetDtos.View current,LanDongBoHocBong b){
        ChuanBiDotXetDtos.NguCanh saved;
        try{saved=json.readValue(b.getNguCanhJson(),ChuanBiDotXetDtos.NguCanh.class);}catch(Exception e){throw stale();}
        var context=new ChuanBiDotXetDtos.NguCanh(current.body(),current.etag(),saved.phamVi());
        var programmes=context.phamVi().groups().stream().map(g->Long.parseLong(g.programId())).sorted().toList();
        return validate(context,b,rawSource.doc(Long.parseLong(current.body().hocKyNguonId()),programmes));
    }
    private NguCanh validate(ChuanBiDotXetDtos.NguCanh context,LanDongBoHocBong b,HocVuHocBongSource.DuLieu source){
        var r=context.dotXet();var policy=rules.chup(Long.parseLong(r.phienQuyTacId()));
        if(b.getHocKyId()!=Long.parseLong(r.hocKy().id())||b.getHocKyNguonId()!=Long.parseLong(r.hocKyNguonId())
                ||b.getPhamViId()!=Long.parseLong(context.phamVi().id())||b.getQuyTacId()!=Long.parseLong(r.phienQuyTacId())||b.getInputRevision()!=r.inputRevision()
                ||!b.getQuyTacJson().equals(policy.json()))throw stale();
        try{
            var saved=json.readTree(b.getNguCanhJson()).path("round");
            if(!Objects.equals(saved.get("applyGraduationEligibility"),json.valueToTree(r.applyGraduationEligibility()))
                ||!Objects.equals(saved.get("programTypeFilter"),json.valueToTree(r.programTypeFilter())))throw stale();
        }catch(java.io.IOException e){throw stale();}
        if(source==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        if(!Objects.equals(source.phienDuLieu(),b.getPhienNguon())||!Objects.equals(source.phienThanhVien(),b.getPhienThanhVien()))throw stale();
        var rows=snapshots.sinhVien(b.getId(),null,0,Integer.MAX_VALUE);
        if(rows.size()!=b.getSoSinhVien()||!rows.stream().map(SnapshotSinhVien::getSinhVienId).collect(java.util.stream.Collectors.toSet()).equals(source.sinhVien().stream().map(s->s.id()).collect(java.util.stream.Collectors.toSet())))throw stale();
        var profiles=snapshots.hoSo(b.getHocKyId(),rows.stream().map(SnapshotSinhVien::getSinhVienId).toList());
        for(var s:rows){
            var p=profiles.get(s.getSinhVienId());if(p==null||!p.getId().equals(s.getHoSoKyId()))throw stale();
            if(Boolean.TRUE.equals(r.applyGraduationEligibility())&&s.getDiemTbHb()!=null)try{
                var expected=json.readTree(s.getNguonJson()).get(2);
                var actual=json.valueToTree(new HocVuSnapshotValidator.BoSung(p.getDuDieuKienTotNghiep(),p.getNguonTotNghiep(),p.getMocTotNghiep()));
                if(!Objects.equals(expected,actual))throw stale();
            }catch(java.io.IOException e){throw stale();}
        }
        String code=semesters.findById(b.getHocKyNguonId()).filter(s->s.present()&&s.code()!=null).orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE")).code();
        var copied=rows.stream().map(s->new SinhVien(s.getId(),s.getHoSoKyId(),s.getSinhVienId(),s.getHocKyId(),s.getChuongTrinhId(),s.getNganhQuocGiaId(),s.getMssv(),s.getHoTen(),s.getLoaiCtdt(),s.getDiemTbHb(),s.getDrl(),s.getDuDieuKienTotNghiep(),s.getLyDoKhongXet(),s.getNguonJson())).toList();
        return new NguCanh(context,b.getId(),b.getPhienChuanBi(),b.getPhienNguon(),b.getQuyTacJson(),code,b.getSoHocPhan(),copied,fees.hienTai(b.getHocKyId(),copied.stream().map(SinhVien::id).toList()));
    }
    private static HocBongFailure stale(){return new HocBongFailure(409,"ACADEMIC_SNAPSHOT_STALE");}
}
