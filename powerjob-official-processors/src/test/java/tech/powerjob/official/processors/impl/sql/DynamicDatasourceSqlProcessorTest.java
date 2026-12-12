package tech.powerjob.official.processors.impl.sql;

import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tech.powerjob.official.processors.TestUtils;
import tech.powerjob.official.processors.util.SecurityUtils;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author tjq
 * @since 2021/3/14
 */
class DynamicDatasourceSqlProcessorTest {

    /**
     * 安全开关是 JVM 级 System Property，测试间必须清理，否则会污染 testSecurity
     */
    @AfterEach
    void clearSecurityProperty() {
        System.clearProperty(SecurityUtils.ENABLE_DYNAMIC_SQL_PROCESSOR);
    }

    @Test
    void testSecurity() throws Exception {
        ProcessResult ps = new DynamicDatasourceSqlProcessor().process(genDynamicSqlCtx());
        assertFalse(ps.isSuccess());
    }

    @Test
    void testProcess() throws Exception {
        System.setProperty(SecurityUtils.ENABLE_DYNAMIC_SQL_PROCESSOR, Boolean.TRUE.toString());
        ProcessResult ps = new DynamicDatasourceSqlProcessor().process(genDynamicSqlCtx());
        assertTrue(ps.isSuccess());
    }

    private static TaskContext genDynamicSqlCtx() {
        JSONObject params = new JSONObject();

        // connection info
        // 使用 H2 内存库，避免单元测试强依赖本地 MySQL 实例
        params.put("jdbcUrl", "jdbc:h2:mem:dynamic_sql_processor_test;DB_CLOSE_DELAY=-1");
        params.put("user", "sa");
        params.put("password", "");

        params.put("sql", "create table if not exists job_info (id bigint primary key, job_name varchar(255))");
        params.put("showResult", true);

        String jobParams = params.toJSONString();

        System.out.println(jobParams);

        return TestUtils.genTaskContext(jobParams);
    }
}