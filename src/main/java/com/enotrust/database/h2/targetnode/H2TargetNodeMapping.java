package com.enotrust.database.h2.targetnode;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.catalog.directory.sql.TargetNodeStatements;
import org.eclipse.edc.sql.translation.TranslationMapping;

/**
 * H2 版目标节点目录字段映射。
 */
public class H2TargetNodeMapping extends TranslationMapping {

    public H2TargetNodeMapping(TargetNodeStatements statements) {
        add("id", statements.getIdColumn());
        add("name", statements.getNameColumn());
        add("targetUrl", statements.getTargetUrlColumn());
        add("supportedProtocols", new H2JsonFieldTranslator(statements.getSupportedProtocolsColumn()));
    }
}
