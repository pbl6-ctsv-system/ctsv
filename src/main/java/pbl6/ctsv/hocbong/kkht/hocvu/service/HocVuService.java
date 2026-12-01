package pbl6.ctsv.hocbong.kkht.hocvu.service;

import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.api.NguCanhChuanBiDotXetAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocvu.dto.HocVuDtos;

/** Foundation consumer in the authorized caller transaction; no snapshot writes or assessment. */
public class HocVuService {
    private final NguCanhChuanBiDotXetAccess nguCanh;
    private final HocVuHocBongSource source;
    public HocVuService(NguCanhChuanBiDotXetAccess nguCanh,HocVuHocBongSource source){this.nguCanh=nguCanh;this.source=source;}
    public HocVuDtos.Nguon doc(long dotXetId,String etagDuKien){
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Academic preparation requires the caller transaction");
        var context=nguCanh.yeuCauHienHanh(dotXetId,etagDuKien);
        var selected=new HashMap<Long,Long>();
        context.phamVi().groups().forEach(g->selected.put(Long.parseLong(g.programId()),Long.parseLong(g.nationalMajorId())));
        long semester=Long.parseLong(context.dotXet().hocKyNguonId());
        var data=source.doc(semester,selected.keySet().stream().sorted().toList());
        if(data==null||data.hocKyNguonId()!=semester||data.phienDuLieu()==null||!data.phienDuLieu().matches("[A-Za-z0-9_-]{43}"))throw unavailable();
        if(!Objects.equals(data.phienThanhVien(),context.phamVi().membershipRevision()))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        var programmes=new HashSet<Long>();
        for(var programme:data.chuongTrinh()){
            if(!selected.containsKey(programme.id())||!programmes.add(programme.id()))throw unavailable();
            if(!Objects.equals(selected.get(programme.id()),programme.nganhQuocGiaId()))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        }
        if(!programmes.equals(selected.keySet()))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        var students=new HashSet<Long>();
        for(var student:data.sinhVien()){
            if(!selected.containsKey(student.chuongTrinhId())||!students.add(student.id()))throw unavailable();
            if(!Objects.equals(selected.get(student.chuongTrinhId()),student.nganhQuocGiaId()))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        }
        var counts=new HashMap<Long,Integer>();
        data.sinhVien().forEach(s->counts.merge(s.chuongTrinhId(),1,Integer::sum));
        if(context.phamVi().groups().stream().anyMatch(g->counts.getOrDefault(Long.parseLong(g.programId()),0)!=g.studentCount()))throw unavailable();
        if(data.hocVu().stream().anyMatch(r->!students.contains(r.sinhVienId()))
                ||data.diemHocPhan().stream().anyMatch(r->!students.contains(r.sinhVienId())))throw unavailable();
        return new HocVuDtos.Nguon(context,data);
    }
    private static HocBongFailure unavailable(){return new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
}
