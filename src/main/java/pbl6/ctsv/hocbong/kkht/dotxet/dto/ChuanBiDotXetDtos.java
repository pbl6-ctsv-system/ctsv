package pbl6.ctsv.hocbong.kkht.dotxet.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import java.util.Objects;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;

public final class ChuanBiDotXetDtos {
    private ChuanBiDotXetDtos() {}

    @JsonPropertyOrder({"round", "roundEtag", "scope"})
    public record NguCanh(
            @JsonProperty("round") DotXetDtos.ChiTietDotXet dotXet,
            @JsonProperty("roundEtag") String etagDotXet,
            @JsonProperty("scope") PhamViDtos.ProgramVersion phamVi) {
        public NguCanh {
            Objects.requireNonNull(dotXet);
            Objects.requireNonNull(etagDotXet);
            Objects.requireNonNull(phamVi);
            phamVi = new PhamViDtos.ProgramVersion(phamVi.formatVersion(), phamVi.id(), phamVi.revision(),
                    phamVi.mode(), phamVi.catalogRevision(), phamVi.membershipRevision(),
                    List.copyOf(phamVi.groups()), phamVi.createdAt(), phamVi.createdBy());
        }
    }

    public record View(NguCanh body, String etag) {}
}
