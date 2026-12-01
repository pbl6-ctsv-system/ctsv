package pbl6.ctsv.hocbong.kkht.hocvu.dto;

import pbl6.ctsv.foundation.api.HocVuHocBongSource;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiDotXetDtos;

/** Internal preparation input; never a completed snapshot or eligibility result. */
public final class HocVuDtos {
    private HocVuDtos() {}
    public record Nguon(ChuanBiDotXetDtos.NguCanh nguCanh,HocVuHocBongSource.DuLieu duLieu) {}
}
