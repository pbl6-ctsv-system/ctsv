package pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.List;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom;

public final class QuyDtos {
    public record Phien(String id,int version,String previousVersionId,int studentCount,String totalTuition,
            String openingBalance,String generatedFund,String budget,String sourceRevision,JsonNode basis,String createdBy,OffsetDateTime createdAt) {}
    public record Quy(String rootId,String semesterId,String cohortId,String groupId,String sourceOpeningBalance,Phien current,boolean needsConfirmation) {}
    public record ChiTietNhom(Nhom group,Quy fund,String fundEtag) {}
    public record DanhSach(String roundEtag,String semesterId,List<ChiTietNhom> groups) {public DanhSach {groups=List.copyOf(groups);} }
    public record XemTruoc(Nhom group,String fundEtag,String roundEtag,String previewRevision,int studentCount,String totalTuition,
            String openingBalance,String generatedFund,String budget,String currentVersionId,
            List<pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator.BoQua> excludedStudents,boolean confirmationRequired) {
        public XemTruoc{excludedStudents=List.copyOf(excludedStudents);}
        public XemTruoc(Nhom group,String fundEtag,String roundEtag,String previewRevision,int studentCount,String totalTuition,
                String openingBalance,String generatedFund,String budget,String currentVersionId,
                List<pbl6.ctsv.hocbong.kkht.cauhinh.quy.validation.CanCuQuyValidator.BoQua> excludedStudents){
            this(group,fundEtag,roundEtag,previewRevision,studentCount,totalTuition,openingBalance,generatedFund,budget,currentVersionId,excludedStudents,true);
        }
        public XemTruoc(Nhom group,String fundEtag,String roundEtag,String previewRevision,int studentCount,String totalTuition,
                String openingBalance,String generatedFund,String budget,String currentVersionId){
            this(group,fundEtag,roundEtag,previewRevision,studentCount,totalTuition,openingBalance,generatedFund,budget,currentVersionId,List.of());
        }
    }
    public record DaLuu(Quy fund,String fundEtag,boolean changed) {}
    public record LichSu(List<Phien> items,int page,int size,long totalElements) {public LichSu {items=List.copyOf(items);} }
    public record View(Phien body,String etag) {}
    private QuyDtos() {}
}
