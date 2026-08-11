package com.enotrust.database.h2.translation;

import org.eclipse.edc.spi.query.Criterion;
import org.eclipse.edc.sql.translation.FieldTranslator;
import org.eclipse.edc.sql.translation.JsonFieldTranslator;
import org.eclipse.edc.sql.translation.SqlOperator;
import org.eclipse.edc.sql.translation.WhereClause;
import org.eclipse.edc.util.reflection.PathItem;

import java.util.List;
import java.util.stream.Collectors;

import static org.eclipse.edc.sql.translation.FieldTranslator.toValuePlaceholder;

/**
 * H2 版 JSON 字段翻译器。
 * <p>
 * PostgreSQL 版 {@link JsonFieldTranslator} 使用 {@code ->>} 操作符访问 JSON 字段，
 * H2 不支持该语法（H2 2.3.232 也没有 {@code JSON_VALUE()} 函数），
 * 改用 H2 2.2.220+ 的 JSON 简化访问器：单层 {@code (column)."key"}，嵌套 {@code (column)."a"."b"}。
 * </p>
 */
public class H2JsonFieldTranslator implements FieldTranslator {

    protected final String columnName;

    public H2JsonFieldTranslator(String columnName) {
        this.columnName = columnName;
    }

    @Override
    public String getLeftOperand(List<PathItem> path, Class<?> type) {
        // H2 简化访问器：每段字段用双引号包裹，点号连接
        var fieldRef = path.stream()
                .map(Object::toString)
                .map(s -> "\"%s\"".formatted(s))
                .collect(Collectors.joining("."));
        return "(%s).%s".formatted(columnName, fieldRef);
    }

    @Override
    public WhereClause toWhereClause(List<PathItem> path, Criterion criterion, SqlOperator operator) {
        var leftOperand = getLeftOperand(path, criterion.getOperandRight() != null ? criterion.getOperandRight().getClass() : String.class);

        // 处理 CONTAINS 操作符：H2 无原生 JSON 包含操作，降级为 LIKE '%value%'
        if ("contains".equalsIgnoreCase(criterion.getOperator())) {
            return new WhereClause(
                    "%s %s ('%%' || %s || '%%')".formatted(leftOperand, operator.representation(), toValuePlaceholder(criterion)),
                    toParameters(criterion)
            );
        }

        return new WhereClause(
                "%s %s %s".formatted(leftOperand, operator.representation(), toValuePlaceholder(criterion)),
                toParameters(criterion)
        );
    }

    @Override
    public List<Object> toParameters(Criterion criterion) {
        var right = criterion.getOperandRight();
        if (right != null) {
            return List.of(right);
        }
        return List.of();
    }
}
