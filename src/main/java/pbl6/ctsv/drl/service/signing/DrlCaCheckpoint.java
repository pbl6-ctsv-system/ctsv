package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Request;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Uploaded;

/** Private local directory. A checksum detects incomplete/corrupt writes, not an untrusted source. */
final class DrlCaCheckpoint {
    private static final int MAX_BYTES = 32_768;
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final Path root;
    record Entry(String requestHash, Uploaded upload, DetailedReceipt signature, Instant at) {}
    record Saved(String reference, Entry entry) {}

    DrlCaCheckpoint(Path directory) {
        if (!directory.isAbsolute() || directory.normalize().getParent() == null
                || directory.normalize().equals(Path.of("").toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Use an absolute, dedicated DRL checkpoint directory");
        }
        root = directory.normalize();
    }

    private Path path(Request request) {
        return root.resolve(request.correlation() + ".json");
    }

    void requireUnused(Request request) {
        try {
            if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                var ownerOnly = java.nio.file.attribute.PosixFilePermissions.fromString("rwx------");
                Files.createDirectories(root, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(ownerOnly));
                if (!Files.getPosixFilePermissions(root).equals(ownerOnly)) throw new IOException();
            } else {
                Files.createDirectories(root);
            }
            if (!root.toRealPath().equals(root) || !Files.isReadable(root) || !Files.isWritable(root)) {
                throw new IOException();
            }
            if (!Files.notExists(path(request), LinkOption.NOFOLLOW_LINKS))
                throw new CaFailure("CA_CHECKPOINT_CONFLICT", 0, true);
        } catch (IOException failure) {
            throw new CaFailure("CA_CHECKPOINT_UNAVAILABLE");
        }
    }

    private static String hash(Object value) throws IOException {
        return CaPdfPreflight.sha256(JSON.writeValueAsBytes(value));
    }

    void save(Request request, Uploaded upload, DetailedReceipt signature, Instant at) {
        try {
            var entry = new Entry(hash(request), upload, signature, at);
            byte[] bytes = JSON.writeValueAsBytes(new Saved(hash(entry), entry));
            if (bytes.length > MAX_BYTES || Files.isSymbolicLink(root)) throw new IOException();
            try (var channel = FileChannel.open(path(request), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                var buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
        } catch (IOException failure) {
            throw new CaFailure("CA_CHECKPOINT_UNAVAILABLE", 201, true);
        }
    }

    Saved read(Request request) {
        Path file = path(request);
        if (Files.isSymbolicLink(root) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) return null;
            var saved = JSON.readValue(bytes, Saved.class);
            if (saved == null || saved.entry() == null || saved.entry().at() == null
                    || !hash(request).equals(saved.entry().requestHash())
                    || !hash(saved.entry()).equals(saved.reference())) return null;
            return saved;
        } catch (IOException invalid) {
            return null;
        }
    }

    void committed(Request request) {
        if (read(request) == null) return;
        try {
            Files.deleteIfExists(path(request));
        } catch (IOException ignored) {
            // The SQL outcome is already durable. A retained checkpoint cannot authorize a new operation.
        }
    }
}
