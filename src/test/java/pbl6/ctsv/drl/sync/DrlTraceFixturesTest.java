package pbl6.ctsv.drl.sync;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.sync.SyncResourceRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlTraceFixturesTest {
    @Test
    void generatesEveryRequiredResourceWithoutSchoolFiles(@TempDir Path temp) throws IOException {
        Path dir = DrlTraceFixtures.prepare(temp);
        assertThat(dir).isEqualTo(temp.resolve("trace"));
        assertThat(DrlReferenceData.REQUIRED_RESOURCES).hasSize(15);
        for (String name : DrlReferenceData.REQUIRED_RESOURCES) {
            var spec = SyncResourceRegistry.spec(name);
            var lines = Files.readAllLines(dir.resolve(spec.table() + ".csv"));
            var header = Arrays.asList(lines.getFirst().split(",", -1));
            assertThat(header).as(name).doesNotHaveDuplicates()
                    .isSubsetOf(spec.fields().stream().map(SyncResourceRegistry.Field::sql).toList())
                    .containsAll(spec.fields().stream().filter(f -> !f.nullable()).map(SyncResourceRegistry.Field::sql).toList());
            var ids = new HashSet<String>();
            for (String line : lines.subList(1, lines.size())) {
                String[] fields = line.split(",", -1);
                assertThat(fields).as(name).hasSize(header.size());
                assertThat(line).doesNotContain("\"");
                assertThat(ids.add(fields[0])).as("Unique source ID in %s", name).isTrue();
            }
            assertThat(ids).as(name).isNotEmpty();
        }
        assertThat(Files.readAllLines(dir.resolve("HoSoSV.csv"))).hasSize(7355);
        assertThat(Files.readAllLines(dir.resolve("HocVu.csv"))).hasSize(18622);
        assertThat(Files.readAllLines(dir.resolve("PhanLopRenLuyen.csv"))).hasSize(259);
    }

    @Test
    void preservesExistingDataWhenTheTraceDirectoryIsOccupied(@TempDir Path temp) throws IOException {
        Path occupied = Files.createDirectory(temp.resolve("trace"));
        var file = Files.writeString(occupied.resolve("HoSoSV.csv"), "sentinel");
        assertThatThrownBy(() -> DrlTraceFixtures.prepare(temp)).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(Files.readString(file)).isEqualTo("sentinel");
    }
}
