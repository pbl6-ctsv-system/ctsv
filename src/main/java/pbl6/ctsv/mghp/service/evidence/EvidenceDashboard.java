package pbl6.ctsv.mghp.service.evidence;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.evidence.EvidenceDashboardModels;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.evidence.EvidenceDashboardRepository;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceDashboard {

    public final EvidenceDashboardRepository evidenceDashboardRepository;

    public final Clock clock;

    public EvidenceDashboard(EvidenceDashboardRepository evidenceDashboardRepository, Clock clock) {
        this.evidenceDashboardRepository = evidenceDashboardRepository;
        this.clock = clock;
    }

    public Object list(Map<String, String> query) {
        int page = page(query.get("page"), "page", 0, 0, 1000000), size = page(query.get("size"), "size", 20, 1, 100);
        String search = query.get("q");
        if (search != null && search.isBlank())
            search = null;
        if (search != null && search.length() > 128)
            throw IntakeProblem.invalid("q");
        Long semester = query.get("semesterId") == null ? null : id(query.get("semesterId"), "semesterId");
        Long type = query.get("typeId") == null ? null : id(query.get("typeId"), "typeId");
        LocalDate due = null;
        if (query.get("due") != null && !query.get("due").isEmpty()) {
            try {
                due = LocalDate.parse(query.get("due"));
            }
            catch (DateTimeException failure) {
                throw IntakeProblem.invalid("due");
            }
        }
        LocalDate today = LocalDate.now(clock);
        String state = query.get("state");
        if (state != null && state.isEmpty())
            state = null;
        if (state != null && !Set
            .of("needed", "waiting", "verification", "satisfied", "unsatisfied", "overdue", "expiring", "paper_expired",
                    "missing_dates")
            .contains(state))
            throw IntakeProblem.invalid("state");
        var filter = new EvidenceDashboardModels.DutyFilter(search, semester, type, query.get("policyCode"), due, state,
                page, size, today, "overdue".equals(state) ? clock.instant().atOffset(ZoneOffset.UTC) : null);
        var rows = evidenceDashboardRepository.findDutyPage(filter);
        return map("items", rows.items().stream().map(IntakeMapping::wire).toList(), "page", page, "size", size,
                "totalElements", rows.total(), "counts", rows.counts().stream().map(IntakeMapping::wire).toList(),
                "today", today);
    }

    public Object options(String search, Long application) {
        if (search == null)
            search = "";
        if (search.length() > 128)
            throw IntakeProblem.invalid("q");
        String like = "%" + search.replace("~", "~~").replace("%", "~%").replace("_", "~_").replace("[", "~[") + "%";
        var roots = evidenceDashboardRepository
            .findHoSoForEvidenceDashboardOptions(application, application, like, like)
            .stream()
            .map(row -> {
                var root = IntakeMapping.wire(row);
                root.put("contexts",
                        evidenceDashboardRepository
                            .findNguCanhCapNhatMinhChungForEvidenceDashboardOptions(row.get("id"))
                            .stream()
                            .map(IntakeMapping::wire)
                            .toList());
                return root;
            })
            .toList();
        return map("applications", roots, "semesters",
                evidenceDashboardRepository.findHocKyForEvidenceDashboardOptions()
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList(),
                "types",
                evidenceDashboardRepository.findLoaiMinhChungForEvidenceDashboardOptions()
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList(),
                "policies",
                evidenceDashboardRepository.findChinhSachForEvidenceDashboardOptions()
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList());
    }

    public Object own(long student, int page, int size) {
        var items = evidenceDashboardRepository
            .findNoiDungBoSungForEvidenceDashboardOwn(student, (long) page * size, size)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
        var total = evidenceDashboardRepository.findYeuCauBoSungForEvidenceDashboardOwn(student).get("total");
        return map("items", items, "page", page, "size", size, "totalElements", total);
    }

    public Object requests(Map<String, String> query) {
        int page = page(query.get("page"), "page", 0, 0, 1000000), size = page(query.get("size"), "size", 20, 1, 100);
        String search = query.get("q");
        if (search != null && search.isBlank())
            search = null;
        if (search != null && search.length() > 128)
            throw IntakeProblem.invalid("q");
        Long semester = query.get("semesterId") == null ? null : id(query.get("semesterId"), "semesterId");
        String state = query.get("state");
        if (state != null && state.isBlank())
            state = null;
        if (state != null && !Set.of("open", "responded", "completed", "cancelled", "expired").contains(state))
            throw IntakeProblem.invalid("state");
        var rows = evidenceDashboardRepository
            .findRequestPage(new EvidenceDashboardModels.RequestFilter(search, semester, state, page, size));
        return map("items", rows.items().stream().map(IntakeMapping::wire).toList(), "page", page, "size", size,
                "totalElements", rows.total());
    }

}
