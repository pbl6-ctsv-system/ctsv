package pbl6.ctsv.hocbong.kkht.dotxet.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos;

public final class ChuanBiNhomDtos {
    public record NguCanh(@JsonProperty("round") DotXetNhomDtos.DotXet dotXet,String roundEtag,
            @JsonProperty("scope") PhamViNhomDtos.PhamVi phamVi) {}
    public record View(NguCanh body,String etag) {}
    private ChuanBiNhomDtos() {}
}
