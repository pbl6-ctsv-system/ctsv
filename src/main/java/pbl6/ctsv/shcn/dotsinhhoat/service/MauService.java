package pbl6.ctsv.shcn.dotsinhhoat.service;

import java.time.*;
import java.util.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.entity.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.reference.DotReference;
import pbl6.ctsv.shcn.dotsinhhoat.validation.*;

/** All methods are called inside DotService.execute: same Auth, permissions and SQL transaction. */
public final class MauService {
    public record PdfPreview(MauDTO template, String tenHocKy, String namHoc, String bieuMau) {
    }

    private final DotRepository dots;
    private final MauRepository templates;
    private final MauRequests validator;
    private final Clock clock;
    private final DotReference reference;

    public MauService(DotRepository dots, MauRepository templates, MauRequests validator, Clock clock,
            DotReference reference) {
        this.dots = dots;
        this.templates = templates;
        this.validator = validator;
        this.clock = clock;
        this.reference = reference;
    }

    private static boolean writable(DotSinhHoat root) {
        try {
            DotService.writable(root);
            return true;
        } catch (DotFailure e) {
            if (e.code().equals("STATE_CONFLICT"))
                return false;
            throw e;
        }
    }

    public PdfPreview preview(long dot, Input input, DotService.Actor actor) {
        return preview(dot, input, actor, null);
    }

    public PdfPreview preview(long dot, Input input, DotService.Actor actor, String formCode) {
        validator.previewForm(formCode);
        var root = dots.find(dot, false);
        var saved = read(dot, actor);
        if (input == null && !saved.daCoMau())
            throw new DotFailure(409, "STATE_CONFLICT");
        var selected = saved;
        if (input != null) {
            if (!Arrays.equals(root.getPhienBanGhi(), input.expectedVersion()))
                throw new DotFailure(409, "VERSION_CONFLICT");
            validator.validate(input);
            selected = new MauDTO(saved.id(), saved.dotId(), saved.dotVersion(), true, saved.duocSua(),
                    input.tenMau(), saved.trangThai(), input.muc(), saved.danhMuc(),
                    input.cauHinhHanhChinh() == null ? saved.cauHinhHanhChinh() : input.cauHinhHanhChinh());
        }
        var info = dots.information(root);
        String code = formCode != null ? formCode
                : selected.cauHinhHanhChinh() == null ? "BM_CNL_01" : selected.cauHinhHanhChinh().maBieuMau();
        return new PdfPreview(selected, reference.semesterName(root.getMaHocKy()), info.namHoc(), code);
    }

    public void requirePreviewVersion(long dot, String version) {
        if (!Base64.getEncoder().encodeToString(dots.find(dot, false).getPhienBanGhi()).equals(version))
            throw new DotFailure(409, "VERSION_CONFLICT");
    }

    public MauDTO read(long dot, DotService.Actor actor) {
        var root = dots.find(dot, false);
        var template = templates.find(dot);
        var items = template == null ? List.<Muc>of() : templates.sections(template.id());
        if (template != null) {
            try {
                validator.validateConfiguration(items);
            } catch (DotFailure e) {
                throw new IllegalStateException("Stored template is not valid", e);
            }
        }
        return new MauDTO(template == null ? null : template.id().toString(), Long.toString(dot),
                Base64.getEncoder().encodeToString(root.getPhienBanGhi()), template != null,
                actor.permissions().prepare() && writable(root)
                        && (template == null || !template.state().equals("DA_KHOA")),
                template == null ? null : template.name(), template == null ? null : template.state(), items,
                TemplateDictionary.CATALOG, templates.administrative(template));
    }

    // Caller already created/locked and versioned the root inside DotService.execute.
    public void saveWithRound(long dot, Draft draft, DotService.Actor actor) {
        var root = dots.find(dot, false);
        DotService.writable(root);
        dots.requireNotScheduling(dot);
        validator.validate(draft);
        var existing = templates.find(dot);
        if (existing != null && existing.state().equals("DA_KHOA"))
            throw new DotFailure(409, "STATE_CONFLICT");
        var admin = draft.cauHinhHanhChinh() == null ? HanhChinh.defaults() : draft.cauHinhHanhChinh();
        if (admin.lanSinhHoat().isBlank())
            admin = new HanhChinh(admin.maBieuMau(), admin.tieuDe(),
                    Long.toString(Math.max(1L, dots.countInSemester(root.getMaHocKy()))), admin.kinhGui(),
                    admin.canCuThongBao());
        templates.save(dot,
                validator.forPersistence(new Input(new byte[8], draft.tenMau(), draft.muc(), admin)),
                actor.identity().principal().accountId().toString(), OffsetDateTime.now(clock));
        dots.audit(actor.identity().userId(),
                existing == null ? "SHCN_TEMPLATE_CREATE" : "SHCN_TEMPLATE_UPDATE", dot);
    }

    public MauDTO save(long dot, Input input, DotService.Actor actor) {
        var root = dots.find(dot, true);
        if (!Arrays.equals(root.getPhienBanGhi(), input.expectedVersion()))
            throw new DotFailure(409, "VERSION_CONFLICT");
        DotService.writable(root);
        dots.requireNotScheduling(dot);
        var existing = templates.find(dot);
        if (existing != null && existing.state().equals("DA_KHOA"))
            throw new DotFailure(409, "STATE_CONFLICT");
        validator.validate(input);
        var now = OffsetDateTime.now(clock);
        templates.compareAndTouch(dot, input.expectedVersion(), now);
        templates.save(dot, validator.forPersistence(input),
                actor.identity().principal().accountId().toString(), now);
        dots.audit(actor.identity().userId(),
                existing == null ? "SHCN_TEMPLATE_CREATE" : "SHCN_TEMPLATE_UPDATE", dot);
        return read(dot, actor);
    }

    public MauDTO patchAdministrative(long dot, HanhChinhPatch input, DotService.Actor actor) {
        var root = dots.find(dot, true);
        if (!Arrays.equals(root.getPhienBanGhi(), input.expectedVersion()))
            throw new DotFailure(409, "VERSION_CONFLICT");
        if (!Set.of("NHAP", "BI_TRA_LAI", "DA_DUYET_KY").contains(root.getTrangThai())
                || root.getNgayPhatHanh() != null)
            throw new DotFailure(409, "STATE_CONFLICT");
        dots.requireNotScheduling(dot);
        var template = templates.find(dot);
        if (template == null || "DA_KHOA".equals(template.state()))
            throw new DotFailure(409, "STATE_CONFLICT");
        var previous = templates.administrative(template);
        var configuration = new HanhChinh("BM_CNL_01", previous.tieuDe(), previous.lanSinhHoat(),
                previous.kinhGui(), input.canCuThongBao());
        templates.patchAdministrative(dot, input.expectedVersion(), configuration,
                actor.identity().principal().accountId().toString(), OffsetDateTime.now(clock));
        dots.audit(actor.identity().userId(), "SHCN_TEMPLATE_ADMIN_UPDATE", dot);
        return read(dot, actor);
    }
}
