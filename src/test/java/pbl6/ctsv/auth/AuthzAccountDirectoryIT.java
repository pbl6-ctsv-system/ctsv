package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.foundation.authz.AuthzTestDatabase;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthzAccountDirectoryIT {
    private static final String PATH = "/api/xac-thuc/tai-khoan";
    private static final String ADMIN = "Bearer directory-operator";
    private Connection connection;
    private JdbcTemplate jdbc;
    private MockMvc mvc;
    private UUID ordinary;

    @BeforeEach
    void prepareDirectory() throws Exception {
        connection = AuthzTestDatabase.migrateFresh().getConnection();
        connection.setAutoCommit(false);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        // The fixture owns this transaction. Only token decoding and commit boundaries are simulated.
        var tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        var auth = AuthzAuthTestBridge.create(jdbc, tx, () -> null);
        var tokens = mock(AuthService.class);
        var operator = insert("directory-operator", true);
        jdbc.update("""
                INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID)
                SELECT ?, ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'
                """, operator.toString());
        when(tokens.verifyAccessToken("directory-operator")).thenReturn(auth.principal(operator, 0));
        ordinary = insert("directory-user", true);
        when(tokens.verifyAccessToken("ordinary")).thenReturn(auth.principal(ordinary, 0));
        when(tokens.verifyAccessToken("stale")).thenReturn(auth.principal(operator, 1));
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(
                new ObjectMapper(), tokens, auth.authAdmin(), mock(AuthSettings.class)))
                .setControllerAdvice(new AuthErrors()).build();
    }

    @AfterEach
    void rollbackFixture() throws Exception {
        if (connection != null) {
            try (var owned = connection) {
                owned.rollback();
            }
        }
    }

    @Test
    void combinesLiteralSearchWithStatusBeforeCountingAndPaging() throws Exception {
        insert("directory_it-01", false);
        insert("directory_it-02", true);
        insert("directory_it-03", false);
        insert("directoryXit-04", false);
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("q", "  directory_it-  ")
                        .param("active", "false").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].username").value("directory_it-03"))
                .andExpect(jsonPath("$.items[0].active").value(false))
                .andExpect(jsonPath("$.items[0].length()").value(4))
                .andExpect(jsonPath("$.items[0].assignedRoles").isEmpty());
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("q", "directory_it-").param("active", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].username").value("directory_it-02"))
                .andExpect(jsonPath("$.items[0].active").value(true));
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("q", "directory_it-"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20));
    }

    @Test
    void matchesActualAssignmentsIncludingLockedAccountsAndInactiveRolesWithoutDuplicatingAccounts() throws Exception {
        String inactive = insertRole("DIRECTORY_INACTIVE", false);
        String other = insertRole("DIRECTORY_ANOTHER", true);
        var locked = insert("directory-scope-03", false);
        assign(insert("directory-scope-01", false), inactive);
        assign(insert("directory-scope-02", true), inactive);
        assign(insert("directory-scope-04", false), other);
        assign(locked, inactive);
        assign(locked, other);
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("q", "directory-scope")
                        .param("roleId", inactive).param("active", "false").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].username").value("directory-scope-03"))
                .andExpect(jsonPath("$.items[0].assignedRoles.length()").value(2))
                .andExpect(jsonPath("$.items[0].assignedRoles[0].id").value(inactive))
                .andExpect(jsonPath("$.items[0].assignedRoles[0].active").value(false))
                .andExpect(jsonPath("$.items[0].assignedRoles[1].id").value(other))
                .andExpect(jsonPath("$.roleOptions[?(@.code == 'DIRECTORY_INACTIVE')]").isNotEmpty());
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("roleId", inactive))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("roleId", "9223372036854775807"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.roleOptions").isNotEmpty());
    }

    @Test
    void accountsManagerWithoutRbacCannotReadOrInferAssignments() throws Exception {
        String manager = insertRole("DIRECTORY_MANAGE_ONLY", true);
        jdbc.update("""
                INSERT dbo.VaiTro_ChucNang(VaiTroID, ChucNangID)
                SELECT ?, ID FROM dbo.ChucNang WHERE MaChucNang=N'auth.accounts.manage'
                """, manager);
        assign(ordinary, manager);
        mvc.perform(get(PATH).header("Authorization", "Bearer ordinary").param("q", "directory-user"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].length()").value(3))
                .andExpect(jsonPath("$.items[0].assignedRoles").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.roleOptions").doesNotHaveJsonPath());
        mvc.perform(get(PATH).header("Authorization", "Bearer ordinary").param("roleId", manager))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.totalElements").doesNotExist());
    }

    @Test
    void rejectsInvalidAndDuplicateRoleIds() throws Exception {
        for (String invalid : List.of("", "0", "01", "+1", "-2", " 3", "1.0", "9223372036854775808")) {
            mvc.perform(get(PATH).header("Authorization", ADMIN).param("roleId", invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("roleId", "1", "1"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void rejectsAmbiguousStatusAndChecksLiveCapabilityAndTokenVersion() throws Exception {
        for (String invalid : List.of("", " true", "FALSE", "1", "yes")) {
            mvc.perform(get(PATH).header("Authorization", ADMIN).param("active", invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(get(PATH).header("Authorization", ADMIN).param("active", "true", "false"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get(PATH).header("Authorization", "Bearer ordinary").param("active", "false"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.items").doesNotExist());
        mvc.perform(get(PATH).header("Authorization", "Bearer stale").param("active", "true"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));
    }

    private String insertRole(String code, boolean active) {
        jdbc.update("INSERT dbo.VaiTro(MaVaiTro, TenVaiTro, TrangThai) VALUES (?, ?, ?)", code, code, active);
        return jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=?", String.class, code);
    }

    private void assign(UUID account, String role) {
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID, VaiTroID) VALUES (?, ?)", account.toString(), role);
    }

    private UUID insert(String username, boolean active) {
        var id = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.TaiKhoan(ID, TenDangNhap, TenDangNhapChuanHoa, MatKhauHash, TrangThai, PhienBanToken)
                VALUES (?, ?, LOWER(?), N'$argon2id$v=19$m=19456,t=2,p=1$test$test', ?, 0)
                """, id.toString(), username, username, active);
        return id;
    }
}
