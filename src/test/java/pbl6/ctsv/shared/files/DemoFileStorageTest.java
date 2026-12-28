package pbl6.ctsv.shared.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoFileStorageTest {
    @Test
    void storesImmutableObjectsAndRecoversAcrossRestart(@TempDir Path dir) throws IOException {
        var volume = Files.createDirectory(dir.resolve("volume"));
        var storage = new DemoFileStorage(volume);
        var pdf = Files.writeString(dir.resolve("spool"), "%PDF-test");
        var asset = storage.upload("a.pdf", pdf, 9);
        Files.writeString(pdf, "different");
        assertThatThrownBy(() -> storage.upload("a.pdf", pdf, 9)).isInstanceOf(FileProblem.class);

        var reopened = new DemoFileStorage(volume);
        assertThat(reopened.find("a.pdf")).contains(asset);
        reopened.download(asset.id(), pdf, 9);
        assertThat(Files.readString(pdf)).isEqualTo("%PDF-test");
    }

    @Test
    void enforcesLimitsAndRejectsNonAssetPaths(@TempDir Path dir) throws IOException {
        var volume = Files.createDirectory(dir.resolve("volume"));
        var storage = new DemoFileStorage(volume);
        var pdf = Files.writeString(dir.resolve("spool"), "%PDF-test");
        assertThatThrownBy(() -> storage.upload("a.pdf", pdf, 8)).isInstanceOf(FileProblem.class);
        assertThat(storage.find("a.pdf")).isEmpty();
        var asset = storage.upload("a.pdf", pdf, 9);
        assertThatThrownBy(() -> storage.download(asset.id(), pdf, 8)).isInstanceOf(FileProblem.class);
        assertThatThrownBy(() -> storage.download("../spool", pdf, 9)).isInstanceOf(FileProblem.class);
    }
}
