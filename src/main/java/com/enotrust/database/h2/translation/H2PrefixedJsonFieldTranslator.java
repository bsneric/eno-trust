package com.enotrust.database.h2.translation;

import org.eclipse.edc.util.reflection.PathItem;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * H2 版带前缀的 JSON 字段翻译器。
 * <p>
 * 对应 PostgreSQL 版 {@code PrefixedJsonFieldTranslator}，用于
 * {@code federated-catalog-cache-sql} 中对 JSON 对象嵌套属性的查询。
 * </p>
 */
public class H2PrefixedJsonFieldTranslator extends H2JsonFieldTranslator {

    private final String prefix;

    public H2PrefixedJsonFieldTranslator(String columnName, String prefix) {
        super(columnName);
        this.prefix = prefix;
    }

    @Override
    public String getLeftOperand(List<PathItem> path, Class<?> type) {
        var fullPath = Stream.concat(PathItem.parse(prefix).stream(), path.stream())
                .collect(Collectors.toList());
        return super.getLeftOperand(fullPath, type);
    }
}
