package com.enotrust.database.h2;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.spi.entity.StateResolver;
import org.eclipse.edc.sql.lease.StatefulEntityMapping;
import org.eclipse.edc.sql.lease.StatefulEntityStatements;
import org.eclipse.edc.sql.translation.EntityStateFieldTranslator;

/**
 * H2 版 {@link StatefulEntityMapping}，使用 {@link H2JsonFieldTranslator} 替代
 * {@link org.eclipse.edc.sql.translation.JsonFieldTranslator} 处理 JSON 字段。
 */
public class H2StatefulEntityMapping extends StatefulEntityMapping {

    protected H2StatefulEntityMapping(StatefulEntityStatements statements, StateResolver stateResolver) {
        super(statements, stateResolver);
        // 覆盖 traceContext 字段使用 H2JsonFieldTranslator
        add("traceContext", new H2JsonFieldTranslator(statements.getTraceContextColumn()));
    }
}
