package pbl6.ctsv.hocbong.kkht.hocphi.dto;

import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiDotXetDtos;

/** Typed preparation data, separate from Entities and untrusted HTTP rows. */
public final class HocPhiChuanBiDtos {
    private HocPhiChuanBiDtos(){}
    public record SinhVien(long snapshotId,long hoSoKyId,long id,long hocKyId,long chuongTrinhId,long nganhId,
        String mssv,String hoTen,String loaiCtdt,BigDecimal diemTb,BigDecimal drl,Boolean totNghiep,String lyDo,String nguonJson){}
    public record Phien(long id,long sinhVienId,long hocKyId,int phien,BigDecimal soTien,String nguon,String profile,String digest,String nguonJson){}
    public record NguCanh(ChuanBiDotXetDtos.NguCanh dot,long academicId,String academicRevision,String sourceRevision,
        String quyTacJson,String maHocKy,int courseCount,List<SinhVien> sinhVien,Map<Long,Phien> phienHocPhi){
        public NguCanh {sinhVien=List.copyOf(sinhVien);phienHocPhi=Map.copyOf(phienHocPhi);}
    }
    public record Loi(Integer row,String studentId,String field,String code){}
    public record LuaChon(long sinhVienId,Long phienId,BigDecimal soTien,String nguon,String profile,String digest,String nguonJson){}
    public record Dong(String studentId,String studentCode,String programId,String notAssessedReason,
        String tuitionVersionId,String paidTuition,String source,List<String> issues){public Dong{issues=List.copyOf(issues);}}
    public record Preview(String roundId,String roundEtag,String academicSnapshotId,String previewRevision,
        String fileHash,String profile,String sourceStatus,int studentCount,int coveredCount,int missingCount,int errorCount,
        boolean canConfirm,List<Dong> items,int page,int size,long totalElements,List<Loi> diagnostics,int diagnosticCount){
        public Preview {items=List.copyOf(items);diagnostics=List.copyOf(diagnostics);}
    }
    public record KeHoach(Preview body,String semanticRevision,List<LuaChon> luaChon){public KeHoach{luaChon=List.copyOf(luaChon);}}
}
