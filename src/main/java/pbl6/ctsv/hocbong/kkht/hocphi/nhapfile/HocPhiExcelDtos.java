package pbl6.ctsv.hocbong.kkht.hocphi.nhapfile;

import java.math.BigDecimal;
import java.util.List;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.*;

public final class HocPhiExcelDtos {
    private HocPhiExcelDtos() {}
    public record Loi(String cot,String ma) {}
    public record Dong(int soDong,String maSinhVienGoc,String maHocKyGoc,String hocPhiGoc,
            String maSinhVien,String maHocKy,BigDecimal hocPhiDaNop,List<Loi> loi) {
        public Dong {loi=List.copyOf(loi);}
    }
    public record KetQua(String sheet,String profile,String sha256,List<Dong> dong) {
        public KetQua {dong=List.copyOf(dong);}
        public boolean coLoi(){return dong.stream().anyMatch(r->!r.loi().isEmpty());}
        /** An invalid file cannot silently become a successful canonical source batch. */
        public LoNguon sangLoNguon(){
            if(coLoi())throw new IllegalStateException("Resolve spreadsheet errors before using tuition data");
            return new LoNguon("EXCEL_HOC_PHI",profile,sha256,null,dong.stream().map(r->
                new DongNguon(r.soDong(),r.maSinhVien(),r.maHocKy(),r.hocPhiDaNop(),sha256+":"+sheet+":"+r.soDong())).toList());
        }
    }
    public static final class FileFailure extends IllegalArgumentException {
        private final String code;
        public FileFailure(String code){super(code);this.code=code;}
        public FileFailure(String code,Throwable cause){super(code,cause);this.code=code;}
        public String code(){return code;}
    }
}
