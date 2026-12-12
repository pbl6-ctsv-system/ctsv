package pbl6.ctsv.hocbong.kkht.xet.service;
import java.util.UUID;
/** Integration point for T05.1.4/T06.2. There is deliberately no production implementation yet.
 * Classification/amounts are staged by T05.2/T06.1. A registered implementation must
 * own ranking and the ordered atomic publish, validating every preceding phase.
 * It must independently fence owner/generation/deadline, recheck accepted-work authorization and
 * validate context/funds/coverage before committing. A condition phase alone cannot implement this.
 */
public interface HoanTatQuyTrinh {
 String phienBan();
 default boolean hoTro(String version){return phienBan().equals(version);}
 void hoanTat(long lanXetId,long generation,UUID owner);
}
