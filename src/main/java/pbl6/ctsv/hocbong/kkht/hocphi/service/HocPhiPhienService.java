package pbl6.ctsv.hocbong.kkht.hocphi.service;

import java.time.*;
import java.util.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.entity.HocPhiSinhVienKy;
import pbl6.ctsv.hocbong.kkht.hocphi.repository.HocPhiPhienRepository;

/** Confirmed-version ownership; caller retains the policy/round fences and the whole local TX. */
public class HocPhiPhienService {
    private final HocPhiPhienRepository repo;private final Clock clock;
    public HocPhiPhienService(HocPhiPhienRepository repo,Clock clock){this.repo=repo;this.clock=clock;}
    public Map<Long,Phien> hienTai(long semester,List<Long> students){
        tx();var result=new TreeMap<Long,Phien>();repo.hienTai(semester,students).forEach(f->result.put(f.getSinhVienId(),view(f)));return Map.copyOf(result);
    }
    public Map<Long,Phien> luu(NguCanh context,KeHoach plan,long batch,HocBongAccess.Actor actor){
        tx();long semester=Long.parseLong(context.dot().dotXet().hocKy().id());var result=new TreeMap<Long,Phien>();
        for(var selected:plan.luaChon()){
            var old=context.phienHocPhi().get(selected.sinhVienId());
            if(selected.phienId()!=null){
                if(old==null||old.id()!=selected.phienId()||!old.digest().equals(selected.digest()))throw new IllegalStateException("Tuition selection changed before confirmation");
                result.put(old.sinhVienId(),old);continue;
            }
            if(old!=null)throw new IllegalStateException("Spreadsheet cannot overwrite confirmed tuition");
            var f=new HocPhiSinhVienKy();f.setSinhVienId(selected.sinhVienId());f.setHocKyId(semester);f.setPhien(1);
            f.setSoTien(selected.soTien());f.setNguon(selected.nguon());f.setProfile(selected.profile());f.setDigest(selected.digest());f.setNguonJson(selected.nguonJson());
            f.setLanDongBoId(batch);f.setXacNhanBoi(actor.userId());f.setXacNhanLuc(OffsetDateTime.now(clock));repo.persist(f);result.put(f.getSinhVienId(),view(f));
        }return Map.copyOf(result);
    }
    private static Phien view(HocPhiSinhVienKy f){return new Phien(f.getId(),f.getSinhVienId(),f.getHocKyId(),f.getPhien(),f.getSoTien(),f.getNguon(),f.getProfile(),f.getDigest(),f.getNguonJson());}
    private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Tuition versions require caller transaction and fences");}
}
