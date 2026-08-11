package com.enotrust.database.h2;

import org.eclipse.edc.sql.lease.spi.LeaseStatements;

import static java.lang.String.format;

/**
 * H2 版的租约方言实现。
 * <p>
 * 默认的 {@link LeaseStatements#getUpsertLeaseTemplate()} 生成 PostgreSQL 的
 * {@code INSERT ... ON CONFLICT ... DO UPDATE ... WHERE} 语法，H2 不支持（即使 MODE=PostgreSQL 也报语法错误）。
 * 这里改用 H2 原生的 MERGE USING 语句，保留 6 个占位符和"仅当旧租约过期时才覆盖"的语义，
 * 参数顺序与 {@code SqlLeaseContext.acquireLease} 的传参一致：
 * (resourceId, leasedBy, resourceKind, leasedAt, duration, now)。
 * </p>
 */
public class H2LeaseStatements implements LeaseStatements {

    @Override
    public String getUpsertLeaseTemplate() {
        var table = getLeaseTableName();
        var resourceId = getResourceIdColumn();
        var leasedBy = getLeasedByColumn();
        var resourceKind = getResourceKindColumn();
        var leasedAt = getLeasedAtColumn();
        var leaseDuration = getLeaseDurationColumn();

        return format("""
                MERGE INTO %s AS l
                USING (VALUES (?, ?, ?, ?, ?, ?)) AS s(%s, %s, %s, %s, %s, now_ts)
                ON l.%s = s.%s AND l.%s = s.%s
                WHEN NOT MATCHED THEN
                    INSERT (%s, %s, %s, %s, %s)
                    VALUES (s.%s, s.%s, s.%s, s.%s, s.%s)
                WHEN MATCHED AND s.now_ts > l.%s + l.%s THEN
                    UPDATE SET %s = s.%s, %s = s.%s, %s = s.%s
                """,
                table,
                resourceId, leasedBy, resourceKind, leasedAt, leaseDuration,
                resourceId, resourceId, resourceKind, resourceKind,
                resourceId, leasedBy, resourceKind, leasedAt, leaseDuration,
                resourceId, leasedBy, resourceKind, leasedAt, leaseDuration,
                leasedAt, leaseDuration,
                leasedBy, leasedBy, leasedAt, leasedAt, leaseDuration, leaseDuration);
    }
}
