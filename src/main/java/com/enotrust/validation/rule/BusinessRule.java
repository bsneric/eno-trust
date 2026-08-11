package com.enotrust.validation.rule;

import jakarta.json.JsonObject;
import org.eclipse.edc.validator.spi.ValidationResult;

/**
 * 业务规则接口。实现此接口可添加自定义校验规则，
 * 在创建资产时自动执行。
 */
@FunctionalInterface
public interface BusinessRule {
    ValidationResult validate(JsonObject expandedAssetJson);
}
