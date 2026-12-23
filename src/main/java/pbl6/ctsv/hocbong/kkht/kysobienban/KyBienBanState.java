package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Detached workflow state projected from the shared signing ledger. Never a separate HB table. */
public final class KyBienBanState {
    private KyBienBanState() {}
    public static class Request {
        Long id;
        long review;
        UUID category;
        String mode;
        long actor;
        UUID key;
        OffsetDateTime created;
        OffsetDateTime updated;
        byte[] version;
        public Request() {}
    }
    public static class Step {
        Long attempt;
        pbl6.ctsv.shared.ca.CaProviderDtos.Certificate checkedCertificate;
        Long id;
        long request;
        int order;
        String role;
        String email;
        String phase;
        Long actor;
        Long roleId;
        String issuer;
        UUID account;
        Long tokenVersion;
        UUID key;
        byte[] intent;
        UUID operation;
        String geometry;
        Long input;
        String inputHash;
        UUID certificate;
        UUID caUser;
        String serial;
        String name;
        UUID document;
        UUID receiptId;
        String receipt;
        Long output;
        String outputHash;
        OffsetDateTime signedAt;
        String error;
        UUID lease;
        OffsetDateTime leaseUntil;
        OffsetDateTime created;
        OffsetDateTime updated;
        public Step() {}
    }
}
