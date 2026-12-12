package tech.powerjob.server.persistence.config.dialect;

import org.hibernate.dialect.PostgreSQLDialect;

import java.sql.Types;

/**
 * PostgreSQL 数据库支持，需要在 application.properties 中添加以下配置项进行激活
 * spring.datasource.remote.hibernate.properties.hibernate.dialect=tech.powerjob.server.persistence.config.dialect.PowerJobPGDialect
 *
 * <p>Spring Boot 3 / Hibernate 6 迁移说明：
 * Hibernate 6 移除了 {@code SqlTypeDescriptor} 体系，原 {@code getSqlTypeDescriptorOverride(CLOB -> LONGVARCHAR)}
 * 的写法已不可用。Hibernate 6 的 PostgreSQLDialect 默认将 {@code @Lob String} 映射为 text，
 * 因此这里仅保留方言入口，列类型映射通过 {@link #columnType(int)} 兜底。
 *
 * @author Kung Yao
 * @author Echo009
 */
public class PowerJobPGDialect extends PostgreSQLDialect {

    @Override
    public String columnType(int sqlTypeCode) {
        if (sqlTypeCode == Types.CLOB) {
            return "text";
        }
        return super.columnType(sqlTypeCode);
    }
}
