package pbl6.ctsv.hocbong.api;

import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiDotXetDtos;

/** Local HB consumers call after authorization, inside their HocBongAccess transaction.
 * Revalidate after external I/O, before saving; never retain database locks across network calls.
 * The returned whitelist is the saved context, not a prepared academic/tuition snapshot.
 */
public interface NguCanhChuanBiDotXetAccess {
    ChuanBiDotXetDtos.NguCanh yeuCauHienHanh(long dotXetId, String etagDotXetDuKien);
}
