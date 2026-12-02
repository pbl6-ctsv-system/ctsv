package pbl6.ctsv.hocbong.kkht.dotxet.service;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.mapper.DotXetMapper;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
/** Root/list representations. All locks and mapping execute in the caller transaction. */
public class TruyVanDotXetService {
    private final DotXetRepository repo;private final HocKyRepository hocKyRepo;private final HocKyService hocKy;private final ObjectMapper json;private final PhamViService phamVi;
    public TruyVanDotXetService(DotXetRepository repo,HocKyRepository hocKyRepo,HocKyService hocKy,PhamViService phamVi,ObjectMapper json){this.repo=repo;this.hocKyRepo=hocKyRepo;this.hocKy=hocKy;this.json=json;this.phamVi=phamVi;}
    public DotXetDtos.Page<DotXetDtos.TomTatDotXet> list(Long hocKyId,Long hocKyNguonId,Integer number,int[] page) {
        if(hocKyId!=null&&hocKyNguonId!=null) throw HocBongFailure.invalid("semesterId");
        if(hocKyNguonId!=null){var id=hocKy.periodId(hocKyNguonId);if(id.isEmpty())return new DotXetDtos.Page<>(List.of(),page[0],page[1],0);hocKyId=id.get();}
        var result=repo.list(hocKyId,number,page);
        return new DotXetDtos.Page<>(result.items().stream().map(r->DotXetMapper.summary(r.dotXet(),r.hocKy(),r.anhXa())).toList(),result.page(),result.size(),result.totalElements());
    }
    public DotXetDtos.View detail(long id) {
        byte[] version=repo.khoaDotXet(id);
        var row=repo.dotXet(id);
        if(row.getHocKyFoundationId()!=null)throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        var body=DotXetMapper.detail(row,hocKyRepo.hocKy(row.getHocKyId()),hocKyRepo.anhXa(row.getSourceMappingId()));
        return new DotXetDtos.View(body,DotXetMapper.tag(id,version,body,json));
    }
    public DotXetDtos.CreationLookup lookup(UUID key,HocBongAccess.Actor actor) {
        var row=repo.timLenhTao(actor.userId(),key).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
        return new DotXetDtos.CreationLookup(key.toString(),row.getId().toString());
    }
    public PhamViDtos.View phamVi(long dotXet) {
        var parent=detail(dotXet);
        return new PhamViDtos.View(Long.toString(dotXet),parent.etag(),phamVi.version(repo.dotXet(dotXet).getPhamViHienTaiId()));
    }
}
