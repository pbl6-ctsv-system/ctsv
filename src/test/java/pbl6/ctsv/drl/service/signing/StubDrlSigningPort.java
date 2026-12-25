package pbl6.ctsv.drl.service.signing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;

/** Test-only double for SQL and interruption regressions. */
public final class StubDrlSigningPort implements DrlSigningPort {
    @Override public boolean enabled() { return true; }
    @Override public UUID category(String code) { return UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)); }
    @Override public void checkCurrent(UUID documentId, String inputSha256) { /* The simulated PDF never changes. */ }

    @Override
    public void verifyOutput(Request request, SignedPdf receipt, byte[] input, byte[] output) {
        verify(request, receipt);
        if (!java.util.Arrays.equals(input, output)) throw new IllegalArgumentException("STUB output hash mismatch");
    }

    public enum Scenario { NORMAL, UPLOAD_LOST, SIGN_LOST, UPLOAD_NOT_EXECUTED, SIGN_NOT_EXECUTED }

    private final Scenario scenario;
    private final Path directory;

    public StubDrlSigningPort(Path directory) {
        this(Scenario.NORMAL, directory);
    }

    public StubDrlSigningPort(Scenario scenario, Path directory) {
        this.scenario = Objects.requireNonNull(scenario);
        this.directory = directory.toAbsolutePath().normalize();
    }

    public static String reference(UUID correlation) {
        return "STUB_" + correlation;
    }

    @Override
    public UUID upload(Request request, byte[] input) {
        requireRequest(request, "UPLOAD");
        if (!request.inputSha256().equals(CaPdfPreflight.sha256(input))) {
            throw new IllegalArgumentException("STUB upload hash mismatch");
        }
        var slot = request.slot();
        CaPdfPreflight.inspect(input, new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
        publish(request, scenario == Scenario.UPLOAD_NOT_EXECUTED, scenario == Scenario.UPLOAD_LOST);
        return externalId(request);
    }

    @Override
    public SignedPdf sign(Request request, byte[] input, UserIdentity actor) {
        requireRequest(request, "SIGN");
        if (actor.userId() != request.actorId()) throw new IllegalArgumentException("Wrong signer");
        if (Files.exists(recordFile(request), LinkOption.NOFOLLOW_LINKS)) throw new IllegalStateException("Duplicate STUB call");
        if (scenario == Scenario.SIGN_NOT_EXECUTED) publish(request, true, false);
        var slot = request.slot();
        CaPdfPreflight.inspect(input, new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
        if (!CaPdfPreflight.sha256(input).equals(request.inputSha256())) {
            throw new IllegalArgumentException("STUB input hash does not match PDF bytes");
        }
        publish(request, false, scenario == Scenario.SIGN_LOST);
        var proof = evidence(request);
        if (proof == null || proof.receipt() == null) throw new IllegalStateException("Missing STUB evidence");
        return proof.receipt();
    }

    @Override
    public Evidence evidence(Request request) {
        var ref = reference(request.correlation());
        Path file = recordFile(request);
        byte[] data;
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            data = stream.readNBytes(257);
        } catch (NoSuchFileException missing) {
            return null;
        } catch (IOException unavailable) {
            throw new IllegalStateException("STUB evidence unavailable");
        }
        if (data.length > 256) return null;
        var fields = new String(data, StandardCharsets.US_ASCII).split(" ", -1);
        if (fields.length != 4 || !fields[0].equals(snapshot(request))
                || !fields[3].equals(hash(fields[0] + " " + fields[1] + " " + fields[2]))) return null;
        OffsetDateTime at;
        try {
            at = OffsetDateTime.parse(fields[2]);
        } catch (java.time.format.DateTimeParseException invalid) {
            return null;
        }
        if (fields[1].equals("NEVER")) return new Evidence(ref, null, null, "STUB-CA", at);
        if (!fields[1].equals("DONE")) return null;
        if ("UPLOAD".equals(request.phase())) return new Evidence(ref, externalId(request), null, null, at);
        requireRequest(request, "SIGN");
        return new Evidence(ref, null, signed(request, at), null, at);
    }

    private static SignedPdf signed(Request r, OffsetDateTime at) {
        var cert = r.certificate();
        var receipt = new Receipt(externalId(r), r.documentId(), cert.id(), cert.serial(), cert.email(), cert.name(),
                r.inputSha256(), r.inputSha256(), at.toInstant(), "valid");
        var s = r.slot();
        var box = new CaPdfPreflight.Box(s.page(), s.x(), s.y(), s.width(), s.height());
        return new SignedPdf(r.documentId(), externalId(r), cert, r.inputSha256(), r.inputSha256(),
                "SIMULATED", "NOT_VERIFIED", new DetailedReceipt(receipt, cert.owner(), box, "DRL-STUB"));
    }

    @Override
    public void verify(Request request, SignedPdf receipt) {
        requireRequest(request, "SIGN");
        if (receipt == null || !request.documentId().equals(receipt.documentId())
                || !externalId(request).equals(receipt.signatureId())
                || !request.certificate().equals(receipt.certificate())
                || !request.inputSha256().equals(receipt.inputSha256())
                || !request.inputSha256().equals(receipt.outputSha256())
                || !java.util.Set.of("SIMULATED", "VERIFIED", "PENDING").contains(receipt.signatureCheck())
                || !"NOT_VERIFIED".equals(receipt.trustStatus())) {
            throw new IllegalArgumentException("STUB receipt mismatch");
        }
    }

    @Override
    public byte[] download(Request request, SignedPdf receipt, byte[] input, Runnable beforeGet) {
        beforeGet.run();
        return download(request, receipt, input);
    }

    byte[] download(Request request, SignedPdf receipt, byte[] input) {
        verify(request, receipt);
        var proof = evidence(request);
        if (proof == null || proof.receipt() == null) throw new IllegalStateException("STUB output unavailable");
        if (!receipt.outputSha256().equals(CaPdfPreflight.sha256(input))) {
            throw new IllegalArgumentException("STUB output hash mismatch");
        }
        // The simulation never changes the PDF. No second copy is persisted by this provider.
        return input.clone();
    }

    private static void requireRequest(Request request, String phase) {
        if (!phase.equals(request.phase()) || ("SIGN".equals(phase) != (request.documentId() != null))
                || !stubCertificate(request.actorId(), request.email()).equals(request.certificate())) {
            throw new IllegalArgumentException("Invalid STUB snapshot");
        }
    }

    private static String hash(String value) {
        return CaPdfPreflight.sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String snapshot(Request r) {
        var s = r.slot();
        return hash("DRL-STUB-v1|" + r.correlation() + "|" + r.attemptId() + "|" + r.phase() + "|" + r.documentId()
                + "|" + r.actorId() + "|" + hash(r.email()) + "|" + r.certificate().id() + "|" + r.inputSha256()
                + "|" + s.id() + "|" + s.page() + "|" + s.x() + "|" + s.y() + "|" + s.width() + "|" + s.height()
                + "|" + r.startedAt().toInstant());
    }

    private static UUID externalId(Request request) {
        return UUID.nameUUIDFromBytes(snapshot(request).getBytes(StandardCharsets.US_ASCII));
    }

    private Path recordFile(Request request) {
        try {
            Files.createDirectories(directory);
            if (!directory.toRealPath().equals(directory)) throw new IllegalStateException("Unsafe STUB directory");
            return directory.resolve(request.correlation() + ".stub");
        } catch (IOException unavailable) {
            throw new IllegalStateException("STUB directory unavailable");
        }
    }

    /** Only the provider call can create this immutable record. No file for a pre-send crash. */
    private void publish(Request request, boolean never, boolean lost) {
        String body = snapshot(request) + (never ? " NEVER " : " DONE ") + OffsetDateTime.now(ZoneOffset.UTC);
        try {
            Files.writeString(recordFile(request), body + " " + hash(body), StandardCharsets.US_ASCII,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.DSYNC,
                    LinkOption.NOFOLLOW_LINKS);
        } catch (IOException failure) {
            throw new IllegalStateException("STUB outcome could not be recorded");
        }
        if (never || lost) throw new IllegalStateException("STUB response unavailable");
    }

    @Override
    public Certificate certificate(UserIdentity actor, String email) {
        if (actor == null || email == null || email.isBlank()) {
            throw new IllegalArgumentException("DRL signer identity is incomplete");
        }
        return stubCertificate(actor.userId(), email);
    }

    private static Certificate stubCertificate(long actor, String email) {
        return new Certificate(UUID.nameUUIDFromBytes(("drl-stub-cert:" + email).getBytes(StandardCharsets.UTF_8)),
                UUID.nameUUIDFromBytes(("drl-stub-owner:" + actor).getBytes(StandardCharsets.UTF_8)),
                "DRL-STUB-" + actor, actor + " (STUB)", email,
                java.time.Instant.parse("2020-01-01T00:00:00Z"), java.time.Instant.parse("2099-01-01T00:00:00Z"));
    }
}
