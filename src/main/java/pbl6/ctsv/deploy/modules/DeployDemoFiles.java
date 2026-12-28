package pbl6.ctsv.deploy.modules;

import java.nio.file.Path;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shared.files.DemoFileStorage;
import pbl6.ctsv.shared.files.PrivateFileStorage;

@Configuration(proxyBeanMethods = false)
@Profile("deploy")
@ConditionalOnProperty(name = "ctsv.deploy.demofiles", havingValue = "true")
class DeployDemoFiles {
    @Bean
    PrivateFileStorage demoStorage(JdbcTemplate jdbc) {
        Integer marker = jdbc.queryForObject("""
                SELECT CASE WHEN DB_NAME() = N'ctsv_demo' AND ORIGINAL_LOGIN() = N'ctsv_runtime'
                    AND CONVERT(sysname, SERVERPROPERTY('MachineName')) = N'sqlserver'
                    AND SERVERPROPERTY('InstanceName') IS NULL
                    AND EXISTS (SELECT 1 FROM sys.extended_properties WHERE class = 0
                                AND name = N'D2Synthetic' AND CONVERT(sysname, value) = DB_NAME())
                    AND EXISTS (SELECT 1 FROM dbo.he_thong_ngoai WHERE ma = N'SIMULATED'
                                AND ten = N'D4 synthetic SIS' AND dang_hoat_dong = 1)
                    THEN 1 ELSE 0 END
                """, Integer.class);
        if (!Integer.valueOf(1).equals(marker)) {
            throw new IllegalStateException("Demo files require the marked D2 synthetic snapshot");
        }
        return new DemoFileStorage(Path.of("/state/demo-files"));
    }
}
