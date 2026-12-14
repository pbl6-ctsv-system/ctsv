package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import pbl6.ctsv.foundation.sync.FoundationResourceCatalog.Field;
import pbl6.ctsv.foundation.sync.FoundationResourceCatalog.Resource;

import static org.assertj.core.api.Assertions.assertThat;

/** Only the unquoted, synthetic SIS extracts. Never seed CTSV business tables. */
final class SisCsvFixture {
    private static final Path SAMPLE = Path.of("..", "docs", "database", "DuLieuMau_DRL", "DaoTao");
    private static final ObjectMapper JSON = new ObjectMapper();

    private SisCsvFixture() {}

    static void clear() throws Exception {
        replace(Set.of());
    }

    static void replace(Set<String> resources) throws Exception {
        var ordered = SyncResourceRegistry.sortByDagOrder(resources);
        for (String name : ordered) {
            assertThat(Files.isRegularFile(csv(FoundationResourceCatalog.resource(name)))).as(name).isTrue();
        }
        try (var connection = ProviderTestDatabase.open()) {
            connection.setAutoCommit(false);
            try {
                // Clear dependent rows from previous HTTP tests, including the four external children.
                try (var statement = connection.createStatement()) {
                    for (String table : List.of("DiemKyHoc", "KhungCT", "HocPhan", "GhepLopSinhHoat",
                            "PhanLopRenLuyen", "PhanCongLop", "HocVu", "CVHT_GV", "HoSoSV", "HoSoCanBo",
                            "Lop", "Nganh", "NganhQG", "KhoaHoc", "KeHoach", "DiaPhuong", "QuocTich",
                            "DanToc", "DonVi")) {
                        statement.executeUpdate("DELETE FROM dbo.[" + table + "]");
                    }
                }
                for (String name : ordered) {
                    insert(connection, FoundationResourceCatalog.resource(name));
                }
                connection.commit();
            } catch (Exception | AssertionError failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static Path csv(Resource resource) {
        return SAMPLE.resolve(resource.table() + ".csv");
    }

    private static void insert(Connection connection, Resource resource) throws Exception {
        var fields = resource.fields();
        String table = "dbo.[" + resource.table() + "]";
        String columns = fields.stream().map(field -> "[" + field.sql() + "]").collect(Collectors.joining(","));
        String types = fields.stream().map(field -> "[" + field.sql() + "] " + field.sqlType())
                .collect(Collectors.joining(","));
        String sql = "INSERT " + table + " (" + columns + ") SELECT " + columns + " FROM OPENJSON(?) WITH (" + types + ")";
        try (var reader = Files.newBufferedReader(csv(resource));
                var statement = connection.createStatement();
                var insert = connection.prepareStatement(sql)) {
            var header = Arrays.asList(reader.readLine().replace("\uFEFF", "").split(",", -1));
            assertThat(header).containsExactlyInAnyOrderElementsOf(fields.stream().map(Field::sql).toList());
            var batch = JSON.createArrayNode();
            statement.execute("SET IDENTITY_INSERT " + table + " ON");
            try {
                for (String line; (line = reader.readLine()) != null;) {
                    String[] values = line.split(",", -1);
                    if (line.contains("\"") || values.length != header.size()) {
                        throw new IllegalArgumentException("Unexpected CSV format in " + resource.table());
                    }
                    var row = batch.addObject();
                    for (int i = 0; i < values.length; i++) {
                        // Empty LopGhep denotes an ordinary class, other blank fields are missing.
                        if (!values[i].isEmpty() || "LopGhep".equals(header.get(i))) {
                            row.put(header.get(i), values[i]);
                        }
                    }
                    if (batch.size() == 500) {
                        insert.setNString(1, batch.toString());
                        insert.executeUpdate();
                        batch.removeAll();
                    }
                }
                if (!batch.isEmpty()) {
                    insert.setNString(1, batch.toString());
                    insert.executeUpdate();
                }
            } finally {
                statement.execute("SET IDENTITY_INSERT " + table + " OFF");
            }
        }
    }
}
