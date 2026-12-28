package pbl6.ctsv.shared.files;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Optional;

/** Private D5 volume. Only the deploy configuration instantiates this adapter. */
public final class DemoFileStorage implements PrivateFileStorage {
    private final Path root;

    public DemoFileStorage(Path root) {
        this.root = root;
    }

    @Override
    public String cloud() {
        return "ctsv-d5-local";
    }

    private Asset asset(String key) {
        var digest = PdfSpool.digest().digest(key.getBytes(StandardCharsets.UTF_8));
        return new Asset(HexFormat.of().formatHex(digest), 1);
    }

    @Override
    public Asset upload(String key, Path file, long size) {
        var asset = asset(key);
        try {
            Path stage = Files.createTempFile(root, "upload-", ".tmp");
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                if (PdfSpool.copy(input, stage, size, FileProblem.integrity()) != size) {
                    throw FileProblem.integrity();
                }
                // Publish only a complete object, without replacing a concurrent winner.
                Files.createLink(root.resolve(asset.id()), stage);
                return asset;
            } finally {
                Files.deleteIfExists(stage);
            }
        } catch (IOException e) {
            throw FileProblem.unavailable();
        }
    }

    @Override
    public Optional<Asset> find(String key) {
        var asset = asset(key);
        return Files.isRegularFile(root.resolve(asset.id()), LinkOption.NOFOLLOW_LINKS)
                ? Optional.of(asset) : Optional.empty();
    }

    @Override
    public void download(String id, Path destination, long limit) {
        if (id == null || !id.matches("[a-f0-9]{64}")) throw FileProblem.integrity();
        try (var input = Files.newInputStream(root.resolve(id), LinkOption.NOFOLLOW_LINKS)) {
            PdfSpool.copy(input, destination, limit, FileProblem.integrity());
        } catch (IOException e) {
            throw FileProblem.unavailable();
        }
    }
}
