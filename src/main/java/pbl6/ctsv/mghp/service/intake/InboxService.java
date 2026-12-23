package pbl6.ctsv.mghp.service.intake;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeNotification;
import pbl6.ctsv.mghp.entity.intake.IntakeRecipient;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class InboxService {

    private final IntakeRepository intakeRepository;

    private final Clock clock;

    public InboxService(IntakeRepository intakeRepository, Clock clock) {
        this.intakeRepository = intakeRepository;
        this.clock = clock;
    }

    public void publish(IntakeApplication application, long actor, long owner, String title, OffsetDateTime now) {
        publish(application, actor, owner, title, now, null);
    }

    public void publish(IntakeApplication application, long actor, long owner, String title, OffsetDateTime now,
            IntakeSupplement supplement) {
        var notice = new IntakeNotification();
        notice.module = "MGHP";
        notice.title = title;
        notice.content = title + " " + application.code + ".";
        notice.category = "mghp";
        notice.objectType = "mghp_ho_so";
        notice.objectId = application.id.toString();
        notice.actionUrl = "/mghp/ho-so?ho-so=" + application.id;
        notice.status = "published";
        notice.publishedAt = now;
        notice.createdAt = now;
        notice.createdBy = actor;
        if (supplement != null) {
            notice.objectType = "mghp_yeu_cau_bo_sung";
            notice.objectId = supplement.id.toString();
            notice.actionUrl = "/mghp/ho-so?bo-sung=" + supplement.id;
            notice.deadline = supplement.deadline;
        }
        intakeRepository.save(notice);
        var recipient = new IntakeRecipient();
        recipient.notificationId = notice.id;
        recipient.userId = owner;
        recipient.createdAt = now;
        intakeRepository.save(recipient);
    }

    public Object list(long actor, boolean unread, int page, int size) {
        var now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        var items = intakeRepository.findPublishedInbox(actor, unread, now, (long) page * size, size)
            .stream()
            .map(entry -> item(entry.notification(), entry.recipient()))
            .toList();
        long count = intakeRepository.countPublishedInbox(actor, unread, now);
        return Map.of("items", items, "page", page, "size", size, "totalElements", count);
    }

    public Object read(long actor, long id) {
        var now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        var rows = intakeRepository.findNguoiNhanThongBaoForInboxRead(actor, id, now);
        if (rows.size() != 1)
            throw IntakeProblem.missing();
        var recipient = intakeRepository.find(IntakeRecipient.class, (Long) rows.getFirst().get("id"));
        if (recipient.readAt == null) {
            recipient.readAt = now.withNano((now.getNano() / 100) * 100);
            intakeRepository.flush();
        }
        return map("notificationId", id, "readAt", recipient.readAt);
    }

    private Map<String, Object> item(IntakeNotification n, IntakeRecipient r) {
        String supplementAction = "mghp_yeu_cau_bo_sung".equals(n.objectType) && n.objectId != null
                && n.objectId.matches("[1-9][0-9]*") ? "/mghp/ho-so?bo-sung=" + n.objectId : null;
        String applicationAction = "mghp_ho_so".equals(n.objectType) && n.objectId != null
                && n.objectId.matches("[1-9][0-9]*") ? "/mghp/ho-so?ho-so=" + n.objectId : null;
        String action = applicationAction != null
                && (applicationAction.equals(n.actionUrl) || "/mghp".equals(n.actionUrl)) ? applicationAction
                        : supplementAction != null && supplementAction.equals(n.actionUrl) ? supplementAction : null;
        if (action == null && "mghp_yeu_cau_bo_sung".equals(n.objectType) && n.objectId != null
                && n.objectId.matches("[1-9][0-9]*") && n.actionUrl != null
                && n.actionUrl.matches("/mghp/minh-chung\\?yeu-cau=" + n.objectId + "&phien-ban=[1-9][0-9]*"))
            action = n.actionUrl;
        String signingAction = "yeu_cau_ky".equals(n.objectType) && n.objectId != null
                && n.objectId.matches("[1-9][0-9]*") ? "/mghp/ky-so?yeu-cau=" + n.objectId : null;
        if (action == null && signingAction != null && signingAction.equals(n.actionUrl))
            action = signingAction;
        if (action == null && "mghp_cong_bo".equals(n.objectType) && "/mghp/ket-qua-cua-toi".equals(n.actionUrl))
            action = n.actionUrl;
        return map("id", n.id, "title", n.title, "content", n.content, "category", n.category, "actionUrl", action,
                "deadline", n.deadline, "important", n.important, "publishedAt", n.publishedAt, "createdAt",
                n.createdAt, "readAt", r.readAt);
    }

}
