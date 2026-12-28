package pbl6.ctsv.deploy;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("deploy")
final class DeployReadiness {
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");
    private static final String CHECK_SCHEMA = """
            SELECT 1 WHERE DB_NAME() = N'ctsv_demo' AND ORIGINAL_LOGIN() = N'ctsv_runtime'
            AND (SELECT TOP (1) [version] FROM dbo.flyway_schema_history ORDER BY installed_rank DESC) = N'143'
            AND NOT EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE success = 0)
            """;

    private final DataSource database;
    private final ApplicationAvailability availability;

    DeployReadiness(DataSource database, ApplicationAvailability availability) {
        this.database = database;
        this.availability = availability;
    }

    @GetMapping("/internal/ready")
    ResponseEntity<Void> ready(HttpServletRequest request) {
        if (!LOOPBACK.contains(request.getRemoteAddr())) {
            return ResponseEntity.notFound().build();
        }
        if (availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC && schemaReady()) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.status(503).build();
    }

    private boolean schemaReady() {
        try (var connection = database.getConnection(); var statement = connection.createStatement()) {
            statement.setQueryTimeout(2);
            try (var rows = statement.executeQuery(CHECK_SCHEMA)) {
                return rows.next();
            }
        } catch (SQLException unavailable) {
            return false;
        }
    }
}
