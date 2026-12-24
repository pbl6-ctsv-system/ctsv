package pbl6.ctsv.hocbong.kkht.banxuat.config;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.StudentClassSource;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class BanXuatCuoiConfiguration {
 @Bean BanXuatCuoiExcel banXuatCuoiExcel(){return new BanXuatCuoiExcel();}
 @Bean BanXuatCuoiService banXuatCuoiService(HoiDongService council,HoiDongRepository decisions,KiemTraRepository reviews,LanXetRepository runs,KetQuaRepository rows,KetQuaHoanTatService proofs,DotXetRepository rounds,HocKyHeThongService semesters,StudentClassSource classes){return new BanXuatCuoiService(council,decisions,reviews,runs,rows,proofs,rounds,semesters,classes);}
}
