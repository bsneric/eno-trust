package com.enotrust.database.h2.policy;

import com.enotrust.database.h2.H2StatefulEntityMapping;
import org.eclipse.edc.connector.policy.monitor.store.sql.schema.PolicyMonitorStatements;

/**
 * H2 版策略监控字段映射。
 */
public class H2PolicyMonitorMapping extends H2StatefulEntityMapping {

    public H2PolicyMonitorMapping(PolicyMonitorStatements statements) {
        super(statements, state -> Integer.parseInt(String.valueOf(state)));
        add("contractId", statements.getContractIdColumn());
    }
}
