package pbl6.ctsv.drl.fixture;

import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import pbl6.ctsv.drl.config.DrlConfiguration;

@TestConfiguration(proxyBeanMethods = false)
@ImportAutoConfiguration({HibernateJpaAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
        JpaRepositoriesAutoConfiguration.class, TransactionAutoConfiguration.class})
@Import(DrlConfiguration.class)
public class DrlJpaSqlConfiguration {}
