package pbl6.ctsv.shcn.lichhop.reference;

import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.Permissions;

public interface LichHopReference {
    Permissions permissions(FoundationAccess.Identity identity);
    long sourceId();
}
