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
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** Deterministic provider used only by the explicitly enabled STUB profile. */
public final class StubDrlSigningPort implements DrlSigningPort {
    public enum Scenario { NORMAL, UPLOAD_LOST, SIGN_LOST, UPLOAD_NOT_EXECUTED, SIGN_NOT_EXECUTED }

    private final Scenario scenario;
    private final Path directory;

    public StubDrlSigningPort() {
        this(Path.of("target", "drl-stub-evidence"));
    }

    public StubDrlSigningPort(Path directory) {
        this(Scenario.NORMAL, directory);
    }

    public StubDrlSigningPort(Scenario scenario, Path directory) {
        this.scenario = Objects.requireNonNull(scenario);
        this.directory = directory.toAbsolutePath().normalize();
    }

    @Override
    public UUID correlation(String phase) {
        return UUID.randomUUID();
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
        var result = sign(input, request.inputSha256(), request.slot(), actor, request.email(), request.certificate());
        var signed = new SignedPdf(request.documentId(), externalId(request), result.certificate(), result.bytes(),
                result.inputSha256(), result.outputSha256(), result.signatureCheck(), result.trustStatus());
        publish(request, false, scenario == Scenario.SIGN_LOST);
        return signed;
    }

    @Override
    public Evidence evidence(Request request, String ref) {
        if (!reference(request.correlation()).equals(ref)) return null;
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
        if (fields[1].equals("NEVER")) return new Evidence(null, null, "STUB-CA", at);
        if (!fields[1].equals("DONE")) return null;
        if ("UPLOAD".equals(request.phase())) return new Evidence(externalId(request), null, null, at);
        requireRequest(request, "SIGN");
        var receipt = new SignedPdf(request.documentId(), externalId(request), request.certificate(), new byte[0],
                request.inputSha256(), request.inputSha256(), "SIMULATED", "NOT_VERIFIED");
        return new Evidence(null, receipt, null, at);
    }

    @Override
    public OffsetDateTime signedAt(Request request) {
        var proof = evidence(request, reference(request.correlation()));
        if (proof == null || proof.receipt() == null) throw new IllegalStateException("Missing STUB evidence");
        return proof.at();
    }

    @Override
    public void verify(Request request, SignedPdf receipt) {
        requireRequest(request, "SIGN");
        if (receipt == null || !request.documentId().equals(receipt.documentId())
                || !externalId(request).equals(receipt.signatureId())
                || !request.certificate().equals(receipt.certificate())
                || !request.inputSha256().equals(receipt.inputSha256())
                || !request.inputSha256().equals(receipt.outputSha256())
                || !"SIMULATED".equals(receipt.signatureCheck()) || !"NOT_VERIFIED".equals(receipt.trustStatus())) {
            throw new IllegalArgumentException("STUB receipt mismatch");
        }
    }

    @Override
    public byte[] download(Request request, SignedPdf receipt, byte[] input) {
        verify(request, receipt);
        var proof = evidence(request, reference(request.correlation()));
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
        Slot s = r.slot();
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
                "DRL-STUB-" + actor, actor + " (STUB)", email);
    }

    @Override
    public SignedPdf sign(byte[] input, String inputSha256, Slot slot, UserIdentity actor, String email,
                          Certificate certificate) {
        if (input == null || input.length == 0 || slot == null || certificate == null
                || actor == null || email == null || email.isBlank()
                || !email.equals(certificate.email())
                || !Objects.equals(certificate.owner(), ownerId(actor))) {
            throw new IllegalArgumentException("DRL stub signing input is incomplete");
        }
        CaPdfPreflight.inspect(input, new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
        String actualInputSha256 = CaPdfPreflight.sha256(input);
        if (inputSha256 == null || !actualInputSha256.equalsIgnoreCase(inputSha256)) {
            throw new IllegalArgumentException("DRL stub input hash does not match PDF bytes");
        }

        // STUB never changes the PDF bytes. It records simulated evidence only.
        return new SignedPdf(UUID.randomUUID(), UUID.randomUUID(), certificate, input,
                actualInputSha256, actualInputSha256, "SIMULATED", "NOT_VERIFIED");
    }

    private static UUID ownerId(UserIdentity actor) {
        return UUID.nameUUIDFromBytes(("drl-stub-owner:" + actor.userId()).getBytes(StandardCharsets.UTF_8));
    }
}
