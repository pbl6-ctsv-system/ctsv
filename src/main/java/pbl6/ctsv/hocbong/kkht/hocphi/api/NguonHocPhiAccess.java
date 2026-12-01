package pbl6.ctsv.hocbong.kkht.hocphi.api;

import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.LoNguon;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.YeuCau;

/** Adapter boundary, not a finance HTTP contract. No configured provider is supplied by T04.2.
 * Caller authorizes and captures context first, then leaves SQL TX before invoking the source.
 * Return actual canonical data/provenance or throw on unavailable source; never invent zeroes.
 */
public interface NguonHocPhiAccess {
    LoNguon doc(YeuCau yeuCau);
}
