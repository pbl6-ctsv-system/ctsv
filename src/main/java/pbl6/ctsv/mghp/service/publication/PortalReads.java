package pbl6.ctsv.mghp.service.publication;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PortalReads {

    public final PublicationRepository publicationRepository;

    public final PublicationReads reads;

    public PortalReads(PublicationRepository publicationRepository, PublicationReads reads) {
        this.publicationRepository = publicationRepository;
        this.reads = reads;
    }

    public Map<String, Object> source(long student) {
        var profiles = publicationRepository.findCongSvThongTinSvForPortalSource(student);
        if (profiles.size() != 1)
            throw unavailable();
        return profiles.getFirst();
    }

    public Map<String, Object> profile(long student) {
        var p = new LinkedHashMap<>(source(student));
        p.remove("id");
        return wire(p);
    }

    public List<Map<String, Object>> results(long student, String semester) {
        var profile = source(student);
        var missing = publicationRepository.findKetQuaHocKyForPortalResults(student, semester, semester,
                profile.get("id"));
        if (!missing.isEmpty())
            throw unavailable();
        return publicationRepository
            .findCongSvKetQuaMghpForPortalResults(profile.get("id"), student, semester, semester)
            .stream()
            .map(row -> {
                var out = wire(row);
                out.remove("lineId");
                out.put("rate", row.get("rate") == null ? null : row.get("rate").toString());
                out.put("current", out.remove("currentFlag"));
                out.put("periods",
                        reads.publicPeriods(((Number) row.get("lineId")).longValue(), (String) row.get("policyCode")));
                return out;
            })
            .toList();
    }

    public static IntakeProblem unavailable() {
        return new IntakeProblem(503, "READ_MODEL_UNAVAILABLE", "request");
    }

}
