package tech.powerjob.worker.autoconfigure;

import tech.powerjob.worker.PowerJobSpringWorker;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableAutoConfiguration
class PowerJobAutoConfigurationTest {

    @Test
    void testAutoConfiguration() {
        try (ConfigurableApplicationContext run = SpringApplication.run(PowerJobAutoConfigurationTest.class)) {
            // 自动装配暴露的是 PowerJobSpringWorker（组合而非继承 PowerJobWorker）
            PowerJobSpringWorker worker = run.getBean(PowerJobSpringWorker.class);
            Assertions.assertNotNull(worker);
        }
    }

}
