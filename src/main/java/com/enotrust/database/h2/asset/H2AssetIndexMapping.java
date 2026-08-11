package com.enotrust.database.h2.asset;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.assetindex.schema.AssetStatements;
import org.eclipse.edc.spi.query.Criterion;
import org.eclipse.edc.sql.translation.SqlOperator;
import org.eclipse.edc.sql.translation.TranslationMapping;
import org.eclipse.edc.sql.translation.WhereClause;

import java.util.function.Function;

import static java.util.Objects.requireNonNullElse;

/**
 * H2 版资产字段映射。使用 {@link H2JsonFieldTranslator} 替代
 * {@link org.eclipse.edc.sql.translation.JsonFieldTranslator}。
 */
public class H2AssetIndexMapping extends TranslationMapping {

    public H2AssetIndexMapping(AssetStatements statements) {
        add("id", statements.getAssetIdColumn());
        add("createdAt", statements.getCreatedAtColumn());
        add("properties", new H2JsonFieldTranslator(statements.getPropertiesColumn()));
        add("privateProperties", new H2JsonFieldTranslator(statements.getPrivatePropertiesColumn()));
        add("dataAddress", new H2JsonFieldTranslator(statements.getDataAddressColumn()));
        add("participantContextId", statements.getParticipantContextIdColumn());
    }

    @Override
    public Function<Class<?>, String> getFieldTranslator(String fieldPath) {
        return requireNonNullElse(super.getFieldTranslator(fieldPath),
                fieldPath.contains("'")
                        ? super.getFieldTranslator("properties.%s".formatted(fieldPath))
                        : super.getFieldTranslator("properties.'%s'".formatted(fieldPath)));
    }

    @Override
    public WhereClause getWhereClause(Criterion criterion, SqlOperator operator) {
        return requireNonNullElse(super.getWhereClause(criterion, operator),
                criterion.getOperandLeft().toString().contains("'")
                        ? super.getWhereClause(
                        criterion.withLeftOperand("properties.%s".formatted(criterion.getOperandLeft())), operator)
                        : super.getWhereClause(
                        criterion.withLeftOperand("properties.'%s'".formatted(criterion.getOperandLeft())), operator));
    }
}
