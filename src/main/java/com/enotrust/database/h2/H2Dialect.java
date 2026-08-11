package com.enotrust.database.h2;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * H2 数据库相关的常量和工具方法。
 */
public final class H2Dialect {

    private H2Dialect() {
    }

    /**
     * H2 的 JSON 字段访问表达式。H2 2.3.232 不支持 {@code JSON_VALUE()}，
     * 用 JSON 简化访问器 {@code (column)."a"."b"} 替代 {@code JSON_VALUE(column, '$.a.b')}。
     */
    public static String getJsonValueExpression(String columnName, String jsonPath) {
        var fields = jsonPath.replaceFirst("^\\$\\.?", "").split("\\.");
        var ref = Arrays.stream(fields)
                .map(f -> "\"%s\"".formatted(f))
                .collect(Collectors.joining("."));
        return "(%s).%s".formatted(columnName, ref);
    }
}
