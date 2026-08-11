package com.enotrust.database.h2;

import org.eclipse.edc.spi.query.CriterionOperatorRegistry;
import org.eclipse.edc.sql.translation.SqlOperator;
import org.eclipse.edc.sql.translation.SqlOperatorTranslator;

import java.util.Collection;

/**
 * H2 版 SQL 操作符翻译器。
 * <p>
 * 与 PostgreSQL 版的主要差异：
 * <ul>
 *   <li>{@code CONTAINS} → H2 不支持 {@code ??} 操作符，降级为 {@code LIKE}</li>
 *   <li>{@code ILIKE} → H2 原生支持，保持不变</li>
 * </ul>
 * </p>
 */
public class H2OperatorTranslator implements SqlOperatorTranslator {

    @Override
    public SqlOperator translate(String operator) {
        return switch (operator) {
            case CriterionOperatorRegistry.EQUAL -> new SqlOperator("=", Object.class);
            case CriterionOperatorRegistry.NOT_EQUAL -> new SqlOperator("!=", Object.class);
            case CriterionOperatorRegistry.LIKE -> new SqlOperator("like", String.class);
            case CriterionOperatorRegistry.ILIKE -> new SqlOperator("ilike", String.class);
            case CriterionOperatorRegistry.IN -> new SqlOperator("in", Collection.class);
            case CriterionOperatorRegistry.NOT_IN -> new SqlOperator("not in", Collection.class);
            case CriterionOperatorRegistry.CONTAINS -> new SqlOperator("like", String.class);
            case CriterionOperatorRegistry.LESS_THAN -> new SqlOperator("<", Object.class);
            case CriterionOperatorRegistry.LESS_THAN_EQUAL -> new SqlOperator("<=", Object.class);
            case CriterionOperatorRegistry.GREATER_THAN -> new SqlOperator(">", Object.class);
            case CriterionOperatorRegistry.GREATER_THAN_EQUAL -> new SqlOperator(">=", Object.class);
            default -> null;
        };
    }
}
