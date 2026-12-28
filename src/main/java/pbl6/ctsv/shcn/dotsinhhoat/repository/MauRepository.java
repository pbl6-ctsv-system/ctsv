package pbl6.ctsv.shcn.dotsinhhoat.repository;

import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.entity.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;

public class MauRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public MauRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        this.em = em;
        this.jdbc = jdbc;
        this.json = json.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN template requires transaction");
    }

    public MauBienBan find(long dot) {
        tx();
        return em.createQuery("select m from MauBienBan m where m.maDot=:id", MauBienBan.class)
                .setParameter("id", dot).getResultList().stream().findFirst().orElse(null);
    }

    private List<MucBienBan> rows(long template) {
        return em.createQuery("select m from MucBienBan m where m.maMau=:id order by m.thuTu", MucBienBan.class)
                .setParameter("id", template).getResultList();
    }

    public List<Muc> sections(long template) {
        tx();
        return rows(template).stream().map(m -> {
            try {
                return m.dto(List.of(json.readValue(m.fields(), Truong[].class)));
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Invalid stored SHCN template configuration", e);
            }
        }).toList();
    }

    public HanhChinh administrative(MauBienBan template) {
        tx();
        if (template == null || template.getCauHinhHanhChinh() == null)
            return HanhChinh.defaults();
        try {
            return new pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests()
                    .administrative(json.readTree(template.getCauHinhHanhChinh()));
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Invalid stored administrative configuration", e);
        }
    }

    private String serialize(HanhChinh configuration) {
        try {
            return json.writeValueAsString(configuration);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot serialize administrative configuration", e);
        }
    }

    public void patchAdministrative(long dot, byte[] version, HanhChinh configuration, String actor,
            OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai IN('NHAP','BI_TRA_LAI','DA_DUYET_KY') AND ngay_phat_hanh IS NULL",
                now, dot, version);
        if (changed != 1)
            throw new DotFailure(409, "VERSION_CONFLICT");
        changed = jdbc.update(
                "UPDATE shcn.shcn_mau_bien_ban SET cau_hinh_hanh_chinh=?,ma_nguoi_cap_nhat=?,ngay_cap_nhat=? WHERE ma_dot=? AND trang_thai<>'DA_KHOA'",
                serialize(configuration), actor, now, dot);
        if (changed != 1)
            throw new DotFailure(409, "STATE_CONFLICT");
        em.clear();
    }

    public void compareAndTouch(long dot, byte[] version, OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update("""
   UPDATE shcn.shcn_dot_sinh_hoat SET ngay_cap_nhat=?
   WHERE id=? AND phien_ban_ghi=? AND trang_thai IN('NHAP','BI_TRA_LAI')
    AND ngay_phat_hanh IS NULL
   """, now, dot, version);
        if (changed != 1)
            throw new DotFailure(409, "VERSION_CONFLICT");
        em.clear();
    }

    public void save(long dot, Input input, String actor, OffsetDateTime now) {
        tx();
        var template = find(dot);
        if (template == null) {
            template = MauBienBan.create(dot, input.tenMau(), actor, now);
            template.setCauHinhHanhChinh(serialize(
                    (input.cauHinhHanhChinh() == null ? HanhChinh.defaults() : input.cauHinhHanhChinh())
                            .forClassTemplate()));
            em.persist(template);
            em.flush();
        } else {
            if ("DA_KHOA".equals(template.state()))
                throw new DotFailure(409, "STATE_CONFLICT");
            template.configure(input.tenMau(), actor, now);
            em.flush();
        }
        var configuration = input.cauHinhHanhChinh() == null ? administrative(template)
                : input.cauHinhHanhChinh();
        template.setCauHinhHanhChinh(serialize(configuration.forClassTemplate()));
        em.flush();
        var old = rows(template.id());
        var byKey = new HashMap<String, MucBienBan>();
        int max = old.stream().mapToInt(MucBienBan::order).max().orElse(0);
        if ((long) max + old.size() + 1 > Integer.MAX_VALUE)
            throw new IllegalStateException("Invalid stored section order");
        for (int i = 0; i < old.size(); i++) {
            var row = old.get(i);
            row.temporaryOrder(max + i + 1);
            em.flush();
            byKey.put(row.key(), row);
        }
        var wanted = new HashSet<String>();
        for (var m : input.muc())
            wanted.add(m.maMuc());
        for (var row : old)
            if (!wanted.contains(row.key()))
                em.remove(row);
        em.flush();
        for (var m : input.muc()) {
            final String fields;
            try {
                fields = json.writeValueAsString(m.cauHinhTruong());
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Cannot serialize template", e);
            }
            var row = byKey.get(m.maMuc());
            if (row == null)
                em.persist(MucBienBan.create(template.id(), m, fields, now));
            else
                row.configure(m, fields, now);
        }
        em.flush();
        em.clear();
    }
}
