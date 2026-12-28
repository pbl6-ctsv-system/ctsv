package pbl6.ctsv.shcn.xemlich;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import pbl6.ctsv.shcn.xemlich.controller.XemLichController;
import pbl6.ctsv.shcn.xemlich.service.XemLichService;
import pbl6.ctsv.shcn.xemlich.validation.XemLichRequests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ShcnDevDefaultsTest {
    @TempDir Path home;

    private ApplicationContextRunner context(String profile) {
        return new ApplicationContextRunner()
                .withPropertyValues("spring.profiles.active=" + profile,
                        "CTSV_DEV_HOME=" + home.toString().replace('\\', '/'))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withBean(AuthAccess.class, () -> mock(AuthAccess.class))
                .withBean(XemLichService.class, () -> mock(XemLichService.class))
                .withBean(XemLichRequests.class, () -> mock(XemLichRequests.class))
                .withUserConfiguration(XemLichController.class);
    }

    @Test void devRegistersMenuWithoutLocalSeed() {
        context("dev").run(ctx -> {
            assertThat(ctx).hasSingleBean(XemLichController.class);
            var env = ctx.getEnvironment();
            var settings = Binder.get(env).bind("ctsv.shcn.phan-cong-khoa", PhanCongKhoaSettings.class).get();
            assertThat(settings.sourceCode()).isEqualTo("DEV-SIS-SYNC");
            assertThat(settings.staffMappingVerified()).isTrue();
            assertThat(settings.staffCodeColumn()).isEqualTo(PhanCongKhoaSettings.StaffCodeColumn.MA_CB);
            assertThat(env.getProperty("ctsv.shcn.signing.enabled", Boolean.class, false)).isFalse();
            assertThat(env.getRequiredProperty("ctsv.shcn.phan-cong-khoa.source-code")).isEqualTo(settings.sourceCode());
        });
    }

    @Test void localSettingsCanDisableModule() throws Exception {
        Files.writeString(home.resolve("shcn.settings.json"), """
                {"ctsv.shcn.persistence.enabled": false}
                """);
        context("dev").run(ctx -> {
            assertThat(ctx).hasNotFailed().doesNotHaveBean(XemLichController.class);
            assertThat(ctx.getEnvironment().getProperty("ctsv.shcn.persistence.enabled")).isEqualTo("false");
        });
    }

    @Test void nonDevStillRequiresExplicitEnablement() {
        context("default").run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(XemLichController.class));
    }
}
