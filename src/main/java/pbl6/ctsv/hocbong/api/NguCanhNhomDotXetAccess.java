package pbl6.ctsv.hocbong.api;

import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiNhomDtos;

/** Authorized caller owns the local transaction. Recheck the round tag before using live facts. */
public interface NguCanhNhomDotXetAccess {
    ChuanBiNhomDtos.NguCanh yeuCauHienHanh(long dotXetId,String etagDotXet);
}
