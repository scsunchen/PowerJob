package tech.powerjob.server.persistence.config.dialect;

import org.hibernate.dialect.PostgreSQLDialect;

import java.sql.Types;

/**
 * <a href="https://github.com/PowerJob/PowerJob/issues/750">PG数据库方言</a>
 * 使用方自行通过配置文件激活：spring.datasource.remote.hibernate.properties.hibernate.dialect=tech.powerjob.server.persistence.config.dialect.AdpPostgreSQLDialect
 *
 * <p>Spring Boot 3 / Hibernate 6 迁移说明：{@code registerColumnType} 与 {@code remapSqlTypeDescriptor}
 * 在 Hibernate 6 中已移除，改为覆写 {@link #columnType(int)}。
 *
 * @author litong0531
 * @since 2024/8/11
 */
public class AdpPostgreSQLDialect extends PostgreSQLDialect {

    @Override
    public String columnType(int sqlTypeCode) {
        switch (sqlTypeCode) {
            case Types.BLOB:
                return "bytea";
            case Types.CLOB:
                return "text";
            default:
                return super.columnType(sqlTypeCode);
        }
    }
}
