package pbl6.ctsv.hocbong.kkht.phamvi.mapper;

import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import java.util.*;
/** Historical snapshots only; never reconstruct labels from Foundation. */
public final class PhamViMapper {
    public static PhamViDtos.PhamViDaLuu version(PhienPhamViDotXet row,List<NhomPhamVi> stored) {

        if(row.getFormatVersion()==3) {
            var groups=stored.stream().map(g->new PhamViDtos.ProgramGroup(""+g.getNationalMajorId(),g.getMajorCode(),g.getMajorName(),""+g.getProgramId(),g.getProgramCode(),g.getProgramName(),g.getProgramType(),""+g.getProgramStartSemesterId(),g.getProgramStartSemesterCode(),g.getStudentCount())).toList();
            return new PhamViDtos.ProgramVersion(3,""+row.getId(),row.getRevision(),row.getMode(),row.getCatalogRevision(),row.getMembershipRevision(),groups,row.getCreatedAt().toString(),""+row.getCreatedBy());
        }
        List<? extends PhamViDtos.SnapshotGroup> groups;
        if(row.getFormatVersion()==1) groups=stored.stream().map(g->new PhamViDtos.Group(""+g.getCohortId(),g.getCohortCode(),""+g.getMajorId(),g.getMajorCode(),g.getMajorName(),g.getStudentCount())).toList();
        else groups=stored.stream().map(g->new PhamViDtos.GroupV2(""+g.getCohortId(),g.getCohortCode(),""+g.getNationalMajorId(),g.getMajorCode(),g.getMajorName(),""+g.getProgramId(),g.getProgramCode(),g.getProgramName(),null,g.getStudentCount())).toList();
        return new PhamViDtos.Version(row.getFormatVersion(),""+row.getId(),row.getRevision(),row.getMode(),row.getCatalogRevision(),groups,row.getCreatedAt().toString(),""+row.getCreatedBy());
    }
    private PhamViMapper(){}
}
