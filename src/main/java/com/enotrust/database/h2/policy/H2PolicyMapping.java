package com.enotrust.database.h2.policy;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.policydefinition.store.schema.SqlPolicyStoreStatements;
import org.eclipse.edc.sql.translation.TranslationMapping;

/**
 * H2 版策略内部字段映射。使用 {@link H2JsonFieldTranslator} 替代
 * {@link org.eclipse.edc.sql.translation.JsonFieldTranslator}。
 */
public class H2PolicyMapping extends TranslationMapping {

    public H2PolicyMapping(SqlPolicyStoreStatements statements) {
        add("permissions", new H2JsonFieldTranslator(statements.getPermissionsColumn()));
        add("prohibitions", new H2JsonFieldTranslator(statements.getProhibitionsColumn()));
        add("obligations", new H2JsonFieldTranslator(statements.getDutiesColumn()));
        add("profiles", new H2JsonFieldTranslator(statements.getProfilesColumn()));
        add("extensibleProperties", new H2JsonFieldTranslator(statements.getExtensiblePropertiesColumn()));
        add("inheritsFrom", statements.getInheritsFromColumn());
        add("assigner", statements.getAssignerColumn());
        add("assignee", statements.getAssigneeColumn());
        add("target", statements.getTargetColumn());
        add("type", statements.getTypeColumn());
    }
}
