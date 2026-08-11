package com.enotrust.database.h2.dpi;

import com.enotrust.database.h2.H2StatefulEntityMapping;
import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.dataplane.selector.store.sql.schema.DataPlaneInstanceStatements;

/**
 * H2 版数据平面实例字段映射。
 */
public class H2DataPlaneInstanceMapping extends H2StatefulEntityMapping {

    public H2DataPlaneInstanceMapping(DataPlaneInstanceStatements statements) {
        super(statements, state -> Integer.parseInt(String.valueOf(state)));
        var data = new H2JsonFieldTranslator(statements.getDataColumn());
        add("state", data);
        add("stateCount", data);
        add("stateTimestamp", data);
        add("createdAt", data);
        add("participantContextId", data);
        add("traceContext", new H2JsonFieldTranslator(statements.getTraceContextColumn()));
        add("errorDetail", data);
    }
}
